package io.newm.kogmios

import io.newm.kogmios.Client.Companion.DEFAULT_REQUEST_TIMEOUT_MS
import io.newm.kogmios.Client.Companion.INFINITE_REQUEST_TIMEOUT_MS
import io.newm.kogmios.protocols.messages.*

/**
 * Client interface for working with the node's mempool.
 */
interface TxMonitorClient : Client {
    /**
     * Acquire the mempool snapshot, awaiting the next snapshot change without timing out by default.
     */
    suspend fun acquireMempool(timeoutMs: Long = INFINITE_REQUEST_TIMEOUT_MS): MsgAcquireMempoolResponse

    /**
     * Release the mempool snapshot
     */
    suspend fun releaseMempool(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgReleaseMempoolResponse

    /**
     * Check whether the mempool (acquired snapshot) has a given transaction in it.
     */
    suspend fun hasTransaction(
        txId: String,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS
    ): MsgHasTransactionResponse

    /**
     * Get size and capacities of the mempool (acquired snapshot).
     */
    suspend fun sizeOfMempool(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgSizeOfMempoolResponse

    /**
     * Request the next mempool transaction from an acquired snapshot.
     */
    suspend fun nextTransaction(timeoutMs: Long): MsgNextTransactionResponse

    /**
     * Request the next mempool transaction from an acquired snapshot, optionally requesting full transaction details
     * (`includeAllFields = true`, default) or transaction identifiers only (`includeAllFields = false`).
     */
    suspend fun nextTransaction(
        includeAllFields: Boolean = true,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    ): MsgNextTransactionResponse
}

fun createTxMonitorClient(context: InteractionContext): TxMonitorClient = TxMonitorClientImpl(context.asInternal())

@Deprecated(
    message = "Create a shared InteractionContext via createInteractionContext(...) and pass it to createTxMonitorClient(context).",
    replaceWith =
        ReplaceWith(
            "createTxMonitorClient(createInteractionContext(websocketHost, websocketPort, secure, ogmiosCompact, loggerName = loggerName))",
        ),
)
fun createTxMonitorClient(
    websocketHost: String,
    websocketPort: Int,
    secure: Boolean = false,
    ogmiosCompact: Boolean = false,
    loggerName: String? = null,
): TxMonitorClient =
    TxMonitorClientImpl(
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
