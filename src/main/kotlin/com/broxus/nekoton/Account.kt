package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeAccount
import java.math.BigInteger
import java.util.Optional

enum class AccountStatus {
    UNINITIALIZED,
    FROZEN,
    ACTIVE,
    NOT_EXISTS,
}

class Account internal constructor(
    internal val native: NativeAccount,
) : AutoCloseable {
    fun getAddress(): Address = Address.parse(NativeCalls.call { native.address() })

    fun getBalance(): BigInteger = BigInteger(NativeCalls.call { native.balance() })

    fun getLastTransactionLogicalTime(): BigInteger =
        UnsignedNumbers.fromULong(NativeCalls.call { native.lastTransactionLt() })

    fun getStatus(): AccountStatus = AccountStatus.valueOf(NativeCalls.call { native.status() })

    fun getCode(): Optional<Cell> = Optional.ofNullable(
        NativeCalls.call { native.code() }?.let(::Cell),
    )

    fun getData(): Optional<Cell> = Optional.ofNullable(
        NativeCalls.call { native.data() }?.let(::Cell),
    )

    fun toBoc(): ByteArray = NativeCalls.call { native.toBoc() }

    override fun close() {
        native.close()
    }

    companion object {
        @JvmStatic
        fun fromBoc(boc: ByteArray): Account = Account(NativeCalls.call { NativeAccount.fromBoc(boc) })
    }
}
