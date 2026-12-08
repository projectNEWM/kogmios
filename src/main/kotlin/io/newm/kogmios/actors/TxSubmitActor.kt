package io.newm.kogmios.actors

import io.newm.kogmios.InteractionContextImpl
import io.newm.kogmios.protocols.messages.Cbor
import io.newm.kogmios.protocols.messages.EvaluateTxParams
import io.newm.kogmios.protocols.messages.JsonRpcRequest
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgEvaluateTx
import io.newm.kogmios.protocols.messages.MsgEvaluateTxResponse
import io.newm.kogmios.protocols.messages.MsgSubmitTx
import io.newm.kogmios.protocols.messages.MsgSubmitTxResponse
import io.newm.kogmios.protocols.messages.SubmitOrEvalTx
import io.newm.kogmios.protocols.model.result.UtxoResultItem
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

internal class TxSubmitActor(
    private val context: InteractionContextImpl,
) {
    private data class RequestCmd(
        val request: JsonRpcRequest,
        val timeoutMs: Long,
        val reply: CompletableDeferred<JsonRpcSuccessResponse>,
    )

    private val inbox = Channel<RequestCmd>(Channel.UNLIMITED)
    private val activeRpcCount = AtomicInteger(0)

    val isBusy: Boolean
        get() = activeRpcCount.get() > 0

    val isIdleForDisconnect: Boolean
        get() = !isBusy

    init {
        context.launch {
            for (cmd in inbox) {
                val outcome =
                    runCatching {
                        activeRpcCount.incrementAndGet()
                        try {
                            context.executeRpc<JsonRpcSuccessResponse>(
                                request = cmd.request,
                                timeoutMs = cmd.timeoutMs,
                            )
                        } finally {
                            activeRpcCount.decrementAndGet()
                        }
                    }
                outcome.fold(
                    onSuccess = { cmd.reply.complete(it) },
                    onFailure = { e ->
                        cmd.reply.completeExceptionally(e)
                        if (e is CancellationException && !currentCoroutineContext().job.isActive) {
                            throw e
                        }
                    },
                )
            }
        }
    }

    suspend fun submit(
        tx: String,
        timeoutMs: Long,
    ): MsgSubmitTxResponse {
        val reply = CompletableDeferred<JsonRpcSuccessResponse>()
        inbox.send(
            RequestCmd(
                request = MsgSubmitTx(params = SubmitOrEvalTx(Cbor(tx))),
                timeoutMs = timeoutMs,
                reply = reply,
            ),
        )
        return try {
            reply.await() as MsgSubmitTxResponse
        } finally {
            context.afterTopLevelOperation()
        }
    }

    suspend fun evaluate(
        tx: String,
        additionalUtxo: List<UtxoResultItem>? = null,
        timeoutMs: Long,
    ): MsgEvaluateTxResponse {
        val reply = CompletableDeferred<JsonRpcSuccessResponse>()
        inbox.send(
            RequestCmd(
                request =
                    MsgEvaluateTx(
                        params =
                            EvaluateTxParams(
                                transaction = Cbor(tx),
                                additionalUtxo = additionalUtxo,
                            ),
                    ),
                timeoutMs = timeoutMs,
                reply = reply,
            ),
        )
        return try {
            reply.await() as MsgEvaluateTxResponse
        } finally {
            context.afterTopLevelOperation()
        }
    }

    internal fun onSessionReset() = Unit

    internal fun onUnexpectedActiveDisconnect(
        @Suppress("UNUSED_PARAMETER") error: IOException,
    ) = Unit

    internal fun close() {
        inbox.close()
    }
}
