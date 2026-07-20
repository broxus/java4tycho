mod abi;
mod address;
mod cell;
mod crypto;
mod error;
mod models;
mod transport;

pub use abi::*;
pub use address::*;
pub use cell::*;
pub use crypto::*;
pub use error::*;
pub use models::*;
pub use transport::*;

uniffi::setup_scaffolding!();

#[uniffi::export]
pub fn native_version() -> String {
    env!("CARGO_PKG_VERSION").to_owned()
}
