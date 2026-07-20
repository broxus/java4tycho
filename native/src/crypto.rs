use std::sync::Arc;

use ed25519_dalek::{Signature, Signer, SigningKey, Verifier, VerifyingKey};
use rand::rngs::OsRng;

use crate::error::{NativeException, invalid};

#[derive(uniffi::Object)]
pub struct NativeKeyPair {
    pub(crate) key: SigningKey,
}

#[uniffi::export]
impl NativeKeyPair {
    #[uniffi::constructor]
    pub fn generate() -> Arc<Self> {
        Arc::new(Self {
            key: SigningKey::generate(&mut OsRng),
        })
    }

    #[uniffi::constructor]
    pub fn from_secret_key(secret_key: Vec<u8>) -> Result<Arc<Self>, NativeException> {
        let secret_key: [u8; 32] = secret_key.try_into().map_err(|value: Vec<u8>| {
            invalid(format!("secret key must be 32 bytes, got {}", value.len()))
        })?;
        Ok(Arc::new(Self {
            key: SigningKey::from_bytes(&secret_key),
        }))
    }

    pub fn secret_key(&self) -> Vec<u8> {
        self.key.to_bytes().to_vec()
    }

    pub fn public_key(&self) -> Vec<u8> {
        self.key.verifying_key().to_bytes().to_vec()
    }

    pub fn sign(&self, data: Vec<u8>) -> Vec<u8> {
        self.key.sign(&data).to_bytes().to_vec()
    }
}

#[uniffi::export]
pub fn verify_signature(
    public_key: Vec<u8>,
    data: Vec<u8>,
    signature: Vec<u8>,
) -> Result<bool, NativeException> {
    let public_key: [u8; 32] = public_key.try_into().map_err(|value: Vec<u8>| {
        invalid(format!("public key must be 32 bytes, got {}", value.len()))
    })?;
    let signature: [u8; 64] = signature.try_into().map_err(|value: Vec<u8>| {
        invalid(format!("signature must be 64 bytes, got {}", value.len()))
    })?;
    let public_key = VerifyingKey::from_bytes(&public_key).map_err(invalid)?;
    let signature = Signature::from_bytes(&signature);
    Ok(public_key.verify(&data, &signature).is_ok())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deterministic_key_signs_and_verifies() {
        let key_pair = NativeKeyPair::from_secret_key(vec![7; 32]).unwrap();
        let data = b"nekoton-kotlin".to_vec();
        let signature = key_pair.sign(data.clone());

        assert!(verify_signature(key_pair.public_key(), data.clone(), signature.clone()).unwrap());
        assert!(!verify_signature(key_pair.public_key(), b"changed".to_vec(), signature).unwrap());
    }
}
