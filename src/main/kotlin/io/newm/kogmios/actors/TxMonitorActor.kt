package io.newm.kogmios.actors

import io.newm.kogmios.InteractionContextImpl
import io.newm.kogmios.protocols.messages.JsonRpcRequest
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgAcquireMempool
import io.newm.kogmios.protocols.messages.MsgAcquireMempoolResponse
import io.newm.kogmios.protocols.messages.MsgReleaseMempool
import io.newm.kogmios.protocols.messages.MsgReleaseMempoolResponse
import io.newm.kogmios.withOptionalTimeout
import java.io.IOException
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class TxMonitorActor(
    private val context: InteractionContextImpl,
) {
    internal sealed interface State {
        data object Idle : State

        data class Acquired(
            val slot: BigInteger,
        ) : State
    }

    private sealed interface Command {
        data class GetOrStartAcquireCmd(
            val reply: CompletableDeferred<CompletableDeferred<MsgAcquireMempoolResponse>>,
        ) : Command

        data class FinishAcquireCmd(
            val deferred: CompletableDeferred<MsgAcquireMempoolResponse>,
            val succeeded: Boolean,
            val reply: CompletableDeferred<Unit>,
        ) : Command

        data class ReleaseMempoolCmd(
            val timeoutMs: Long,
            val reply: CompletableDeferred<MsgReleaseMempoolResponse>,
        ) : Command

        data class QueryMempoolCmd(
            val request: JsonRpcRequest,
            val timeoutMs: Long,
            val reply: CompletableDeferred<JsonRpcSuccessResponse>,
        ) : Command
    }

    private val inbox = Channel<Command>(Channel.UNLIMITED)
    private val callerMutex = Mutex()
    private val activeRpcCount = AtomicInteger(0)

    @Volatile
    private var state: State = State.Idle

    @Volatile
    private var pendingAcquire: CompletableDeferred<MsgAcquireMempoolResponse>? = null

    val hasAcquiredState: Boolean
        get() = state is State.Acquired || pendingAcquire != null

    val isBusy: Boolean
        get() = activeRpcCount.get() > 0

    val isIdleForDisconnect: Boolean
        get() = !hasAcquiredState && !isBusy

    init {
        context.launch {
            for (cmd in inbox) {
                when (cmd) {
                    is Command.GetOrStartAcquireCmd -> handleGetOrStartAcquire(cmd)
                    is Command.FinishAcquireCmd -> handleFinishAcquire(cmd)
                    is Command.ReleaseMempoolCmd -> handleReleaseMempool(cmd)
                    is Command.QueryMempoolCmd -> handleQueryMempool(cmd)
                }
            }
        }
    }

    suspend fun acquireMempool(timeoutMs: Long): MsgAcquireMempoolResponse =
        callerMutex.withLock {
            val startReply = CompletableDeferred<CompletableDeferred<MsgAcquireMempoolResponse>>()
            inbox.send(Command.GetOrStartAcquireCmd(startReply))
            val acquireDeferred = startReply.await()

            val response =
                try {
                    withOptionalTimeout(timeoutMs) {
                        acquireDeferred.await()
                    }
                } catch (cancel: CancellationException) {
                    // Keep pendingAcquire alive so a subsequent retry deduplicates and never drops this snapshot!
                    throw cancel
                } catch (failure: Throwable) {
                    withContext(NonCancellable) {
                        val finishReply = CompletableDeferred<Unit>()
                        if (inbox.trySend(Command.FinishAcquireCmd(acquireDeferred, succeeded = false, finishReply)).isSuccess) {
                            finishReply.await()
                        }
                    }
                    throw failure
                }

            withContext(NonCancellable) {
                val finishReply = CompletableDeferred<Unit>()
                if (inbox.trySend(Command.FinishAcquireCmd(acquireDeferred, succeeded = true, finishReply)).isSuccess) {
                    finishReply.await()
                }
            }
            response
        }

    suspend fun releaseMempool(timeoutMs: Long): MsgReleaseMempoolResponse =
        callerMutex.withLock {
            val reply = CompletableDeferred<MsgReleaseMempoolResponse>()
            inbox.send(Command.ReleaseMempoolCmd(timeoutMs, reply))
            try {
                reply.await()
            } finally {
                context.afterTopLevelOperation()
            }
        }

    suspend fun <R : JsonRpcSuccessResponse> queryMempool(
        request: JsonRpcRequest,
        timeoutMs: Long,
    ): R =
        callerMutex.withLock {
            val reply = CompletableDeferred<JsonRpcSuccessResponse>()
            inbox.send(Command.QueryMempoolCmd(request, timeoutMs, reply))
            @Suppress("UNCHECKED_CAST")
            reply.await() as R
        }

    internal fun onSessionReset() {
        state = State.Idle
        pendingAcquire = null
    }

    internal fun onUnexpectedActiveDisconnect(error: IOException) {
        val inFlight = pendingAcquire
        pendingAcquire = null
        state = State.Idle
        inFlight?.completeExceptionally(error)
    }

    internal fun close() {
        inbox.close()
        pendingAcquire?.cancel()
        pendingAcquire = null
        state = State.Idle
    }

    private suspend fun handleGetOrStartAcquire(cmd: Command.GetOrStartAcquireCmd) {
        try {
            val existing = pendingAcquire
            if (existing != null && !(existing.isCompleted && existing.getCompletionExceptionOrNull() != null)) {
                cmd.reply.complete(existing)
                return
            }

            val session = context.ensureSession()
            val msg = MsgAcquireMempool()
            val rawDeferred = CompletableDeferred<JsonRpcSuccessResponse>()
            val typedDeferred = CompletableDeferred<MsgAcquireMempoolResponse>()
            pendingAcquire = typedDeferred

            rawDeferred.invokeOnCompletion { error ->
                if (error != null) {
                    typedDeferred.completeExceptionally(error)
                } else {
                    try {
                        val response = rawDeferred.getCompleted() as MsgAcquireMempoolResponse
                        state = State.Acquired(response.result.slot)
                        typedDeferred.complete(response)
                    } catch (castError: Throwable) {
                        typedDeferred.completeExceptionally(castError)
                    }
                }
            }

            session.enqueue(msg, rawDeferred)
            cmd.reply.complete(typedDeferred)
        } catch (e: CancellationException) {
            cmd.reply.completeExceptionally(e)
            if (!currentCoroutineContext().job.isActive) {
                throw e
            }
        } catch (e: Throwable) {
            cmd.reply.completeExceptionally(e)
        }
    }

    private fun handleFinishAcquire(cmd: Command.FinishAcquireCmd) {
        val wasCurrentPending = pendingAcquire === cmd.deferred
        if (wasCurrentPending) {
            pendingAcquire = null
        }
        if (wasCurrentPending &&
            cmd.succeeded &&
            cmd.deferred.isCompleted &&
            cmd.deferred.getCompletionExceptionOrNull() == null
        ) {
            state =
                State.Acquired(
                    cmd.deferred
                        .getCompleted()
                        .result.slot,
                )
        }
        cmd.reply.complete(Unit)
    }

    private suspend fun handleReleaseMempool(cmd: Command.ReleaseMempoolCmd) {
        val outcome =
            runCatching {
                activeRpcCount.incrementAndGet()
                try {
                    val unclaimed = pendingAcquire
                    if (unclaimed != null && unclaimed.isCompleted) {
                        pendingAcquire = null
                    }
                    val response: MsgReleaseMempoolResponse =
                        context.executeRpc(
                            request = MsgReleaseMempool(),
                            timeoutMs = cmd.timeoutMs,
                        )
                    state = State.Idle
                    pendingAcquire = null
                    response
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

    private suspend fun handleQueryMempool(cmd: Command.QueryMempoolCmd) {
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
