package io.newm.kogmios

import io.newm.kogmios.Client.Companion.DEFAULT_REQUEST_TIMEOUT_MS
import io.newm.kogmios.exception.KogmiosException
import io.newm.kogmios.protocols.messages.MsgEvaluateTxResponse
import io.newm.kogmios.protocols.messages.MsgSubmitTxResponse
import io.newm.kogmios.protocols.model.result.UtxoResultItem

/**
 * Client interface for submitting and evaluating costs of transactions.
 */
interface TxSubmitClient : Client {
    @Throws(KogmiosException::class)
    suspend fun submit(
        tx: String,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    ): MsgSubmitTxResponse

    @Throws(KogmiosException::class)
    suspend fun evaluate(
        tx: String,
        timeoutMs: Long,
    ): MsgEvaluateTxResponse

    @Throws(KogmiosException::class)
    suspend fun evaluate(
        tx: String,
        additionalUtxo: List<UtxoResultItem>? = null,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    ): MsgEvaluateTxResponse
}

fun createTxSubmitClient(
    websocketHost: String,
    websocketPort: Int,
    secure: Boolean = false,
    ogmiosCompact: Boolean = false,
    loggerName: String? = null,
): TxSubmitClient = ClientImpl(websocketHost, websocketPort, secure, ogmiosCompact, loggerName)
