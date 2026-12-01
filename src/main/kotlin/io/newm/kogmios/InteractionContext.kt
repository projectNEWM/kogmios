package io.newm.kogmios

import io.newm.kogmios.protocols.model.result.HealthResult
import java.io.Closeable

/**
 * Controls how [InteractionContext] manages the underlying WebSocket lifecycle across requests.
 */
enum class InteractionType {
    /**
     * Keep the WebSocket open across operations and lazily reconnect on demand after idle closes.
     */
    LONG_RUNNING,

    /**
     * Close the WebSocket automatically once an operation returns all protocol actors to Idle.
     */
    ONE_TIME,
}

/**
 * Shared Ogmios interaction context that multiplexes all four Ouroboros mini-protocols
 * (`ChainSync`, `StateQuery`, `TxMonitor`, and `TxSubmit`) over a single WebSocket connection.
 */
interface InteractionContext : Closeable {
    val websocketHost: String
    val websocketPort: Int
    val secure: Boolean
    val ogmiosCompact: Boolean
    val interactionType: InteractionType

    /**
     * True when an active WebSocket session is currently open.
     */
    val isConnected: Boolean

    /**
     * Open the shared WebSocket connection if not already connected.
     *
     * @return true if connected
     */
    suspend fun connect(): Boolean

    /**
     * Close any existing WebSocket session, reset all protocol actor states to `Idle`,
     * and open a fresh WebSocket connection.
     *
     * @return true if reconnected
     */
    suspend fun reconnect(): Boolean

    /**
     * Fetch the Ogmios server `/health` status.
     */
    suspend fun health(): HealthResult

    /**
     * Permanently shut down this context, its WebSocket connection, and its protocol actors.
     */
    fun shutdown()
}

/**
 * Create a shared [InteractionContext] for Ogmios protocol clients.
 */
fun createInteractionContext(
    websocketHost: String = "localhost",
    websocketPort: Int = 1337,
    secure: Boolean = false,
    ogmiosCompact: Boolean = false,
    interactionType: InteractionType = InteractionType.LONG_RUNNING,
    loggerName: String? = null,
): InteractionContext =
    InteractionContextImpl(
        websocketHost = websocketHost,
        websocketPort = websocketPort,
        secure = secure,
        ogmiosCompact = ogmiosCompact,
        interactionType = interactionType,
        loggerName = loggerName,
    )
