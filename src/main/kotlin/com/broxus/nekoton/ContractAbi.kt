package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeAbiEvent
import com.broxus.nekoton.internal.ffi.NativeAbiFunction
import com.broxus.nekoton.internal.ffi.NativeAbiParameter
import com.broxus.nekoton.internal.ffi.NativeContractAbi
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.Base64
import java.util.Optional

data class AbiParameter(
    val name: String,
    val type: String,
)

data class AbiFunction(
    val name: String,
    val inputId: Long,
    val outputId: Long,
    val signature: String,
    val inputs: List<AbiParameter>,
    val outputs: List<AbiParameter>,
)

data class AbiEvent(
    val name: String,
    val id: Long,
    val signature: String,
    val inputs: List<AbiParameter>,
)

class EncodedMessage internal constructor(
    private val message: Cell,
    private val expireAt: Instant,
    private val hash: ByteArray,
) : AutoCloseable {
    fun getMessage(): Cell = message

    fun getExpireAt(): Instant = expireAt

    fun getHash(): ByteArray = hash.clone()

    override fun close() {
        message.close()
    }
}

class ContractAbi private constructor(
    private val json: String,
    internal val native: NativeContractAbi,
) : AutoCloseable {
    fun getJson(): String = json

    fun getVersion(): String = NativeCalls.call { native.version() }

    fun getFunctions(): List<AbiFunction> = NativeCalls.call { native.functions() }.map(::function)

    fun getEvents(): List<AbiEvent> = NativeCalls.call { native.events() }.map(::event)

    fun encodeInternalInput(functionName: String, values: Map<String, *>): Cell =
        Cell(
            NativeCalls.call {
                native.encodeInternalInput(functionName, AbiJson.write(values))
            },
        )

    fun decodeInternalInput(functionName: String, body: Cell): Map<String, Any?> =
        AbiJson.read(NativeCalls.call { native.decodeInternalInput(functionName, body.native) })

    fun decodeOutput(functionName: String, body: Cell): Map<String, Any?> =
        AbiJson.read(NativeCalls.call { native.decodeOutput(functionName, body.native) })

    fun decodeEvent(eventName: String, body: Cell): Map<String, Any?> =
        AbiJson.read(NativeCalls.call { native.decodeEvent(eventName, body.native) })

    @JvmOverloads
    fun encodeExternalMessage(
        functionName: String,
        values: Map<String, *>,
        destination: Address,
        keyPair: KeyPair? = null,
        time: Instant? = null,
        expireAt: Instant? = null,
        signatureId: Int? = null,
        useSignatureDomain: Boolean = false,
    ): EncodedMessage {
        val timeMs = time?.toEpochMilli()
        require(timeMs == null || timeMs >= 0) { "message time must not be before the Unix epoch" }
        val epochSecond = expireAt?.epochSecond
        require(epochSecond == null || epochSecond in 0..UInt.MAX_VALUE.toLong()) {
            "expiration time must fit into uint32 seconds"
        }
        val encoded = NativeCalls.call {
            native.encodeExternalMessage(
                functionName,
                AbiJson.write(values),
                destination.toRaw(),
                keyPair?.native,
                timeMs?.toULong(),
                epochSecond?.toUInt(),
                signatureId,
                useSignatureDomain,
            )
        }
        return EncodedMessage(
            Cell.fromBoc(encoded.boc),
            Instant.ofEpochSecond(encoded.expireAt.toLong()),
            encoded.representationHash,
        )
    }

    override fun close() {
        native.close()
    }

    private fun function(value: NativeAbiFunction) = AbiFunction(
        name = value.name,
        inputId = value.inputId.toLong(),
        outputId = value.outputId.toLong(),
        signature = value.signature,
        inputs = value.inputs.map(::parameter),
        outputs = value.outputs.map(::parameter),
    )

    private fun event(value: NativeAbiEvent) = AbiEvent(
        name = value.name,
        id = value.id.toLong(),
        signature = value.signature,
        inputs = value.inputs.map(::parameter),
    )

    private fun parameter(value: NativeAbiParameter) = AbiParameter(value.name, value.typeName)

    companion object {
        @JvmStatic
        fun fromJson(json: String): ContractAbi =
            ContractAbi(json, NativeCalls.call { NativeContractAbi.fromJson(json) })

        @JvmStatic
        fun fromPath(path: Path): ContractAbi = fromJson(Files.readString(path))

        @JvmStatic
        @JvmOverloads
        fun fromResource(
            resource: String,
            classLoader: ClassLoader = ContractAbi::class.java.classLoader,
        ): ContractAbi {
            val json = classLoader.getResourceAsStream(resource)?.bufferedReader()?.use { it.readText() }
                ?: throw NekotonException("ABI resource not found: $resource")
            return fromJson(json)
        }
    }
}

internal object AbiJson {
    private val mapper = ObjectMapper()
    private val mapType = object : TypeReference<Map<String, Any?>>() {}

    fun write(values: Map<String, *>): String = mapper.writeValueAsString(normalize(values))

    fun read(json: String): Map<String, Any?> = mapper.readValue(json, mapType)

    private fun normalize(value: Any?): Any? = when (value) {
        null -> null
        is Address -> value.toRaw()
        is Cell -> value.toBase64()
        is BigInteger -> value.toString()
        is ByteArray -> Base64.getEncoder().encodeToString(value)
        is Optional<*> -> normalize(value.orElse(null))
        is Map<*, *> -> value.entries.associate { (key, item) -> key.toString() to normalize(item) }
        is Iterable<*> -> value.map(::normalize)
        is Array<*> -> value.map(::normalize)
        else -> value
    }
}
