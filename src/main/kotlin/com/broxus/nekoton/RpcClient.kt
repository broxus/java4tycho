package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeBlockchainConfig
import com.broxus.nekoton.internal.ffi.NativeContractState
import com.broxus.nekoton.internal.ffi.NativeContractStateKind
import com.broxus.nekoton.internal.ffi.NativeRpcClient
import com.broxus.nekoton.internal.ffi.NativeTransportOptions
import java.math.BigInteger
import java.time.Duration
import java.time.Instant
import java.util.Optional
import java.util.concurrent.CompletableFuture

data class RpcClientOptions(
    val probeInterval: Duration,
    val requestTimeout: Duration,
    val aggressivePollInterval: Duration,
    val useProtobuf: Boolean,
) {
    companion object {
        @JvmStatic
        fun defaults(): RpcClientOptions = RpcClientOptions(
            probeInterval = Duration.ofSeconds(5),
            requestTimeout = Duration.ofSeconds(3),
            aggressivePollInterval = Duration.ofSeconds(1),
            useProtobuf = false,
        )
    }
}

enum class ContractStateKind {
    NOT_EXISTS,
    EXISTS,
    UNCHANGED,
}

class ContractState internal constructor(
    private val kind: ContractStateKind,
    private val account: Account?,
    private val generationLogicalTime: BigInteger,
    private val generationTime: Instant,
    private val lastTransactionLogicalTime: BigInteger?,
    private val lastTransactionHash: ByteArray?,
) : AutoCloseable {
    fun getKind(): ContractStateKind = kind

    fun getAccount(): Optional<Account> = Optional.ofNullable(account)

    fun getGenerationLogicalTime(): BigInteger = generationLogicalTime

    fun getGenerationTime(): Instant = generationTime

    fun getLastTransactionLogicalTime(): Optional<BigInteger> =
        Optional.ofNullable(lastTransactionLogicalTime)

    fun getLastTransactionHash(): Optional<ByteArray> =
        Optional.ofNullable(lastTransactionHash?.clone())

    override fun close() {
        account?.close()
    }
}

class BlockchainConfig internal constructor(
    private val globalId: Int,
    private val sequenceNumber: Long,
    private val boc: ByteArray,
) {
    fun getGlobalId(): Int = globalId

    fun getSequenceNumber(): Long = sequenceNumber

    fun getBoc(): ByteArray = boc.clone()
}

class LocalExecutionResult internal constructor(
    private val exitCode: Int,
    private val output: Map<String, Any?>,
) {
    fun getExitCode(): Int = exitCode

    fun isSuccessful(): Boolean = exitCode == 0 || exitCode == 1

    fun getOutput(): Map<String, Any?> = output
}

