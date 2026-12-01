package io.newm.kogmios.actors

import io.newm.kogmios.InteractionContextImpl
import io.newm.kogmios.protocols.messages.Cbor
import io.newm.kogmios.protocols.messages.JsonRpcRequest
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgEvaluateTx
import io.newm.kogmios.protocols.messages.MsgEvaluateTxResponse
import io.newm.kogmios.protocols.messages.MsgSubmitTx
import io.newm.kogmios.protocols.messages.MsgSubmitTxResponse
import io.newm.kogmios.protocols.messages.SubmitOrEvalTx
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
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
                activeRpcCount.incrementAndGet()
                try {
                    val response: JsonRpcSuccessResponse =
                        context.executeRpc(
                            request = cmd.request,
                            timeoutMs = cmd.timeoutMs,
                        )
                    cmd.reply.complete(response)
                } catch (e: CancellationException) {
                    cmd.reply.completeExceptionally(e)
                    throw e
                } catch (e: Throwable) {
                    cmd.reply.completeExceptionally(e)
                } finally {
                    activeRpcCount.decrementAndGet()
                }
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
        timeoutMs: Long,
    ): MsgEvaluateTxResponse {
        val reply = CompletableDeferred<JsonRpcSuccessResponse>()
        inbox.send(
            RequestCmd(
                request = MsgEvaluateTx(params = SubmitOrEvalTx(Cbor(tx))),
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
