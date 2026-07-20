package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeTransaction
import java.math.BigInteger
import java.time.Instant
import java.util.Optional

class Transaction internal constructor(
    internal val native: NativeTransaction,
) : AutoCloseable {
    fun getHash(): ByteArray = NativeCalls.call { native.representationHash() }

    fun getAccountHash(): ByteArray = NativeCalls.call { native.accountHash() }

    fun getLogicalTime(): BigInteger =
        UnsignedNumbers.fromULong(NativeCalls.call { native.logicalTime() })

    fun getPreviousTransactionHash(): ByteArray =
        NativeCalls.call { native.previousTransactionHash() }

    fun getPreviousTransactionLogicalTime(): BigInteger =
        UnsignedNumbers.fromULong(NativeCalls.call { native.previousTransactionLt() })

    fun getCreatedAt(): Instant = Instant.ofEpochSecond(
        UnsignedNumbers.fromUInt(NativeCalls.call { native.unixTime() }),
    )

    fun getOriginalStatus(): AccountStatus =
        AccountStatus.valueOf(NativeCalls.call { native.originalStatus() })

    fun getEndStatus(): AccountStatus =
        AccountStatus.valueOf(NativeCalls.call { native.endStatus() })

    fun getTotalFees(): BigInteger = BigInteger(NativeCalls.call { native.totalFees() })

    fun getIncomingMessage(): Optional<Cell> = Optional.ofNullable(
        NativeCalls.call { native.incomingMessage() }?.let(::Cell),
    )

    fun getOutgoingMessages(): List<Cell> =
        NativeCalls.call { native.outgoingMessages() }.map(::Cell)

    fun toBoc(): ByteArray = NativeCalls.call { native.toBoc() }

    override fun close() {
        native.close()
    }

    companion object {
        @JvmStatic
        fun fromBoc(boc: ByteArray): Transaction =
            Transaction(NativeCalls.call { NativeTransaction.fromBoc(boc) })
    }
}
