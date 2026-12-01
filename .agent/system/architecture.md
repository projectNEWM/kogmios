# 🏗️ Kogmios System Architecture

> **Source of truth for system-wide architectural decisions.**

This document provides the definitive overview of the Kogmios architecture, module layout, and core design patterns.

---

## System Overview

Kogmios is a Kotlin client for the Ogmios JSON-RPC 2.0 WebSocket protocol. It multiplexes four dedicated coroutine protocol actors (`StateQueryActor`, `TxSubmitActor`, `TxMonitorActor`, `ChainSyncActor`) over a single shared `InteractionContext` WebSocket session, wrapping requests and responses into typed Kotlin models.

```
┌────────────────────────────────────────────────────────────────────┐
│                           Client Application                       │
├────────────────────────────────────────────────────────────────────┤
│  Protocol Clients                                                  │
│  ┌────────────┐  ┌───────────┐  ┌───────────┐  ┌───────────┐       │
│  │ StateQuery │  │ TxSubmit  │  │ TxMonitor │  │ ChainSync │       │
│  └─────┬──────┘  └─────┬─────┘  └─────┬─────┘  └─────┬─────┘       │
│        ▼               ▼              ▼              ▼             │
│  ┌────────────────┐ ┌──────────────┐ ┌──────────────┐ ┌──────────┐ │
│  │StateQueryActor │ │TxSubmitActor │ │TxMonitorActor│ │ChainSync │ │
│  └───────┬────────┘ └──────┬───────┘ └──────┬───────┘ └───┬──────┘ │
│          └─────────────────┴────────┬───────┴─────────────┘        │
│                                     ▼                              │
│                         ┌───────────────────────┐                  │
│                         │  InteractionContext   │                  │
│                         │  (Single WebSocket)   │                  │
│                         └───────────┬───────────┘                  │
└─────────────────────────────────────┼──────────────────────────────┘
                                      ▼ JSON-RPC 2.0 over WebSocket
                         ┌─────────────────────────┐
                         │  Ogmios WebSocket Server│
                         └────────────┬────────────┘
                                      ▼
                                Cardano Node
```

---

## Module Reference

### Core Module

| Module | Package | Responsibility |
|--------|---------|----------------|
| `kogmios` | `io.newm.kogmios` | Ogmios client library, shared `InteractionContext`, protocols, models |

### Package Layout

| Area | Path | Responsibility |
|------|------|----------------|
| Client interfaces & context | `io.newm.kogmios` | `InteractionContext` and client APIs for StateQuery/TxSubmit/TxMonitor/ChainSync |
| Protocol actors | `io.newm.kogmios.actors` | Coroutine actors owning per-protocol state machines, pipelining, and request serialization |
| Protocol messages | `io.newm.kogmios.protocols.messages` | JSON-RPC 2.0 request/response payloads |
| Protocol models | `io.newm.kogmios.protocols.model` | Typed data structures and fault models for protocol data |
| Serialization | `io.newm.kogmios.serializers` | Jackson `ObjectMapper` (`OgmiosJson`) and custom serializers/deserializers |

---

## Core Design Patterns

### Shared InteractionContext & Protocol Clients

```kotlin
// Location: io.newm.kogmios/InteractionContext.kt, io.newm.kogmios/*Client.kt

createInteractionContext(
    websocketHost = "localhost",
    websocketPort = 1337,
    secure = false,
).use { context ->
    require(context.connect()) { "Failed to connect" }
    val stateQuery = createStateQueryClient(context)
    val chainSync = createChainSyncClient(context)

    val tip = stateQuery.chainTip()
}
```

### Per-Protocol Coroutine Actors

Each `InteractionContext` owns four actors (`ChainSyncActor`, `StateQueryActor`, `TxMonitorActor`, `TxSubmitActor`):
- **ChainSyncActor**: Prevents `MsgFindIntersect` from interleaving with in-flight `MsgNextBlock` requests (avoiding Ogmios fault `1001`), pipelines `1..1000` requests in `resume(points, inFlight)`, and drains/recycles sessions when cancelled while blocked at tip.
- **StateQueryActor**: Tracks `Idle` vs `Acquired(point)` ledger snapshots, requires explicit `PointOrOrigin` on `acquire(point)`, and provides `acquireTip()` + `withAcquiredLedgerState`.
- **TxMonitorActor**: Models `Idle` and `Acquired(slot)` mempool states with un-timed snapshot waits (`INFINITE_REQUEST_TIMEOUT_MS`) and deduplicates in-flight `MsgAcquireMempool` calls across caller timeouts/cancellations.
- **TxSubmitActor**: Serializes `submitTransaction` and `evaluateTransaction` calls over the shared transport.
- **Session Lifecycle**: When all actors are `Idle`, `InteractionContext` lazily reconnects on demand after server idle closes (e.g., 90-second server idle close). Active streams (`ChainSync`) or held snapshots (`StateQuery` / `TxMonitor` in `Acquired`) fail fast without silently invalidating protocol state.

### Protocol Messages & Jackson Serialization

```kotlin
// Location: io.newm.kogmios.protocols.messages, io.newm.kogmios.serializers

@JsonTypeName("queryNetwork/tip")
data class MsgQueryTipResponse(
    @JsonProperty("result")
    override val result: TipResult,
    @JsonProperty("id")
    override val id: String? = null,
) : JsonRpcResponse
```

---

## Integration Points

### Ogmios
- **Interface**: JSON-WSP over WebSocket
- **Purpose**: Query UTXOs, submit transactions, monitor chain, sync blocks
- **Default Port**: 1337 (standard Ogmios)

---

## Environment Configuration

### Required Configuration
- Ogmios host + port
- Optional TLS (`secure = true`) when using wss

---

## Build & Publish Overview

See [`/workflows/build.md`](../workflows/build.md) for build and verification commands.

### Quick Reference

```bash
# Build
./gradlew build

# Run tests
./gradlew test
```
