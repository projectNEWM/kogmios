package io.newm.kogmios

import io.newm.kogmios.Client.Companion.DEFAULT_REQUEST_TIMEOUT_MS
import io.newm.kogmios.protocols.messages.MsgFindIntersectResponse
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.model.PointDetailOrOrigin
import kotlinx.coroutines.flow.Flow

/**
 * Client interface for syncing the blockchain.
 */
interface ChainSyncClient : Client {
    /**
     * Ask for an intersection between the server's local chain and the given points.
     */
    suspend fun findIntersect(
        points: List<PointDetailOrOrigin>,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    ): MsgFindIntersectResponse

    /**
     * Request the next block from the server
     */
    suspend fun nextBlock(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgNextBlockResponse

    /**
     * Stream blockchain sync events (`RollBackward` and `RollForward`) from [points] using a pipelined window
     * of [inFlight] `nextBlock` requests (`1..1000`), suspending indefinitely when reaching the chain tip.
     */
    fun resume(
        points: List<PointDetailOrOrigin>? = null,
        inFlight: Int = DEFAULT_IN_FLIGHT,
    ): Flow<MsgNextBlockResponse>

    companion object {
        const val DEFAULT_IN_FLIGHT = 100
        const val MAX_IN_FLIGHT = 1000
    }
}

fun createChainSyncClient(context: InteractionContext): ChainSyncClient = ChainSyncClientImpl(context.asInternal())

@Deprecated(
    message = "Create a shared InteractionContext via createInteractionContext(...) and pass it to createChainSyncClient(context).",
    replaceWith =
        ReplaceWith(
            "createChainSyncClient(createInteractionContext(websocketHost, websocketPort, secure, ogmiosCompact, loggerName = loggerName))",
        ),
)
fun createChainSyncClient(
    websocketHost: String,
    websocketPort: Int,
    secure: Boolean = false,
    ogmiosCompact: Boolean = false,
    loggerName: String? = null,
): ChainSyncClient =
    ChainSyncClientImpl(
        context =
            InteractionContextImpl(
                websocketHost = websocketHost,
                websocketPort = websocketPort,
                secure = secure,
                ogmiosCompact = ogmiosCompact,
                loggerName = loggerName,
                requireExplicitConnect = true,
            ),
        ownsContext = true,
    )
