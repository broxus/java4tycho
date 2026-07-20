use std::fmt::Display;

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum NativeException {
    #[error("invalid input: {reason}")]
    InvalidInput { reason: String },
    #[error("operation failed: {reason}")]
    OperationFailed { reason: String },
}

pub(crate) fn invalid(error: impl Display) -> NativeException {
    NativeException::InvalidInput {
        reason: error.to_string(),
    }
}

pub(crate) fn failed(error: impl Display) -> NativeException {
    NativeException::OperationFailed {
        reason: error.to_string(),
    }
}
