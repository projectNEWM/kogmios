package io.newm.kogmios.actors

import io.newm.kogmios.ChainSyncClient.Companion.DEFAULT_IN_FLIGHT
import io.newm.kogmios.ChainSyncClient.Companion.MAX_IN_FLIGHT
import io.newm.kogmios.Client.Companion.DEFAULT_REQUEST_TIMEOUT_MS
import io.newm.kogmios.InteractionContextImpl
import io.newm.kogmios.RpcSessionHandle
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgFindIntersect
import io.newm.kogmios.protocols.messages.MsgFindIntersectResponse
import io.newm.kogmios.protocols.messages.MsgNextBlock
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.messages.MsgQuery
import io.newm.kogmios.protocols.messages.MsgQueryTipResponse
import io.newm.kogmios.protocols.model.FindIntersect
import io.newm.kogmios.protocols.model.PointDetailOrOrigin
import io.newm.kogmios.withOptionalTimeout
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class ChainSyncActor(
    private val context: InteractionContextImpl,
) {
    private sealed interface State {
        data object Idle : State

        data class Intersected(
            val point: PointDetailOrOrigin,
        ) : State

        data class Streaming(
            val token: Long,
        ) : State
    }

    private sealed interface Command {
        data class FindIntersectCmd(
            val points: List<PointDetailOrOrigin>,
            val timeoutMs: Long,
            val reply: CompletableDeferred<MsgFindIntersectResponse>,
        ) : Command

        data class NextBlockCmd(
            val timeoutMs: Long,
            val reply: CompletableDeferred<MsgNextBlockResponse>,
        ) : Command

        data class StartResumeCmd(
            val points: List<PointDetailOrOrigin>?,
            val inFlight: Int,
            val collectorJob: Job,
            val reply: CompletableDeferred<ResumeStream>,
        ) : Command

        data class StopResumeCmd(
            val token: Long,
            val reply: CompletableDeferred<Unit>,
        ) : Command
    }

    internal class ResumeStream(
        val token: Long,
        val collectorJob: Job,
        private val session: RpcSessionHandle,
        initialWindow: List<CompletableDeferred<MsgNextBlockResponse>>,
    ) {
        private val lock = Mutex()
        private val window = ArrayDeque<CompletableDeferred<MsgNextBlockResponse>>(initialWindow)

        suspend fun peekHead(): CompletableDeferred<MsgNextBlockResponse> =
            lock.withLock {
                window.firstOrNull()
                    ?: throw IOException("ChainSync pipelined window unexpectedly empty.")
            }

        suspend fun popHeadAndRefill() =
            lock.withLock {
                if (window.isNotEmpty()) {
                    window.removeFirst()
                }
                val nextDeferred = enqueueNextBlockOn(session)
                window.addLast(nextDeferred)
            }

        suspend fun drainRemaining(): List<CompletableDeferred<MsgNextBlockResponse>> =
            lock.withLock {
                val remaining = window.filterNot { it.isCompleted }
                window.clear()
                remaining
            }

        suspend fun failAll(error: Throwable) =
            lock.withLock {
                window.forEach { it.completeExceptionally(error) }
            }
    }

    private val inbox = Channel<Command>(Channel.UNLIMITED)
    private val tokenGenerator = AtomicLong(0L)
    private val activeRpcCount = AtomicInteger(0)

    @Volatile
    private var state: State = State.Idle

    @Volatile
    private var activeStream: ResumeStream? = null

    private val drainingDeferreds = ArrayList<CompletableDeferred<MsgNextBlockResponse>>()

    val isStreaming: Boolean
        get() = activeStream?.collectorJob?.isActive == true

    val isBusy: Boolean
        get() = activeRpcCount.get() > 0

    val isIdleForDisconnect: Boolean
        get() = !isStreaming && !isBusy

    init {
        context.launch {
            for (cmd in inbox) {
                when (cmd) {
                    is Command.FindIntersectCmd -> handleFindIntersect(cmd)
                    is Command.NextBlockCmd -> handleNextBlock(cmd)
                    is Command.StartResumeCmd -> handleStartResume(cmd)
                    is Command.StopResumeCmd -> handleStopResume(cmd)
                }
            }
        }
    }

    suspend fun findIntersect(
        points: List<PointDetailOrOrigin>,
        timeoutMs: Long,
    ): MsgFindIntersectResponse {
        val reply = CompletableDeferred<MsgFindIntersectResponse>()
        inbox.send(Command.FindIntersectCmd(points, timeoutMs, reply))
        return try {
            reply.await()
        } finally {
            context.afterTopLevelOperation()
        }
    }

    suspend fun nextBlock(timeoutMs: Long): MsgNextBlockResponse {
        val reply = CompletableDeferred<MsgNextBlockResponse>()
        inbox.send(Command.NextBlockCmd(timeoutMs, reply))
        return try {
            withOptionalTimeout(timeoutMs) {
                reply.await()
            }
        } finally {
            context.afterTopLevelOperation()
        }
    }

    fun resume(
        points: List<PointDetailOrOrigin>?,
        inFlight: Int = DEFAULT_IN_FLIGHT,
    ): Flow<MsgNextBlockResponse> {
        require(inFlight in 1..MAX_IN_FLIGHT) {
            "inFlight must be in 1..$MAX_IN_FLIGHT, was $inFlight"
        }
        return flow {
            val collectorJob = currentCoroutineContext().job
            val startReply = CompletableDeferred<ResumeStream>()
            inbox.send(Command.StartResumeCmd(points, inFlight, collectorJob, startReply))
            val stream = startReply.await()
            try {
                while (true) {
                    val head = stream.peekHead()
                    val response = head.await()
                    stream.popHeadAndRefill()
                    emit(response)
                }
            } finally {
                withContext(NonCancellable) {
                    val stopReply = CompletableDeferred<Unit>()
                    if (inbox.trySend(Command.StopResumeCmd(stream.token, stopReply)).isSuccess) {
                        withTimeoutOrNull(1_000L) {
                            stopReply.await()
                        }
                    }
                    context.afterTopLevelOperation()
                }
            }
        }
    }

    internal fun onSessionReset() {
        state = State.Idle
        activeStream = null
        drainingDeferreds.clear()
    }

    internal fun onUnexpectedActiveDisconnect(error: IOException) {
        val stream = activeStream
        activeStream = null
        state = State.Idle
        drainingDeferreds.clear()
        if (stream != null) {
            context.launch {
                stream.failAll(error)
            }
        }
    }

    internal fun close() {
        inbox.close()
        drainingDeferreds.clear()
        activeStream = null
        state = State.Idle
    }

    private suspend fun handleFindIntersect(cmd: Command.FindIntersectCmd) {
        val outcome =
            runCatching {
                activeRpcCount.incrementAndGet()
                try {
                    ensureNoActiveStream()
                    val session = drainOrRecycleAndEnsureSession()
                    val response = sendFindIntersectOn(session, cmd.points, cmd.timeoutMs)
                    state = State.Intersected(response.result.intersection)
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

    private suspend fun handleNextBlock(cmd: Command.NextBlockCmd) {
        val outcome =
            runCatching {
                activeRpcCount.incrementAndGet()
                try {
                    ensureNoActiveStream()
                    val session = drainOrRecycleAndEnsureSession()
                    val deferred = enqueueNextBlockOn(session)
                    try {
                        withOptionalTimeout(cmd.timeoutMs) {
                            deferred.await()
                        }
                    } catch (timeoutOrCancel: CancellationException) {
                        if (!deferred.isCompleted) {
                            drainingDeferreds.add(deferred)
                        }
                        throw timeoutOrCancel
                    }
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

    private suspend fun handleStartResume(cmd: Command.StartResumeCmd) {
        val outcome =
            runCatching {
                activeRpcCount.incrementAndGet()
                try {
                    ensureNoActiveStream()
                    val session = drainOrRecycleAndEnsureSession()

                    val targetPoints =
                        when {
                            cmd.points != null -> {
                                cmd.points
                            }

                            state is State.Intersected -> {
                                null
                            }

                            else -> {
                                val tipResponse = sendQueryTipOn(session, DEFAULT_REQUEST_TIMEOUT_MS)
                                listOf(tipResponse.result.toPointDetail())
                            }
                        }

                    if (targetPoints != null) {
                        val intersectResponse = sendFindIntersectOn(session, targetPoints, DEFAULT_REQUEST_TIMEOUT_MS)
                        state = State.Intersected(intersectResponse.result.intersection)
                    }

                    val token = tokenGenerator.incrementAndGet()
                    val initialWindow = ArrayList<CompletableDeferred<MsgNextBlockResponse>>(cmd.inFlight)
                    repeat(cmd.inFlight) {
                        initialWindow.add(enqueueNextBlockOn(session))
                    }

                    val stream =
                        ResumeStream(
                            token = token,
                            collectorJob = cmd.collectorJob,
                            session = session,
                            initialWindow = initialWindow,
                        )
                    activeStream = stream
                    state = State.Streaming(token)
                    stream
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

    private suspend fun handleStopResume(cmd: Command.StopResumeCmd) {
        try {
            val current = activeStream
            if (current != null && current.token == cmd.token) {
                val remaining = current.drainRemaining()
                drainingDeferreds.addAll(remaining)
                activeStream = null
                state = State.Idle
            }
        } finally {
            cmd.reply.complete(Unit)
        }
    }

    private suspend fun ensureNoActiveStream() {
        val current = activeStream ?: return
        if (!current.collectorJob.isActive) {
            val remaining = current.drainRemaining()
            drainingDeferreds.addAll(remaining)
            activeStream = null
            state = State.Idle
        } else {
            throw IllegalStateException(
                "ChainSync is currently streaming via resume(); cancel the active Flow before starting another ChainSync operation.",
            )
        }
    }

    private suspend fun drainOrRecycleAndEnsureSession(): RpcSessionHandle {
        drainingDeferreds.removeAll { it.isCompleted }
        if (drainingDeferreds.isNotEmpty()) {
            if (context.drainGraceMs > 0L) {
                withTimeoutOrNull(context.drainGraceMs) {
                    runCatching { drainingDeferreds.awaitAll() }
                }
                drainingDeferreds.removeAll { it.isCompleted }
            }
            if (drainingDeferreds.isNotEmpty()) {
                val toAbandon = drainingDeferreds.toList()
                drainingDeferreds.clear()
                state = State.Idle
                return context.recycleForChainSync(toAbandon)
            }
        }
        return context.ensureSession()
    }

    private suspend fun sendFindIntersectOn(
        session: RpcSessionHandle,
        points: List<PointDetailOrOrigin>,
        timeoutMs: Long,
    ): MsgFindIntersectResponse {
        val msg = MsgFindIntersect(params = FindIntersect(points))
        val deferred = CompletableDeferred<JsonRpcSuccessResponse>()
        session.enqueue(msg, deferred)
        return withOptionalTimeout(timeoutMs) {
            deferred.await() as MsgFindIntersectResponse
        }
    }

    private suspend fun sendQueryTipOn(
        session: RpcSessionHandle,
        timeoutMs: Long,
    ): MsgQueryTipResponse {
        val msg = MsgQuery(method = MsgQuery.METHOD_QUERY_NETWORK_TIP)
        val deferred = CompletableDeferred<JsonRpcSuccessResponse>()
        session.enqueue(msg, deferred)
        return withOptionalTimeout(timeoutMs) {
            deferred.await() as MsgQueryTipResponse
        }
    }

    companion object {
        private fun enqueueNextBlockOn(session: RpcSessionHandle): CompletableDeferred<MsgNextBlockResponse> {
            val msg = MsgNextBlock()
            val rawDeferred = CompletableDeferred<JsonRpcSuccessResponse>()
            val typedDeferred = CompletableDeferred<MsgNextBlockResponse>()
            rawDeferred.invokeOnCompletion { error ->
                if (error != null) {
                    typedDeferred.completeExceptionally(error)
                } else {
                    try {
                        typedDeferred.complete(rawDeferred.getCompleted() as MsgNextBlockResponse)
                    } catch (castError: Throwable) {
                        typedDeferred.completeExceptionally(castError)
                    }
                }
            }
            session.enqueue(msg, rawDeferred)
            return typedDeferred
        }
    }
}
