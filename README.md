# kogmios

Kotlin implementation of Ogmios Client

### Background

The standard Ogmios interface uses a websocket and Json WSP messages. While this is good for exposing the node's
information to a lot of different programming environments, there is a lot of boilerplate code to write in each language
to convert json wsp messages into usable objects. This is where kogmios comes in for the Kotlin language.

The api is broken up into using 4 different logical client types: **StateQuery**, **TxSubmit**, **TxMonitor**, and **
ChainSync**

Where possible, we have tried to abstract away the complexities of network communication and asynchronous responses by
using Kotlin Coroutines. This allows the developer to write what looks like simple imperitive code on top of an
asynchronous api.

## Setup

In order to use Kogmios, you will need to have a running instance of Ogmios pointed at an active instance of
cardano-node. Please refer to the Ogmios documentation for setup instructions.

On the Kogmios side, all you will need is the ip/dns name of the Ogmios server as well as the port it is running on (
default: 1337).

## Usage

Below, you will find a few example usages of the Kogmios api. To find more exhaustive examples, refer to the test code
in this repository.

When you are done using a Kogmios `InteractionContext` (or standalone client), you should clean up and call `shutdown()`
explicitly, OR utilize its `Closeable` interface along with Kotlin `.use {}` to ensure clean up happens automatically.

All methods must be called from inside a Coroutine Context. A single `InteractionContext` multiplexes **ChainSync**,
**StateQuery**, **TxMonitor**, and **TxSubmit** over one shared WebSocket session (and two local `cardano-node` sockets)
using dedicated per-protocol coroutine actors. When all four protocol actors sit `Idle`, `InteractionContext` lazily
reconnects on demand if the server closes an idle connection; you can also call `context.reconnect()` explicitly.

### Shared InteractionContext

```kotlin
createInteractionContext(
    websocketHost = "server.domainname.io",
    websocketPort = 1337,
    secure = false,
).use { context ->
    require(context.connect()) { "Failed to connect!" }

    val stateQuery = createStateQueryClient(context)
    val chainSync = createChainSyncClient(context)
    val txMonitor = createTxMonitorClient(context)
    val txSubmit = createTxSubmitClient(context)

    val tip = stateQuery.chainTip().result as TipResult
    println("Connected at slot ${tip.slot} (${tip.id})")
}
```

### StateQuery

The **StateQuery** client is used for querying the current (or historical) ledger and network state. Single queries run
against the node's current tip automatically. When you need multiple consistent reads from the same ledger snapshot,
use `withAcquiredLedgerState` (or `acquireTip()` / `acquire(point)` followed by `release()`).

#### ChainTip & Acquired Snapshot Example:

```kotlin
suspend fun queryConsistentSnapshot(): Long {
    createInteractionContext(websocketHost = "server.domainname.io", websocketPort = 1337).use { context ->
        require(context.connect()) { "Failed to connect!" }
        val client = createStateQueryClient(context)

        return client.withAcquiredLedgerState { acquired ->
            println("Acquired snapshot at ${acquired.point}")
            client.epoch().result.value
        }
    }
}
```

### TxSubmit

The **TxSubmit** client is used for submitting transactions and also evaluating execution costs for smart contract transactions.

#### SubmitTx Example:

```kotlin
createInteractionContext(websocketHost = "server.domainname.io", websocketPort = 1337).use { context ->
    require(context.connect()) { "Failed to connect!" }
    val client = createTxSubmitClient(context)

    val response = client.submit(
        "84a4008282582065a390ff705fcf738c7c0fc490ced778f06814f268346618f1c8af2d757696470082582065a390ff705fcf738c7c0fc490ced778f06814f268346618f1c8af2d7576964701018282581d60da0eb5ed7611482ec5089b69d870e0c56c1c45180256112398e0835b1a000f424082581d60da0eb5ed7611482ec5089b69d870e0c56c1c45180256112398e0835b821b0001ad34bfdbcbcba1581c8d18d786e92776c824607fd8e193ec535c79dc61ea2405ddf3b09fe3a145707266697401021a0002beb1031a03ed1803a100818258204499320a77997987955eadba91721d5be54ca36536c5448009e822ba3f882d695840f36654ed91e88aeba1d5c60956c097621684b321b1605cea5f948d62c8055859ff54e4178ec08d720884d51221f291d7519a4914ad951bf0d356c387f239230bf5f6"
    )
    println(response.result)
}
```

### TxMonitor

`acquireMempool()` waits without an artificial request timeout for the next mempool snapshot and deduplicates in-flight
snapshot waits across retries.

```kotlin
createInteractionContext(
    websocketHost = "server.domainname.io",
    websocketPort = 443,
    secure = true,
).use { context ->
    require(context.connect()) { "Failed to connect!" }
    val client = createTxMonitorClient(context)

    client.acquireMempool()
    val hasTxResponse = client.hasTransaction("7f042e1a54b9f699961de8a47543d4c4cef0bc5bc5e406194d9952667e2c077d")
    println("Has Tx: ${hasTxResponse.result}")
    client.releaseMempool()
}
```

### ChainSync

Use `client.resume(points, inFlight = 100)` to pipeline `1..1000` `nextBlock` requests as an ordered Kotlin `Flow` that
automatically suspends without timing out when caught up to the chain tip:

```kotlin
createInteractionContext(
    websocketHost = "server.domainname.io",
    websocketPort = 443,
    secure = true,
    ogmiosCompact = true,
).use { context ->
    require(context.connect()) { "Failed to connect!" }
    val client = createChainSyncClient(context)

    val startPoints = listOf(
        // preprod - last byron block
        PointDetail(
            slot = 84242L,
            id = "45899e8002b27df291e09188bfe3aeb5397ac03546a7d0ead93aa2500860f1af",
        ),
    )

    client.resume(points = startPoints, inFlight = 100).collect { response ->
        when (val result = response.result) {
            is RollBackward -> {
                log.info("RollBackward: ${result.point}")
            }

            is RollForward -> {
                processBlock(result.block)
            }
        }
    }
}
```

## Contributing

[Ktlint]("https://ktlint.github.io/") is used in CI to lint the codebase for every PR.
Before opening a PR, it would be beneficial to run Ktlint locally.

The project contains a pre-commit hook to run Ktlint for every commit. To enable it,
install Ktlint and then run the following command:

`git config core.hooksPath .githooks`
