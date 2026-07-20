use std::sync::Arc;

use base64::Engine;
use base64::prelude::BASE64_STANDARD;
use tycho_types::boc::Boc;
use tycho_types::cell::Cell;

use crate::error::{NativeException, invalid};

#[derive(Debug, uniffi::Object)]
pub struct NativeCell {
    pub(crate) cell: Cell,
}

impl NativeCell {
    pub(crate) fn new(cell: Cell) -> Arc<Self> {
        Arc::new(Self { cell })
    }
}

#[uniffi::export]
impl NativeCell {
    #[uniffi::constructor]
    pub fn empty() -> Arc<Self> {
        Self::new(Cell::default())
    }

    #[uniffi::constructor]
    pub fn from_boc(bytes: Vec<u8>) -> Result<Arc<Self>, NativeException> {
        Boc::decode(bytes).map(Self::new).map_err(invalid)
    }

    #[uniffi::constructor]
    pub fn from_base64(value: String) -> Result<Arc<Self>, NativeException> {
        let bytes = BASE64_STANDARD.decode(value).map_err(invalid)?;
        Self::from_boc(bytes)
    }

    pub fn to_boc(&self) -> Vec<u8> {
        Boc::encode(&self.cell)
    }

    pub fn to_base64(&self) -> String {
        BASE64_STANDARD.encode(self.to_boc())
    }

    pub fn representation_hash(&self) -> Vec<u8> {
        self.cell.repr_hash().as_slice().to_vec()
    }

    pub fn bit_len(&self) -> u16 {
        self.cell.bit_len()
    }

    pub fn reference_count(&self) -> u8 {
        self.cell.reference_count()
    }

    pub fn representation_depth(&self) -> u16 {
        self.cell.repr_depth()
    }

    pub fn is_exotic(&self) -> bool {
        self.cell.is_exotic()
    }

    pub fn reference(&self, index: u8) -> Result<Arc<Self>, NativeException> {
        self.cell
            .reference_cloned(index)
            .map(Self::new)
            .ok_or_else(|| invalid(format!("cell has no reference at index {index}")))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_cell_boc_roundtrips() {
        let cell = NativeCell::empty();
        let boc = cell.to_boc();
        let decoded = NativeCell::from_boc(boc.clone()).unwrap();

        assert_eq!(decoded.to_boc(), boc);
        assert_eq!(decoded.representation_hash(), cell.representation_hash());
        assert_eq!(decoded.bit_len(), 0);
        assert_eq!(decoded.reference_count(), 0);
        assert!(!decoded.is_exotic());
    }
}
