package com.broxus.tycho

import com.broxus.tycho.internal.ffi.nativeVersion
import com.broxus.tycho.internal.ffi.verifySignature

object Tycho {
    @JvmStatic
    fun version(): String = NativeCalls.call(::nativeVersion)

    @JvmStatic
    fun verify(publicKey: ByteArray, data: ByteArray, signature: ByteArray): Boolean =
        NativeCalls.call { verifySignature(publicKey, data, signature) }
}
