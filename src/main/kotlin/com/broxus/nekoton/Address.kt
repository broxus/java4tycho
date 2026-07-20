package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeAddress
import com.broxus.nekoton.internal.ffi.formatAddress
import com.broxus.nekoton.internal.ffi.makeAddress
import com.broxus.nekoton.internal.ffi.parseAddress

class Address private constructor(
    private val value: NativeAddress,
) {
    fun getWorkchain(): Int = value.workchain.toInt()

    fun getHash(): ByteArray = value.hash.clone()

    fun isBounceable(): Boolean = value.bounceable

    fun isTestnet(): Boolean = value.testnet

    fun toRaw(): String = value.raw

    @JvmOverloads
    fun toBase64(
        bounceable: Boolean = value.bounceable,
        testnet: Boolean = value.testnet,
        urlSafe: Boolean = true,
    ): String = NativeCalls.call {
        formatAddress(value.raw, bounceable, testnet, urlSafe)
    }

    override fun toString(): String = toRaw()

    override fun equals(other: Any?): Boolean = other is Address && value.raw == other.value.raw

    override fun hashCode(): Int = value.raw.hashCode()

    companion object {
        @JvmStatic
        fun parse(value: String): Address = Address(NativeCalls.call { parseAddress(value) })

        @JvmStatic
        fun of(workchain: Int, hash: ByteArray): Address {
            require(workchain in Byte.MIN_VALUE..Byte.MAX_VALUE) { "workchain must fit into int8" }
            return Address(NativeCalls.call { makeAddress(workchain.toByte(), hash) })
        }
    }
}
