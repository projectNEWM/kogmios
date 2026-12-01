package io.newm.kogmios.actors

import io.newm.kogmios.InteractionContextImpl
import io.newm.kogmios.exception.KogmiosException
import io.newm.kogmios.protocols.messages.JsonRpcRequest
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgAcquire
import io.newm.kogmios.protocols.messages.MsgAcquireResponse
import io.newm.kogmios.protocols.messages.MsgQuery
import io.newm.kogmios.protocols.messages.MsgQueryTipResponse
import io.newm.kogmios.protocols.messages.MsgRelease
import io.newm.kogmios.protocols.messages.MsgReleaseResponse
import io.newm.kogmios.protocols.model.Point
import io.newm.kogmios.protocols.model.PointDetail
import io.newm.kogmios.protocols.model.PointOrOrigin
import io.newm.kogmios.protocols.model.fault.FailedToAcquirePointFault
import io.newm.kogmios.protocols.model.result.AcquireResult
import io.newm.kogmios.withOptionalTimeout
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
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

internal class StateQueryActor(
    private val context: InteractionContextImpl,
) {
    private sealed interface State {
        data object Idle : State

        data class Acquired(
            val point: PointDetail,
        ) : State
    }

    private sealed interface Command {
        data class AcquireCmd(
            val pointOrOrigin: PointOrOrigin,
            val timeoutMs: Long,
            val reply: CompletableDeferred<MsgAcquireResponse>,
        ) : Command

        data class AcquireTipCmd(
            val timeoutMs: Long,
            val reply: CompletableDeferred<MsgAcquireResponse>,
        ) : Command

        data class ReleaseCmd(
            val timeoutMs: Long,
            val reply: CompletableDeferred<MsgReleaseResponse>,
        ) : Command

        data class QueryCmd(
            val request: JsonRpcRequest,
            val timeoutMs: Long,
            val reply: CompletableDeferred<JsonRpcSuccessResponse>,
        ) : Command
    }

    private class ScopedLedgerLease(
        val actor: StateQueryActor,
    ) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<ScopedLedgerLease>
    }

    private val inbox = Channel<Command>(Channel.UNLIMITED)
    private val scopedLeaseMutex = Mutex()
    private val activeRpcCount = AtomicInteger(0)

    @Volatile
    private var state: State = State.Idle

    val hasAcquiredState: Boolean
        get() = state is State.Acquired

    val isBusy: Boolean
        get() = activeRpcCount.get() > 0

    val isIdleForDisconnect: Boolean
        get() = !hasAcquiredState && !isBusy

    init {
        context.launch {
            for (cmd in inbox) {
                when (cmd) {
                    is Command.AcquireCmd -> handleAcquire(cmd)
                    is Command.AcquireTipCmd -> handleAcquireTip(cmd)
                    is Command.ReleaseCmd -> handleRelease(cmd)
                    is Command.QueryCmd -> handleQuery(cmd)
                }
            }
        }
    }

    suspend fun acquire(
        pointOrOrigin: PointOrOrigin,
        timeoutMs: Long,
    ): MsgAcquireResponse {
        val reply = CompletableDeferred<MsgAcquireResponse>()
        inbox.send(Command.AcquireCmd(pointOrOrigin, timeoutMs, reply))
        return reply.await()
    }

    suspend fun acquireTip(timeoutMs: Long): MsgAcquireResponse {
        val reply = CompletableDeferred<MsgAcquireResponse>()
        inbox.send(Command.AcquireTipCmd(timeoutMs, reply))
        return reply.await()
    }

    suspend fun release(timeoutMs: Long): MsgReleaseResponse {
        val reply = CompletableDeferred<MsgReleaseResponse>()
        inbox.send(Command.ReleaseCmd(timeoutMs, reply))
        return try {
            reply.await()
        } finally {
            if (currentCoroutineContext()[ScopedLedgerLease]?.actor !== this) {
                context.afterTopLevelOperation()
            }
        }
    }

    suspend fun <R : JsonRpcSuccessResponse> query(
        request: JsonRpcRequest,
        timeoutMs: Long,
    ): R {
        val reply = CompletableDeferred<JsonRpcSuccessResponse>()
        inbox.send(Command.QueryCmd(request, timeoutMs, reply))
        @Suppress("UNCHECKED_CAST")
        return try {
            reply.await() as R
        } finally {
            if (currentCoroutineContext()[ScopedLedgerLease]?.actor !== this) {
                context.afterTopLevelOperation()
            }
        }
    }

    suspend fun <T> withAcquiredLedgerState(
        pointOrOrigin: PointOrOrigin?,
        timeoutMs: Long,
        block: suspend (AcquireResult) -> T,
    ): T {
        val alreadyHoldingLease = currentCoroutineContext()[ScopedLedgerLease]?.actor === this
        return if (alreadyHoldingLease) {
            runScopedAcquireAndRelease(pointOrOrigin, timeoutMs, block)
        } else {
            scopedLeaseMutex.withLock {
                withContext(ScopedLedgerLease(this)) {
                    runScopedAcquireAndRelease(pointOrOrigin, timeoutMs, block)
                }
            }
        }
    }

    internal fun onSessionReset() {
        state = State.Idle
    }

    internal fun onUnexpectedActiveDisconnect(
        @Suppress("UNUSED_PARAMETER") error: IOException,
    ) {
        state = State.Idle
    }

    internal fun close() {
        inbox.close()
        state = State.Idle
    }

    private suspend fun <T> runScopedAcquireAndRelease(
        pointOrOrigin: PointOrOrigin?,
        timeoutMs: Long,
        block: suspend (AcquireResult) -> T,
    ): T {
        val acquireResponse =
            if (pointOrOrigin != null) {
                acquire(pointOrOrigin, timeoutMs)
            } else {
                acquireTip(timeoutMs)
            }
        return try {
            block(acquireResponse.result)
        } finally {
            withContext(NonCancellable) {
                if (context.isConnected) {
                    runCatching { release(timeoutMs) }
                }
                context.afterTopLevelOperation()
            }
        }
    }

    private suspend fun handleAcquire(cmd: Command.AcquireCmd) {
        val outcome =
            runCatching {
                activeRpcCount.incrementAndGet()
                try {
                    val response: MsgAcquireResponse =
                        context.executeRpc(
                            request = MsgAcquire(params = cmd.pointOrOrigin),
                            timeoutMs = cmd.timeoutMs,
                        )
                    state = State.Acquired(response.result.point)
                    response
                } catch (e: KogmiosException) {
                    if (e.jsonRpcErrorResponse.error is FailedToAcquirePointFault) {
                        state = State.Idle
                    }
                    throw e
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

    private suspend fun handleAcquireTip(cmd: Command.AcquireTipCmd) {
        val outcome =
            runCatching {
                activeRpcCount.incrementAndGet()
                try {
                    val response =
                        withOptionalTimeout(cmd.timeoutMs) {
                            var lastException: KogmiosException? = null
                            repeat(3) {
                                val session = context.ensureSession()
                                val tipMsg = MsgQuery(method = MsgQuery.METHOD_QUERY_NETWORK_TIP)
                                val tipDeferred = CompletableDeferred<JsonRpcSuccessResponse>()
                                session.enqueue(tipMsg, tipDeferred)
                                val tipResponse = tipDeferred.await() as MsgQueryTipResponse
                                val point = Point(tipResponse.result.toPointDetail())

                                val acquireMsg = MsgAcquire(params = point)
                                val acquireDeferred = CompletableDeferred<JsonRpcSuccessResponse>()
                                session.enqueue(acquireMsg, acquireDeferred)
                                try {
                                    return@withOptionalTimeout acquireDeferred.await() as MsgAcquireResponse
                                } catch (e: KogmiosException) {
                                    if (e.jsonRpcErrorResponse.error is FailedToAcquirePointFault) {
                                        state = State.Idle
                                        lastException = e
                                    } else {
                                        throw e
                                    }
                                }
                            }
                            throw lastException!!
                        }
                    state = State.Acquired(response.result.point)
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

    private suspend fun handleRelease(cmd: Command.ReleaseCmd) {
        val outcome =
            runCatching {
                activeRpcCount.incrementAndGet()
                try {
                    val response: MsgReleaseResponse =
                        context.executeRpc(
                            request = MsgRelease(),
                            timeoutMs = cmd.timeoutMs,
                        )
                    state = State.Idle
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

    private suspend fun handleQuery(cmd: Command.QueryCmd) {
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
