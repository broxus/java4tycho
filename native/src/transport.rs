use std::sync::Arc;
use std::time::Duration;

use nekoton_core::contracts::blockchain_context::{BlockchainAccount, BlockchainContextBuilder};
use nekoton_core::models::ContractState;
use nekoton_core::transport::Transport;
use nekoton_transport::rpc::{RpcTransport, TransportOptions};
use tokio::runtime::Runtime;
use tycho_types::abi::NamedAbiValue;
use tycho_types::boc::Boc;
use tycho_types::cell::CellBuilder;
use tycho_types::models::OwnedMessage;
use url::Url;

use crate::abi::{NativeContractAbi, values_to_json};
use crate::address::NativeAddress;
use crate::cell::NativeCell;
use crate::error::{NativeException, failed, invalid};
use crate::models::{NativeAccount, NativeTransaction, parse_hash};

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeTransportOptions {
    pub probe_interval_ms: u64,
    pub request_timeout_ms: u64,
    pub aggressive_poll_interval_ms: u64,
    pub use_protobuf: bool,
}

impl Default for NativeTransportOptions {
    fn default() -> Self {
        Self {
            probe_interval_ms: 5_000,
            request_timeout_ms: 3_000,
            aggressive_poll_interval_ms: 1_000,
            use_protobuf: false,
        }
    }
}

impl From<&NativeTransportOptions> for TransportOptions {
    fn from(value: &NativeTransportOptions) -> Self {
        let mut options = Self::default();
        options.probe_interval = Duration::from_millis(value.probe_interval_ms);
        options.request_timeout = Duration::from_millis(value.request_timeout_ms);
        options.aggressive_poll_interval = Duration::from_millis(value.aggressive_poll_interval_ms);
        options
    }
}

#[derive(Debug, Clone, Copy, uniffi::Enum)]
pub enum NativeContractStateKind {
    NotExists,
    Exists,
    Unchanged,
}