class RpcClient private constructor(
    private val native: NativeRpcClient,
) : AutoCloseable {
    fun getCapabilities(): CompletableFuture<List<String>> =
        NativeCalls.async { native.capabilities() }

    @JvmOverloads
    fun getContractState(
        address: Address,
        lastTransactionLogicalTime: BigInteger? = null,
    ): CompletableFuture<ContractState> = NativeCalls.async {
        state(
            native.getContractState(
                address.toRaw(),
                UnsignedNumbers.toULong(lastTransactionLogicalTime),
            ),
        )
    }

    fun getConfig(): CompletableFuture<BlockchainConfig> =
        NativeCalls.async { config(native.getConfig()) }

    @JvmOverloads
    fun runLocal(
        abi: ContractAbi,
        address: Address,
        functionName: String,
        values: Map<String, *> = emptyMap<String, Any?>(),
        responsible: Boolean = false,
    ): CompletableFuture<LocalExecutionResult> = NativeCalls.async {
        val result = native.runLocal(
            abi.native,
            address.toRaw(),
            functionName,
            AbiJson.write(values),
            responsible,
        )
        LocalExecutionResult(result.exitCode, AbiJson.read(result.outputJson))
    }

    fun getTransaction(hash: ByteArray): CompletableFuture<Optional<Transaction>> =
        NativeCalls.async { Optional.ofNullable(native.getTransaction(hash)?.let(::Transaction)) }

    fun getDestinationTransaction(messageHash: ByteArray): CompletableFuture<Optional<Transaction>> =
        NativeCalls.async {
            Optional.ofNullable(native.getDestinationTransaction(messageHash)?.let(::Transaction))
        }

    @JvmOverloads
    fun getTransactions(
        address: Address,
        lastTransactionLogicalTime: BigInteger? = null,
        limit: Int = 20,
    ): CompletableFuture<List<Transaction>> {
        require(limit in 1..UByte.MAX_VALUE.toInt()) { "limit must be between 1 and 255" }
        return NativeCalls.async {
            native.getTransactions(
                address.toRaw(),
                UnsignedNumbers.toULong(lastTransactionLogicalTime),
                limit.toUInt(),
            ).map(::Transaction)
        }
    }

    @JvmOverloads
    fun getAccountsByCodeHash(
        codeHash: ByteArray,
        continuation: Address? = null,
        limit: Int = 20,
    ): CompletableFuture<List<Address>> {
        require(limit in 1..UByte.MAX_VALUE.toInt()) { "limit must be between 1 and 255" }
        return NativeCalls.async {
            native.getAccountsByCodeHash(codeHash, continuation?.toRaw(), limit.toUInt())
                .map(Address::parse)
        }
    }

    fun getLibraryCell(hash: ByteArray): CompletableFuture<Optional<Cell>> =
        NativeCalls.async { Optional.ofNullable(native.getLibraryCell(hash)?.let(::Cell)) }

    fun sendMessage(message: Cell): CompletableFuture<Void> =
        NativeCalls.asyncVoid { native.sendMessage(message.native) }

    fun sendMessageReliable(message: Cell): CompletableFuture<Transaction> =
        NativeCalls.async { Transaction(native.sendMessageReliable(message.native)) }

    @JvmOverloads
    fun subscribeContractState(
        address: Address,
        interval: Duration,
        listener: SubscriptionListener<ContractState>,
        errorListener: SubscriptionErrorListener = SubscriptionErrorListener { },
    ): Subscription<ContractState> = ContractStateSubscription(
        client = this,
        address = address,
        interval = interval,
        listener = listener,
        errorListener = errorListener,
    )

    override fun close() {
        native.close()
    }

    private fun state(value: NativeContractState) = ContractState(
        kind = when (value.kind) {
            NativeContractStateKind.NOT_EXISTS -> ContractStateKind.NOT_EXISTS
            NativeContractStateKind.EXISTS -> ContractStateKind.EXISTS
            NativeContractStateKind.UNCHANGED -> ContractStateKind.UNCHANGED
        },
        account = value.account?.let(::Account),
        generationLogicalTime = UnsignedNumbers.fromULong(value.genLt),
        generationTime = Instant.ofEpochSecond(value.genUtime.toLong()),
        lastTransactionLogicalTime = value.lastTransactionLt?.let(UnsignedNumbers::fromULong),
        lastTransactionHash = value.lastTransactionHash,
    )

    private fun config(value: NativeBlockchainConfig) = BlockchainConfig(
        globalId = value.globalId,
        sequenceNumber = UnsignedNumbers.fromUInt(value.seqno),
        boc = value.boc,
    )

    companion object {
        @JvmStatic
        @JvmOverloads
        fun connect(
            endpoints: List<String>,
            options: RpcClientOptions = RpcClientOptions.defaults(),
        ): CompletableFuture<RpcClient> {
            require(endpoints.isNotEmpty()) { "at least one RPC endpoint is required" }
            return NativeCalls.async {
                val nativeOptions = NativeTransportOptions(
                    probeIntervalMs = durationMillis("probeInterval", options.probeInterval),
                    requestTimeoutMs = durationMillis("requestTimeout", options.requestTimeout),
                    aggressivePollIntervalMs = durationMillis(
                        "aggressivePollInterval",
                        options.aggressivePollInterval,
                    ),
                    useProtobuf = options.useProtobuf,
                )
                RpcClient(NativeRpcClient.connect(endpoints, nativeOptions))
            }
        }

        private fun durationMillis(name: String, value: Duration): ULong {
            require(!value.isNegative && !value.isZero) { "$name must be positive" }
            val millis = value.toMillis()
            require(millis > 0) { "$name must be at least one millisecond" }
            return millis.toULong()
        }
    }
}
