use tycho_types::cell::HashBytes;
use tycho_types::models::{Base64StdAddrFlags, DisplayBase64StdAddr, StdAddr, StdAddrFormat};

use crate::error::{NativeException, invalid};

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeAddress {
    pub workchain: i8,
    pub hash: Vec<u8>,
    pub raw: String,
    pub bounceable: bool,
    pub testnet: bool,
}

impl NativeAddress {
    pub(crate) fn from_std(address: &StdAddr, flags: Base64StdAddrFlags) -> Self {
        Self {
            workchain: address.workchain,
            hash: address.address.as_slice().to_vec(),
            raw: address.to_string(),
            bounceable: flags.bounceable,
            testnet: flags.testnet,
        }
    }

    pub(crate) fn parse_std(value: &str) -> Result<StdAddr, NativeException> {
        StdAddr::from_str_ext(value, StdAddrFormat::any())
            .map(|(address, _)| address)
            .map_err(invalid)
    }
}

#[uniffi::export]
pub fn parse_address(value: String) -> Result<NativeAddress, NativeException> {
    let (address, flags) = StdAddr::from_str_ext(&value, StdAddrFormat::any()).map_err(invalid)?;
    Ok(NativeAddress::from_std(&address, flags))
}

#[uniffi::export]
pub fn make_address(workchain: i8, hash: Vec<u8>) -> Result<NativeAddress, NativeException> {
    let hash: [u8; 32] = hash.try_into().map_err(|value: Vec<u8>| {
        invalid(format!(
            "address hash must be 32 bytes, got {}",
            value.len()
        ))
    })?;
    let address = StdAddr::new(workchain, HashBytes::from(hash));
    Ok(NativeAddress::from_std(&address, Default::default()))
}

#[uniffi::export]
pub fn format_address(
    raw: String,
    bounceable: bool,
    testnet: bool,
    url_safe: bool,
) -> Result<String, NativeException> {
    let address = NativeAddress::parse_std(&raw)?;
    Ok(DisplayBase64StdAddr {
        addr: &address,
        flags: Base64StdAddrFlags {
            bounceable,
            testnet,
            base64_url: url_safe,
        },
    }
    .to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn raw_and_base64_addresses_roundtrip() {
        let raw = format!("0:{}", "00".repeat(32));
        let address = parse_address(raw.clone()).unwrap();
        assert_eq!(address.raw, raw);
        assert_eq!(address.hash, vec![0; 32]);

        let encoded = format_address(address.raw, true, false, true).unwrap();
        let address = parse_address(encoded).unwrap();
        assert_eq!(address.raw, raw);
        assert!(address.bounceable);
        assert!(!address.testnet);
    }
}