#[derive(uniffi::Record)]
pub struct NativeContractState {
    pub kind: NativeContractStateKind,
    pub account: Option<Arc<NativeAccount>>,
    pub gen_lt: u64,
    pub gen_utime: u32,
    pub last_transaction_lt: Option<u64>,
    pub last_transaction_hash: Option<Vec<u8>>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeBlockchainConfig {
    pub global_id: i32,
    pub seqno: u32,
    pub boc: Vec<u8>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeExecutionResult {
    pub exit_code: i32,
    pub output_json: String,
}

#[derive(uniffi::Object)]
pub struct NativeRpcClient {
    runtime: Runtime,
    transport: RpcTransport,
}

#[uniffi::export]
impl NativeRpcClient {
    #[uniffi::constructor]
    pub fn connect(
        endpoints: Vec<String>,
        options: NativeTransportOptions,
    ) -> Result<Arc<Self>, NativeException> {
        if endpoints.is_empty() {
            return Err(invalid("at least one RPC endpoint is required"));
        }
        let endpoints = endpoints
            .into_iter()
            .map(|endpoint| Url::parse(&endpoint).map_err(invalid))
            .collect::<Result<Vec<_>, _>>()?;
        let runtime = Runtime::new().map_err(failed)?;
        let transport = runtime
            .block_on(RpcTransport::new(
                endpoints,
                (&options).into(),
                options.use_protobuf,
            ))
            .map_err(failed)?;
        Ok(Arc::new(Self { runtime, transport }))
    }

    pub fn capabilities(&self) -> Result<Vec<String>, NativeException> {
        self.runtime
            .block_on(self.transport.get_capabilities())
            .map_err(failed)
    }

    pub fn get_contract_state(
        &self,
        address: String,
        last_transaction_lt: Option<u64>,
    ) -> Result<NativeContractState, NativeException> {
        let address = NativeAddress::parse_std(&address)?;
        let state = self
            .runtime
            .block_on(
                self.transport
                    .get_contract_state(&address, last_transaction_lt),
            )
            .map_err(failed)?;
        Ok(match state {
            ContractState::NotExists { timings } => NativeContractState {
                kind: NativeContractStateKind::NotExists,
                account: None,
                gen_lt: timings.gen_lt,
                gen_utime: timings.gen_utime,
                last_transaction_lt: None,
                last_transaction_hash: None,
            },
            ContractState::Exists {
                account,
                timings,
                last_transaction_id,
            } => NativeContractState {
                kind: NativeContractStateKind::Exists,
                account: Some(NativeAccount::new(*account)),
                gen_lt: timings.gen_lt,
                gen_utime: timings.gen_utime,
                last_transaction_lt: Some(last_transaction_id.lt),
                last_transaction_hash: Some(last_transaction_id.hash.as_slice().to_vec()),
            },
            ContractState::Unchanged { timings } => NativeContractState {
                kind: NativeContractStateKind::Unchanged,
                account: None,
                gen_lt: timings.gen_lt,
                gen_utime: timings.gen_utime,
                last_transaction_lt,
                last_transaction_hash: None,
            },
        })
    }

    pub fn get_config(&self) -> Result<NativeBlockchainConfig, NativeException> {
        let config = self
            .runtime
            .block_on(self.transport.get_config())
            .map_err(failed)?;
        let cell = CellBuilder::build_from(&*config.config).map_err(failed)?;
        Ok(NativeBlockchainConfig {
            global_id: config.global_id,
            seqno: config.seqno,
            boc: Boc::encode(&cell),
        })
    }

    pub fn run_local(
        &self,
        abi: Arc<NativeContractAbi>,
        address: String,
        function_name: String,
        values_json: String,
        responsible: bool,
    ) -> Result<NativeExecutionResult, NativeException> {
        let function = abi
            .contract
            .functions
            .get(function_name.as_str())
            .ok_or_else(|| invalid(format!("unknown ABI function: {function_name}")))?;
        let values =
            NamedAbiValue::tuple_from_json_str(&values_json, &function.inputs).map_err(invalid)?;
        let address = NativeAddress::parse_std(&address)?;
        let state = self
            .runtime
            .block_on(self.transport.get_contract_state(&address, None))
            .map_err(failed)?;
        let account = match state {
            ContractState::Exists { account, .. } => *account,
            ContractState::NotExists { .. } => return Err(failed("account does not exist")),
            ContractState::Unchanged { .. } => {
                return Err(failed(
                    "RPC returned an unchanged state without a previous state",
                ));
            }
        };
        let config = self
            .runtime
            .block_on(self.transport.get_config())
            .map_err(failed)?;
        let context = BlockchainContextBuilder::new()
            .with_config(config.config)
            .with_transport(Arc::new(self.transport.clone()))
            .build()
            .map_err(failed)?;
        let mut account = BlockchainAccount::new(context, account);
        let output = if responsible {
            account.run_local_responsible(function, &values)
        } else {
            account.run_local(function, &values)
        }
        .map_err(failed)?;

        Ok(NativeExecutionResult {
            exit_code: output.exit_code,
            output_json: values_to_json(&output.values)?,
        })
    }

    pub fn get_transaction(
        &self,
        hash: Vec<u8>,
    ) -> Result<Option<Arc<NativeTransaction>>, NativeException> {
        let hash = parse_hash(hash)?;
        self.runtime
            .block_on(self.transport.get_transaction(&hash))
            .map(|transaction| transaction.map(NativeTransaction::new))
            .map_err(failed)
    }

    pub fn get_destination_transaction(
        &self,
        message_hash: Vec<u8>,
    ) -> Result<Option<Arc<NativeTransaction>>, NativeException> {
        let message_hash = parse_hash(message_hash)?;
        self.runtime
            .block_on(self.transport.get_dst_transaction(&message_hash))
            .map(|transaction| transaction.map(NativeTransaction::new))
            .map_err(failed)
    }

    pub fn get_transactions(
        &self,
        address: String,
        last_transaction_lt: Option<u64>,
        limit: u32,
    ) -> Result<Vec<Arc<NativeTransaction>>, NativeException> {
        let address = NativeAddress::parse_std(&address)?;
        let limit = u8::try_from(limit).map_err(invalid)?;
        self.runtime
            .block_on(
                self.transport
                    .get_transactions(&address, last_transaction_lt, limit),
            )
            .map(|transactions| {
                transactions
                    .into_iter()
                    .map(NativeTransaction::new)
                    .collect()
            })
            .map_err(failed)
    }

    pub fn get_accounts_by_code_hash(
        &self,
        code_hash: Vec<u8>,
        continuation: Option<String>,
        limit: u32,
    ) -> Result<Vec<String>, NativeException> {
        let code_hash = parse_hash(code_hash)?;
        let continuation = continuation
            .as_deref()
            .map(NativeAddress::parse_std)
            .transpose()?;
        let limit = u8::try_from(limit).map_err(invalid)?;
        self.runtime
            .block_on(self.transport.get_accounts_by_code_hash(
                &code_hash,
                continuation.as_ref(),
                limit,
            ))
            .map(|addresses| {
                addresses
                    .into_iter()
                    .map(|address| address.to_string())
                    .collect()
            })
            .map_err(failed)
    }

    pub fn get_library_cell(
        &self,
        hash: Vec<u8>,
    ) -> Result<Option<Arc<NativeCell>>, NativeException> {
        let hash = parse_hash(hash)?;
        self.runtime
            .block_on(self.transport.get_library_cell(&hash))
            .map(|cell| cell.map(NativeCell::new))
            .map_err(failed)
    }

    pub fn send_message(&self, message: Arc<NativeCell>) -> Result<(), NativeException> {
        let message = message.cell.parse::<OwnedMessage>().map_err(invalid)?;
        self.runtime
            .block_on(self.transport.send_message(&message))
            .map_err(failed)
    }

    pub fn send_message_reliable(
        &self,
        message: Arc<NativeCell>,
    ) -> Result<Arc<NativeTransaction>, NativeException> {
        let message = message.cell.parse::<OwnedMessage>().map_err(invalid)?;
        self.runtime
            .block_on(self.transport.send_message_reliable(&message))
            .map(NativeTransaction::new)
            .map_err(failed)
    }
}
