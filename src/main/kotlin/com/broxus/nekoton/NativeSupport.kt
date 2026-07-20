package com.broxus.nekoton

import com.broxus.nekoton.internal.ffi.NativeException
import com.broxus.nekoton.internal.ffi.uniffiEnsureInitialized
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

internal object NativeSupport {
    private const val COMPONENT = "nekoton_kotlin_native"
    private const val OVERRIDE_PROPERTY = "uniffi.component.$COMPONENT.libraryOverride"

    @Volatile
    private var initialized = false

    fun ensureLoaded() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            if (System.getProperty(OVERRIDE_PROPERTY).isNullOrBlank()) {
                System.setProperty(OVERRIDE_PROPERTY, extractLibrary().toAbsolutePath().toString())
            }
            uniffiEnsureInitialized()
            initialized = true
        }
    }

    private fun extractLibrary() = run {
        val os = when {
            System.getProperty("os.name").startsWith("Mac", ignoreCase = true) -> "macos"
            System.getProperty("os.name").startsWith("Linux", ignoreCase = true) -> "linux"
            System.getProperty("os.name").startsWith("Windows", ignoreCase = true) -> "windows"
            else -> throw NekotonException("Unsupported operating system: ${System.getProperty("os.name")}")
        }
        val arch = when (System.getProperty("os.arch").lowercase(Locale.ROOT)) {
            "aarch64", "arm64" -> "aarch64"
            "amd64", "x86_64" -> "x86_64"
            else -> throw NekotonException("Unsupported architecture: ${System.getProperty("os.arch")}")
        }
        val file = when (os) {
            "macos" -> "libnekoton_kotlin_native.dylib"
            "linux" -> "libnekoton_kotlin_native.so"
            "windows" -> "nekoton_kotlin_native.dll"
            else -> error("unreachable")
        }
        val resource = "/META-INF/native/$os-$arch/$file"
        val input = NativeSupport::class.java.getResourceAsStream(resource)
            ?: throw NekotonException(
                "Native library $resource is not on the classpath; add the matching nekoton-kotlin native classifier",
            )
        val directory = Files.createTempDirectory("nekoton-kotlin-")
        val target = directory.resolve(file)
        input.use { Files.copy(it, target, StandardCopyOption.REPLACE_EXISTING) }
        target.toFile().deleteOnExit()
        directory.toFile().deleteOnExit()
        target
    }
}

internal object NativeCalls {
    private val executor: ExecutorService = Executors.newCachedThreadPool(
        ThreadFactory { runnable ->
            Thread(runnable, "nekoton-kotlin-native").apply { isDaemon = true }
        },
    )

    fun <T> call(block: () -> T): T {
        NativeSupport.ensureLoaded()
        try {
            return block()
        } catch (exception: NativeException) {
            val reason = when (exception) {
                is NativeException.InvalidInput -> exception.reason
                is NativeException.OperationFailed -> exception.reason
            }
            throw NekotonException(reason, exception)
        }
    }

    fun <T> async(block: () -> T): CompletableFuture<T> =
        CompletableFuture.supplyAsync({ call(block) }, executor)

    fun asyncVoid(block: () -> Unit): CompletableFuture<Void> {
        val future = CompletableFuture<Void>()
        executor.execute {
            try {
                call(block)
                future.complete(null)
            } catch (exception: Throwable) {
                future.completeExceptionally(exception)
            }
        }
        return future
    }
}

internal object UnsignedNumbers {
    private val maxU64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)

    fun fromULong(value: ULong): BigInteger = BigInteger(value.toString())

    fun fromUInt(value: UInt): Long = value.toLong()

    fun toULong(value: BigInteger?): ULong? {
        if (value == null) return null
        require(value.signum() >= 0 && value <= maxU64) { "value must fit into uint64" }
        return value.toString().toULong()
    }
}
