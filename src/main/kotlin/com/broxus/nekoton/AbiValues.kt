package com.broxus.nekoton

import java.math.BigInteger
import java.util.Base64
import java.util.Optional
import java.util.function.Function

object AbiValues {
    @JvmStatic
    fun bigInteger(value: Any?): BigInteger = when (value) {
        is BigInteger -> value
        is Number -> BigInteger(value.toString())
        is String -> if (value.startsWith("0x")) {
            BigInteger(value.removePrefix("0x"), 16)
        } else {
            BigInteger(value)
        }
        else -> throw valueError("integer", value)
    }

    @JvmStatic
    fun booleanValue(value: Any?): Boolean = when (value) {
        is Boolean -> value
        is String -> value.toBooleanStrictOrNull() ?: throw valueError("boolean", value)
        else -> throw valueError("boolean", value)
    }

    @JvmStatic
    fun stringValue(value: Any?): String =
        value as? String ?: throw valueError("string", value)

    @JvmStatic
    fun address(value: Any?): Address = when (value) {
        is Address -> value
        is String -> Address.parse(value)
        else -> throw valueError("address", value)
    }

    @JvmStatic
    fun cell(value: Any?): Cell = when (value) {
        is Cell -> value
        is String -> Cell.fromBase64(value)
        else -> throw valueError("cell BOC", value)
    }

    @JvmStatic
    fun bytes(value: Any?): ByteArray = when (value) {
        is ByteArray -> value.clone()
        is String -> Base64.getDecoder().decode(value)
        else -> throw valueError("base64 bytes", value)
    }

    @JvmStatic
    fun fixedBytes(value: Any?): ByteArray = when (value) {
        is ByteArray -> value.clone()
        is String -> value.removePrefix("0x").let(::decodeHex)
        else -> throw valueError("hex bytes", value)
    }

    @JvmStatic
    fun <T> list(value: Any?, converter: Function<Any?, T>): List<T> {
        val values = value as? List<*> ?: throw valueError("array", value)
        return values.map(converter::apply)
    }

    @JvmStatic
    fun <T : Any> optional(value: Any?, converter: Function<Any?, T>): Optional<T> =
        Optional.ofNullable(value?.let(converter::apply))

    @JvmStatic
    fun identity(value: Any?): Any? = value

    @JvmStatic
    fun map(value: Any?): Map<String, Any?> {
        val values = value as? Map<*, *> ?: throw valueError("tuple or map", value)
        return values.entries.associate { (key, item) -> key.toString() to item }
    }

    private fun decodeHex(value: String): ByteArray {
        require(value.length % 2 == 0) { "hex value must contain an even number of characters" }
        return ByteArray(value.length / 2) { index ->
            val offset = index * 2
            value.substring(offset, offset + 2).toInt(16).toByte()
        }
    }

    private fun valueError(expected: String, value: Any?): NekotonException =
        NekotonException("Expected ABI $expected, got ${value?.javaClass?.name ?: "null"}")
}
