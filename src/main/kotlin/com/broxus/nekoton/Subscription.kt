package com.broxus.nekoton

import java.math.BigInteger
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

fun interface SubscriptionListener<T> {
    fun onEvent(value: T)
}

fun interface SubscriptionErrorListener {
    fun onError(error: Throwable)
}

interface Subscription<T> : AutoCloseable {
    fun isClosed(): Boolean
}

internal object SubscriptionScheduler {
    val executor = Executors.newScheduledThreadPool(
        1,
        ThreadFactory { runnable ->
            Thread(runnable, "nekoton-kotlin-subscriptions").apply { isDaemon = true }
        },
    )
}

internal class ContractStateSubscription(
    private val client: RpcClient,
    private val address: Address,
    interval: Duration,
    private val listener: SubscriptionListener<ContractState>,
    private val errorListener: SubscriptionErrorListener,
) : Subscription<ContractState> {
    private val closed = AtomicBoolean(false)
    private val inFlight = AtomicBoolean(false)
    private var initialized = false
    private var lastTransactionLogicalTime: BigInteger? = null
    private val future: ScheduledFuture<*>

    init {
        require(!interval.isNegative && !interval.isZero) { "subscription interval must be positive" }
        future = SubscriptionScheduler.executor.scheduleWithFixedDelay(
            ::poll,
            0,
            interval.toMillis(),
            TimeUnit.MILLISECONDS,
        )
    }

    private fun poll() {
        if (closed.get() || !inFlight.compareAndSet(false, true)) return
        client.getContractState(address, lastTransactionLogicalTime).whenComplete { state, error ->
            try {
                if (closed.get()) {
                    state?.close()
                    return@whenComplete
                }
                if (error != null) {
                    errorListener.onError(error.cause ?: error)
                    return@whenComplete
                }
                val shouldEmit = !initialized || state.kindForSubscription() != ContractStateKind.UNCHANGED
                initialized = true
                state.getLastTransactionLogicalTime().ifPresent { lastTransactionLogicalTime = it }
                if (shouldEmit) {
                    listener.onEvent(state)
                } else {
                    state.close()
                }
            } finally {
                inFlight.set(false)
            }
        }
    }

    override fun isClosed(): Boolean = closed.get()

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            future.cancel(false)
        }
    }
}

private fun ContractState.kindForSubscription(): ContractStateKind = getKind()
