package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeCell

class Cell internal constructor(
    internal val native: NativeCell,
) : AutoCloseable {
    fun toBoc(): ByteArray = NativeCalls.call { native.toBoc() }

    fun toBase64(): String = NativeCalls.call { native.toBase64() }

    fun getRepresentationHash(): ByteArray = NativeCalls.call { native.representationHash() }

    fun getBitLength(): Int = NativeCalls.call { native.bitLen().toInt() }

    fun getReferenceCount(): Int = NativeCalls.call { native.referenceCount().toInt() }

    fun getRepresentationDepth(): Int = NativeCalls.call { native.representationDepth().toInt() }

    fun isExotic(): Boolean = NativeCalls.call { native.isExotic() }

    fun getReference(index: Int): Cell {
        require(index in 0..UByte.MAX_VALUE.toInt()) { "reference index must fit into uint8" }
        return Cell(NativeCalls.call { native.reference(index.toUByte()) })
    }

    override fun close() {
        native.close()
    }

    companion object {
        @JvmStatic
        fun empty(): Cell = Cell(NativeCalls.call { NativeCell.empty() })

        @JvmStatic
        fun fromBoc(bytes: ByteArray): Cell = Cell(NativeCalls.call { NativeCell.fromBoc(bytes) })

        @JvmStatic
        fun fromBase64(value: String): Cell = Cell(NativeCalls.call { NativeCell.fromBase64(value) })
    }
}
