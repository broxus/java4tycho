package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.nativeVersion
import com.broxus.nekoton.internal.ffi.verifySignature

object Nekoton {
    @JvmStatic
    fun version(): String = NativeCalls.call(::nativeVersion)

    @JvmStatic
    fun verify(publicKey: ByteArray, data: ByteArray, signature: ByteArray): Boolean =
        NativeCalls.call { verifySignature(publicKey, data, signature) }
}
