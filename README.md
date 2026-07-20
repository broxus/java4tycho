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
    implementation("com.broxus.tycho:java4tycho:0.1.0-SNAPSHOT")
    runtimeOnly("com.broxus.tycho:java4tycho:0.1.0-SNAPSHOT:native-macos-aarch64")
    // Linux: native-linux-x86_64
}
```

## Usage

```kotlin
import com.broxus.tycho.Address
import com.broxus.tycho.RpcClient

val address = Address.parse("0:<64 hex characters>")

RpcClient.connect(listOf("https://rpc.example.org")).join().use { client ->
    client.getContractState(address).join().use { state ->
        println(state.getKind())
    }
}
```

Network methods return `CompletableFuture`. Native objects implement
`AutoCloseable` and should be closed with `use` or try-with-resources.

### Reusing `RpcClient`

Create one `RpcClient` per network and reuse it for concurrent requests,
subscriptions, and multiple contracts:

```kotlin
import com.broxus.tycho.ContractClient
import com.broxus.tycho.RpcClient
import java.util.concurrent.CompletableFuture

RpcClient.connect(listOf("https://rpc.example.org")).join().use { client ->
    val token = ContractClient(tokenAddress, tokenAbi, client)
    val wallet = ContractClient(walletAddress, walletAbi, client)

    val tokenState = token.getState()
    val walletState = wallet.getState()
    CompletableFuture.allOf(tokenState, walletState).join()

    tokenState.join().use { println(it.getKind()) }
    walletState.join().use { println(it.getKind()) }
}
```

`ContractClient` does not own or close the shared client. Do not close
`RpcClient` while requests or subscriptions are active. Use separate clients
for different networks or transport options.

## Build

```shell
./gradlew test assemble
```

`assemble` creates the JVM API JAR and a host-specific native classifier JAR in
`build/libs`.
