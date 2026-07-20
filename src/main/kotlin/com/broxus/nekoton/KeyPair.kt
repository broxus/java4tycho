package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeKeyPair

class KeyPair private constructor(
    internal val native: NativeKeyPair,
) : AutoCloseable {
    fun getPublicKey(): ByteArray = NativeCalls.call { native.publicKey() }

    fun getSecretKey(): ByteArray = NativeCalls.call { native.secretKey() }

    fun sign(data: ByteArray): ByteArray = NativeCalls.call { native.sign(data) }

    fun verify(data: ByteArray, signature: ByteArray): Boolean =
        Nekoton.verify(getPublicKey(), data, signature)

    override fun close() {
        native.close()
    }

    companion object {
        @JvmStatic
        fun generate(): KeyPair = KeyPair(NativeCalls.call { NativeKeyPair.generate() })

        @JvmStatic
        fun fromSecretKey(secretKey: ByteArray): KeyPair =
            KeyPair(NativeCalls.call { NativeKeyPair.fromSecretKey(secretKey) })
    }
}
