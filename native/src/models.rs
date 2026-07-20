use std::sync::Arc;

use tycho_types::boc::Boc;
use tycho_types::cell::{CellBuilder, HashBytes};
use tycho_types::models::{Account, AccountState, AccountStatus, Transaction};

use crate::cell::NativeCell;
use crate::error::{NativeException, failed, invalid};

pub(crate) fn parse_hash(value: Vec<u8>) -> Result<HashBytes, NativeException> {
    let value: [u8; 32] = value
        .try_into()
        .map_err(|value: Vec<u8>| invalid(format!("hash must be 32 bytes, got {}", value.len())))?;
    Ok(HashBytes::from(value))
}

fn status_name(status: AccountStatus) -> String {
    match status {
        AccountStatus::Uninit => "UNINITIALIZED",
        AccountStatus::Frozen => "FROZEN",
        AccountStatus::Active => "ACTIVE",
        AccountStatus::NotExists => "NOT_EXISTS",
    }
    .to_owned()
}

#[derive(uniffi::Object)]
pub struct NativeAccount {
    pub(crate) account: Account,
}

impl NativeAccount {
    pub(crate) fn new(account: Account) -> Arc<Self> {
        Arc::new(Self { account })
    }
}

#[uniffi::export]
impl NativeAccount {
    #[uniffi::constructor]
    pub fn from_boc(boc: Vec<u8>) -> Result<Arc<Self>, NativeException> {
        let cell = Boc::decode(boc).map_err(invalid)?;
        cell.parse::<Account>().map(Self::new).map_err(invalid)
    }

    pub fn to_boc(&self) -> Result<Vec<u8>, NativeException> {
        CellBuilder::build_from(&self.account)
            .map(|cell| Boc::encode(&cell))
            .map_err(failed)
    }

    pub fn address(&self) -> String {
        self.account.address.to_string()
    }

    pub fn balance(&self) -> String {
        self.account.balance.tokens.to_string()
    }

    pub fn last_transaction_lt(&self) -> u64 {
        self.account.last_trans_lt
    }

    pub fn status(&self) -> String {
        status_name(self.account.state.status())
    }

    pub fn code(&self) -> Option<Arc<NativeCell>> {
        match &self.account.state {
            AccountState::Active(state) => state.code.clone().map(NativeCell::new),
            _ => None,
        }
    }

    pub fn data(&self) -> Option<Arc<NativeCell>> {
        match &self.account.state {
            AccountState::Active(state) => state.data.clone().map(NativeCell::new),
            _ => None,
        }
    }
}

#[derive(uniffi::Object)]
pub struct NativeTransaction {
    pub(crate) transaction: Transaction,
}

impl NativeTransaction {
    pub(crate) fn new(transaction: Transaction) -> Arc<Self> {
        Arc::new(Self { transaction })
    }
}

#[uniffi::export]
impl NativeTransaction {
    #[uniffi::constructor]
    pub fn from_boc(boc: Vec<u8>) -> Result<Arc<Self>, NativeException> {
        let cell = Boc::decode(boc).map_err(invalid)?;
        cell.parse::<Transaction>().map(Self::new).map_err(invalid)
    }

    pub fn to_boc(&self) -> Result<Vec<u8>, NativeException> {
        CellBuilder::build_from(&self.transaction)
            .map(|cell| Boc::encode(&cell))
            .map_err(failed)
    }

    pub fn representation_hash(&self) -> Result<Vec<u8>, NativeException> {
        CellBuilder::build_from(&self.transaction)
            .map(|cell| cell.repr_hash().as_slice().to_vec())
            .map_err(failed)
    }

    pub fn account_hash(&self) -> Vec<u8> {
        self.transaction.account.as_slice().to_vec()
    }

    pub fn logical_time(&self) -> u64 {
        self.transaction.lt
    }

    pub fn previous_transaction_hash(&self) -> Vec<u8> {
        self.transaction.prev_trans_hash.as_slice().to_vec()
    }

    pub fn previous_transaction_lt(&self) -> u64 {
        self.transaction.prev_trans_lt
    }

    pub fn unix_time(&self) -> u32 {
        self.transaction.now
    }

    pub fn original_status(&self) -> String {
        status_name(self.transaction.orig_status)
    }

    pub fn end_status(&self) -> String {
        status_name(self.transaction.end_status)
    }

    pub fn total_fees(&self) -> String {
        self.transaction.total_fees.tokens.to_string()
    }

    pub fn incoming_message(&self) -> Option<Arc<NativeCell>> {
        self.transaction.in_msg.clone().map(NativeCell::new)
    }

    pub fn outgoing_messages(&self) -> Result<Vec<Arc<NativeCell>>, NativeException> {
        self.transaction
            .out_msgs
            .values()
            .map(|value| value.map(NativeCell::new).map_err(failed))
            .collect()
    }
}
