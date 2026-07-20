package com.broxus.nekoton

import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture

class ContractClient(
    private val address: Address,
    private val abi: ContractAbi,
    private val rpcClient: RpcClient,
) {
    fun getAddress(): Address = address

    fun getAbi(): ContractAbi = abi

    fun getRpcClient(): RpcClient = rpcClient

    fun getState(): CompletableFuture<ContractState> = rpcClient.getContractState(address)

    @JvmOverloads
    fun runLocal(
        functionName: String,
        values: Map<String, *> = emptyMap<String, Any?>(),
        responsible: Boolean = false,
    ): CompletableFuture<LocalExecutionResult> =
        rpcClient.runLocal(abi, address, functionName, values, responsible)

    @JvmOverloads
    fun encodeExternalMessage(
        functionName: String,
        values: Map<String, *>,
        keyPair: KeyPair? = null,
        time: Instant? = null,
        expireAt: Instant? = null,
        signatureId: Int? = null,
        useSignatureDomain: Boolean = false,
    ): EncodedMessage = abi.encodeExternalMessage(
        functionName,
        values,
        address,
        keyPair,
        time,
        expireAt,
        signatureId,
        useSignatureDomain,
    )

    @JvmOverloads
    fun send(
        functionName: String,
        values: Map<String, *>,
        keyPair: KeyPair? = null,
        time: Instant? = null,
        expireAt: Instant? = null,
        signatureId: Int? = null,
        useSignatureDomain: Boolean = false,
    ): CompletableFuture<Void> {
        val message = encodeExternalMessage(
            functionName,
            values,
            keyPair,
            time,
            expireAt,
            signatureId,
            useSignatureDomain,
        )
        return rpcClient.sendMessage(message.getMessage())
            .whenComplete { _, _ -> message.close() }
    }

    @JvmOverloads
    fun sendReliable(
        functionName: String,
        values: Map<String, *>,
        keyPair: KeyPair? = null,
        time: Instant? = null,
        expireAt: Instant? = null,
        signatureId: Int? = null,
        useSignatureDomain: Boolean = false,
    ): CompletableFuture<Transaction> {
        val message = encodeExternalMessage(
            functionName,
            values,
            keyPair,
            time,
            expireAt,
            signatureId,
            useSignatureDomain,
        )
        return rpcClient.sendMessageReliable(message.getMessage())
            .whenComplete { _, _ -> message.close() }
    }

    @JvmOverloads
    fun subscribeState(
        interval: Duration,
        listener: SubscriptionListener<ContractState>,
        errorListener: SubscriptionErrorListener = SubscriptionErrorListener { },
    ): Subscription<ContractState> =
        rpcClient.subscribeContractState(address, interval, listener, errorListener)
}
