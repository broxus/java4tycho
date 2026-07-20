# Nekoton Kotlin bindings

Kotlin bindings for Nekoton with a Java 21 compatible API. The library uses a
Rust native backend generated through UniFFI.

## Requirements

- JDK 21
- Rust 1.90+
- macOS arm64 or Linux x86_64

## Gradle

Add the API artifact and the native classifier for the target platform:

```kotlin
dependencies {
    implementation("com.broxus:nekoton-kotlin:0.1.0-SNAPSHOT")
    runtimeOnly("com.broxus:nekoton-kotlin:0.1.0-SNAPSHOT:native-macos-aarch64")
    // Linux: native-linux-x86_64
}
```

## RPC

Create one `RpcClient` per network and reuse it for requests, contracts, and
subscriptions. Network methods return `CompletableFuture`.

```kotlin
import com.broxus.nekoton.Address
import com.broxus.nekoton.ContractAbi
import com.broxus.nekoton.ContractClient
import com.broxus.nekoton.KeyPair
import com.broxus.nekoton.RpcClient
import com.broxus.nekoton.SubscriptionErrorListener
import com.broxus.nekoton.SubscriptionListener
import java.math.BigInteger
import java.time.Duration
import java.util.concurrent.CountDownLatch

val address = Address.parse("0:${"00".repeat(32)}")
val recipient = Address.parse("0:${"11".repeat(32)}")
val secretKey: ByteArray = loadSecretKey()
val stop = CountDownLatch(1)

ContractAbi.fromResource("token.abi.json").use { abi ->
    KeyPair.fromSecretKey(secretKey).use { signer ->
        RpcClient.connect(listOf("https://rpc.example.org")).join().use { rpc ->
            val contract = ContractClient(address, abi, rpc)

            contract.getState().join().use { state ->
                println("state=${state.getKind()}")
                state.getAccount().ifPresent { account ->
                    println("balance=${account.getBalance()}")
                }
            }

            contract.sendReliable(
                "transfer",
                mapOf(
                    "amount" to BigInteger.valueOf(100),
                    "recipient" to recipient,
                ),
                signer,
            ).join().use { transaction ->
                println("transaction=${transaction.getHash().contentToString()}")
            }

            val subscription = contract.subscribeState(
                Duration.ofSeconds(5),
                SubscriptionListener { state ->
                    state.use { println("new state=${it.getKind()}") }
                },
                SubscriptionErrorListener { error -> error.printStackTrace() },
            )

            Runtime.getRuntime().addShutdownHook(Thread { stop.countDown() })
            subscription.use { stop.await() }
        }
    }
}
```

`send` only broadcasts the external message. `sendReliable` also waits for its
destination transaction and returns it. `ContractClient` and subscriptions do
not own the shared `RpcClient`; close the client only after all work has
finished. A subscription listener owns each delivered `ContractState` and must
close it.

## Cells and models

`Account.fromBoc` and `Transaction.fromBoc` parse cells whose root contains the
corresponding blockchain model:

```kotlin
import com.broxus.nekoton.Account
import com.broxus.nekoton.Cell
import com.broxus.nekoton.Transaction

fun inspectAccount(cell: Cell) {
    Account.fromBoc(cell.toBoc()).use { account ->
        println("address=${account.getAddress()}")
        println("balance=${account.getBalance()}")
    }
}

fun inspectTransaction(cell: Cell) {
    Transaction.fromBoc(cell.toBoc()).use { transaction ->
        println("lt=${transaction.getLogicalTime()}")
        println("fees=${transaction.getTotalFees()}")
    }
}

Cell.fromBase64(accountBocBase64).use(::inspectAccount)
Cell.fromBoc(transactionBoc).use(::inspectTransaction)
```

The root cell must contain an encoded account or transaction. Parsing an
unrelated cell fails with `NekotonException`. Native objects implement
`AutoCloseable` and should be closed with `use` or try-with-resources.

## Build

```shell
./gradlew test assemble
```

`assemble` creates the JVM API JAR and a host-specific native classifier JAR in
`build/libs`.
