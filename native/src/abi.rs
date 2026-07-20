use std::sync::Arc;

use tycho_types::abi::{
    Contract, NamedAbiType, NamedAbiValue, SerializeAbiValueParams, SerializeAbiValues,
};
use tycho_types::boc::Boc;
use tycho_types::cell::CellBuilder;
use tycho_types::models::SignatureContext;

use crate::address::NativeAddress;
use crate::cell::NativeCell;
use crate::crypto::NativeKeyPair;
use crate::error::{NativeException, failed, invalid};

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeAbiParameter {
    pub name: String,
    pub type_name: String,
}

impl From<&NamedAbiType> for NativeAbiParameter {
    fn from(value: &NamedAbiType) -> Self {
        Self {
            name: value.name.to_string(),
            type_name: value.ty.to_string(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeAbiFunction {
    pub name: String,
    pub input_id: u32,
    pub output_id: u32,
    pub signature: String,
    pub inputs: Vec<NativeAbiParameter>,
    pub outputs: Vec<NativeAbiParameter>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeAbiEvent {
    pub name: String,
    pub id: u32,
    pub signature: String,
    pub inputs: Vec<NativeAbiParameter>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeEncodedMessage {
    pub boc: Vec<u8>,
    pub expire_at: u32,
    pub representation_hash: Vec<u8>,
}

#[derive(uniffi::Object)]
pub struct NativeContractAbi {
    pub(crate) contract: Contract,
}

pub(crate) fn values_to_json(values: &[NamedAbiValue]) -> Result<String, NativeException> {
    serde_json::to_string(&SerializeAbiValues::with_params(
        values,
        SerializeAbiValueParams {
            big_numbers_as_hex: false,
            small_numbers_as_is: false,
        },
    ))
    .map_err(failed)
}

#[uniffi::export]
impl NativeContractAbi {
    #[uniffi::constructor]
    pub fn from_json(json: String) -> Result<Arc<Self>, NativeException> {
        let contract = serde_json::from_str(&json).map_err(invalid)?;
        Ok(Arc::new(Self { contract }))
    }

    pub fn version(&self) -> String {
        self.contract.abi_version.to_string()
    }

    pub fn functions(&self) -> Vec<NativeAbiFunction> {
        let mut functions = self
            .contract
            .functions
            .values()
            .map(|function| NativeAbiFunction {
                name: function.name.to_string(),
                input_id: function.input_id,
                output_id: function.output_id,
                signature: function.display_signature().to_string(),
                inputs: function.inputs.iter().map(Into::into).collect(),
                outputs: function.outputs.iter().map(Into::into).collect(),
            })
            .collect::<Vec<_>>();
        functions.sort_unstable_by(|left, right| left.name.cmp(&right.name));
        functions
    }

    pub fn events(&self) -> Vec<NativeAbiEvent> {
        let mut events = self
            .contract
            .events
            .values()
            .map(|event| NativeAbiEvent {
                name: event.name.to_string(),
                id: event.id,
                signature: event.display_signature().to_string(),
                inputs: event.inputs.iter().map(Into::into).collect(),
            })
            .collect::<Vec<_>>();
        events.sort_unstable_by(|left, right| left.name.cmp(&right.name));
        events
    }

    pub fn encode_internal_input(
        &self,
        function_name: String,
        values_json: String,
    ) -> Result<Arc<NativeCell>, NativeException> {
        let function = self
            .contract
            .functions
            .get(function_name.as_str())
            .ok_or_else(|| invalid(format!("unknown ABI function: {function_name}")))?;
        let values =
            NamedAbiValue::tuple_from_json_str(&values_json, &function.inputs).map_err(invalid)?;
        let builder = function.encode_internal_input(&values).map_err(failed)?;
        let cell = builder.build().map_err(failed)?;
        Ok(NativeCell::new(cell))
    }

    pub fn decode_internal_input(
        &self,
        function_name: String,
        body: Arc<NativeCell>,
    ) -> Result<String, NativeException> {
        let function = self
            .contract
            .functions
            .get(function_name.as_str())
            .ok_or_else(|| invalid(format!("unknown ABI function: {function_name}")))?;
        let slice = body.cell.as_slice().map_err(invalid)?;
        function
            .decode_internal_input(slice)
            .map_err(failed)
            .and_then(|values| values_to_json(&values))
    }

    pub fn decode_output(
        &self,
        function_name: String,
        body: Arc<NativeCell>,
    ) -> Result<String, NativeException> {
        let function = self
            .contract
            .functions
            .get(function_name.as_str())
            .ok_or_else(|| invalid(format!("unknown ABI function: {function_name}")))?;
        let slice = body.cell.as_slice().map_err(invalid)?;
        function
            .decode_output(slice)
            .map_err(failed)
            .and_then(|values| values_to_json(&values))
    }

    pub fn decode_event(
        &self,
        event_name: String,
        body: Arc<NativeCell>,
    ) -> Result<String, NativeException> {
        let event = self
            .contract
            .events
            .get(event_name.as_str())
            .ok_or_else(|| invalid(format!("unknown ABI event: {event_name}")))?;
        let slice = body.cell.as_slice().map_err(invalid)?;
        event
            .decode_internal_input(slice)
            .map_err(failed)
            .and_then(|values| values_to_json(&values))
    }

    #[allow(clippy::too_many_arguments)]
    pub fn encode_external_message(
        &self,
        function_name: String,
        values_json: String,
        destination: String,
        key_pair: Option<Arc<NativeKeyPair>>,
        time_ms: Option<u64>,
        expire_at: Option<u32>,
        signature_id: Option<i32>,
        use_signature_domain: bool,
    ) -> Result<NativeEncodedMessage, NativeException> {
        let function = self
            .contract
            .functions
            .get(function_name.as_str())
            .ok_or_else(|| invalid(format!("unknown ABI function: {function_name}")))?;
        let values =
            NamedAbiValue::tuple_from_json_str(&values_json, &function.inputs).map_err(invalid)?;
        let destination = NativeAddress::parse_std(&destination)?;

        let mut input = function.encode_external(&values);
        if let Some(time_ms) = time_ms {
            input.set_time(time_ms);
        }
        if let Some(expire_at) = expire_at {
            input.set_expire_at(expire_at);
        }
        let verifying_key = key_pair
            .as_ref()
            .map(|key_pair| key_pair.key.verifying_key());
        if let Some(verifying_key) = &verifying_key {
            input.set_pubkey(verifying_key);
        }

        let unsigned = input.build_message(&destination).map_err(failed)?;
        let expire_at = unsigned.expire_at();
        let message = match key_pair {
            Some(key_pair) => {
                let context = match signature_id {
                    Some(global_id) if use_signature_domain => {
                        SignatureContext::new_with_signature_domain(global_id)
                    }
                    Some(global_id) => SignatureContext::new_with_signature_id(global_id),
                    None => SignatureContext::empty(),
                };
                unsigned.sign(&key_pair.key, context).map_err(failed)?
            }
            None => unsigned.without_signature().map_err(failed)?,
        };
        let cell = CellBuilder::build_from(&message).map_err(failed)?;

        Ok(NativeEncodedMessage {
            boc: Boc::encode(&cell),
            expire_at,
            representation_hash: cell.repr_hash().as_slice().to_vec(),
        })
    }
}

#[cfg(test)]
mod tests {
    use serde_json::Value;

    use super::*;

    const ABI: &str = r#"{
        "version": "2.4",
        "header": ["time", "expire"],
        "functions": [{
            "name": "transfer",
            "inputs": [
                {"name": "amount", "type": "uint128"},
                {"name": "recipient", "type": "address"}
            ],
            "outputs": [{"name": "accepted", "type": "bool"}]
        }],
        "events": [{
            "name": "transferred",
            "inputs": [{"name": "amount", "type": "uint128"}]
        }],
        "data": []
    }"#;

    #[test]
    fn parses_metadata_and_roundtrips_internal_input() {
        let abi = NativeContractAbi::from_json(ABI.to_owned()).unwrap();
        assert_eq!(abi.version(), "2.4");
        assert_eq!(abi.functions()[0].name, "transfer");
        assert_eq!(abi.events()[0].name, "transferred");

        let raw = format!("0:{}", "00".repeat(32));
        let values = format!(r#"{{"amount":"42","recipient":"{raw}"}}"#);
        let body = abi
            .encode_internal_input("transfer".to_owned(), values)
            .unwrap();
        let decoded = abi
            .decode_internal_input("transfer".to_owned(), body)
            .unwrap();
        let decoded: Value = serde_json::from_str(&decoded).unwrap();

        assert_eq!(decoded["amount"], "42");
        assert_eq!(decoded["recipient"], raw);
    }
}
