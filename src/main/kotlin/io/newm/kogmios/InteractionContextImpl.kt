package io.newm.kogmios

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readReason
import io.ktor.websocket.readText
import io.newm.kogmios.Client.Companion.INFINITE_REQUEST_TIMEOUT_MS
import io.newm.kogmios.actors.ChainSyncActor
import io.newm.kogmios.actors.StateQueryActor
import io.newm.kogmios.actors.TxMonitorActor
import io.newm.kogmios.actors.TxSubmitActor
import io.newm.kogmios.exception.KogmiosException
import io.newm.kogmios.protocols.messages.JsonRpcEnvelope
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.JsonRpcRequest
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.model.fault.InternalErrorFault
import io.newm.kogmios.protocols.model.fault.StringFaultData
import io.newm.kogmios.protocols.model.result.HealthResult
import io.newm.kogmios.serializers.OgmiosJson
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.Logger
import org.slf4j.LoggerFactory

internal suspend fun <T> withOptionalTimeout(
    timeoutMs: Long,
    block: suspend () -> T,
): T {
    require(timeoutMs > 0L) { "timeoutMs must be positive, was $timeoutMs" }
    return if (timeoutMs == INFINITE_REQUEST_TIMEOUT_MS) {
        block()
    } else {
        withTimeout(timeoutMs) {
            block()
        }
    }
}

internal interface RpcSessionHandle {
    val isOpen: Boolean

    val unexpectedCloseCause: IOException?
        get() = null

    fun enqueue(
        request: JsonRpcRequest,
        deferred: CompletableDeferred<JsonRpcSuccessResponse>,
    )

    suspend fun closeGracefully()
}

internal interface RpcTransport : Closeable {
    suspend fun openSession(onUnexpectedClose: (RpcSessionHandle, Throwable?) -> Unit): RpcSessionHandle?

    suspend fun health(): HealthResult
}

private data class PendingRpc(
    val request: JsonRpcRequest,
    val deferred: CompletableDeferred<JsonRpcSuccessResponse>,
)

internal class KtorRpcTransport(
    private val websocketHost: String,
    private val websocketPort: Int,
    private val secure: Boolean,
    private val ogmiosCompact: Boolean,
    private val log: Logger,
    private val stabilizationDelayMs: Long = 50L,
) : RpcTransport {
    private val transportJob = SupervisorJob()
    private val transportScope = CoroutineScope(transportJob + Dispatchers.IO + DefaultCoroutineExceptionHandler(log))
    private val closed = AtomicBoolean(false)

    private val httpClient by lazy {
        HttpClient(CIO) {
            engine {
                requestTimeout = 0L
            }
            install(WebSockets)
        }
    }

    override suspend fun openSession(onUnexpectedClose: (RpcSessionHandle, Throwable?) -> Unit): RpcSessionHandle? {
        if (closed.get()) return null
        val ready = CompletableDeferred<RpcSessionHandle?>()
        val outgoingChannel = Channel<PendingRpc>(Channel.UNLIMITED)
        val inFlightById = ConcurrentHashMap<String, PendingRequest>()
        val openFlag = AtomicBoolean(true)
        val intentionalClose = AtomicBoolean(false)
        val closedOnce = AtomicBoolean(false)
        lateinit var sessionJob: Job
        val wsSessionRef = CompletableDeferred<DefaultClientWebSocketSession>()

        val handle =
            object : RpcSessionHandle {
                @Volatile
                override var unexpectedCloseCause: IOException? = null

                override val isOpen: Boolean
                    get() = openFlag.get() && !intentionalClose.get()

                override fun enqueue(
                    request: JsonRpcRequest,
                    deferred: CompletableDeferred<JsonRpcSuccessResponse>,
                ) {
                    val existingCause = unexpectedCloseCause
                    if (!isOpen || existingCause != null) {
                        deferred.completeExceptionally(
                            existingCause ?: IOException("WebSocket session is closed."),
                        )
                        return
                    }
                    val sendResult = outgoingChannel.trySend(PendingRpc(request, deferred))
                    if (sendResult.isFailure) {
                        deferred.completeExceptionally(
                            unexpectedCloseCause
                                ?: IOException("WebSocket outgoing channel is closed.", sendResult.exceptionOrNull()),
                        )
                    }
                }

                override suspend fun closeGracefully() {
                    intentionalClose.set(true)
                    openFlag.set(false)
                    if (closedOnce.compareAndSet(false, true)) {
                        outgoingChannel.close()
                        drainPendingWithException(
                            outgoingChannel = outgoingChannel,
                            inFlightById = inFlightById,
                            exception = CancellationException("WebSocket session closed."),
                        )
                        if (wsSessionRef.isCompleted && !wsSessionRef.isCancelled) {
                            withTimeoutOrNull(1_000L) {
                                runCatching {
                                    wsSessionRef.await().close(CloseReason(CloseReason.Codes.NORMAL, "Ok"))
                                }
                            }
                        }
                        sessionJob.cancel()
                    }
                }
            }

        fun notifyUnexpectedClose(cause: Throwable?) {
            if (intentionalClose.get()) return
            if (closedOnce.compareAndSet(false, true)) {
                outgoingChannel.close()
                val ioError =
                    cause as? IOException
                        ?: IOException("WebSocket connection closed unexpectedly.", cause)
                handle.unexpectedCloseCause = ioError
                if (ready.complete(null)) {
                    openFlag.set(false)
                    drainPendingWithException(
                        outgoingChannel = outgoingChannel,
                        inFlightById = inFlightById,
                        exception = ioError,
                    )
                    return
                }
                try {
                    onUnexpectedClose(handle, ioError)
                } finally {
                    openFlag.set(false)
                    drainPendingWithException(
                        outgoingChannel = outgoingChannel,
                        inFlightById = inFlightById,
                        exception = ioError,
                    )
                }
            }
        }

        sessionJob =
            transportScope.launch {
                try {
                    httpClient.webSocket(
                        method = HttpMethod.Get,
                        host = websocketHost,
                        port = websocketPort,
                        request = {
                            if (secure) {
                                url("wss", websocketHost, websocketPort)
                            }
                            if (ogmiosCompact) {
                                headers {
                                    append("Sec-WebSocket-Protocol", "ogmios.v1:compact")
                                }
                            }
                        },
                    ) {
                        val wsSession = this
                        wsSessionRef.complete(wsSession)

                        val receiveTask =
                            async {
                                try {
                                    for (frame in wsSession.incoming) {
                                        when (frame) {
                                            is Frame.Text -> {
                                                val jsonString = frame.readText()
                                                log.debug("received: {}", jsonString)
                                                dispatchIncomingMessage(
                                                    jsonString = jsonString,
                                                    pendingRequests = inFlightById,
                                                    log = log,
                                                )
                                            }

                                            is Frame.Close -> {
                                                val reason = frame.readReason()
                                                if (!intentionalClose.get()) {
                                                    log.debug("WebSocket closed by server: {}", reason)
                                                    notifyUnexpectedClose(
                                                        ClosedReceiveChannelException(
                                                            "WebSocket closed by server: ${reason?.message ?: "closed"}",
                                                        ),
                                                    )
                                                }
                                                break
                                            }

                                            else -> {
                                                Unit
                                            }
                                        }
                                    }
                                    if (!intentionalClose.get()) {
                                        notifyUnexpectedClose(
                                            ClosedReceiveChannelException("WebSocket incoming channel closed unexpectedly."),
                                        )
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    if (!intentionalClose.get()) {
                                        log.warn("WebSocket receive loop terminated unexpectedly.", e)
                                        notifyUnexpectedClose(e)
                                    }
                                }
                            }

                        val sendTask =
                            async {
                                try {
                                    for (pending in outgoingChannel) {
                                        if (pending.deferred.isCompleted) {
                                            continue
                                        }
                                        inFlightById[pending.request.id] =
                                            PendingRequest(
                                                id = pending.request.id,
                                                method = pending.request.method,
                                                deferred = pending.deferred,
                                            )
                                        if (closedOnce.get()) {
                                            inFlightById.remove(pending.request.id)?.deferred?.completeExceptionally(
                                                handle.unexpectedCloseCause
                                                    ?: CancellationException("WebSocket session closed."),
                                            )
                                            break
                                        }
                                        val jsonString = OgmiosJson.mapper.writeValueAsString(pending.request)
                                        log.debug("sending: {}", jsonString)
                                        try {
                                            wsSession.send(Frame.Text(jsonString))
                                        } catch (sendError: Throwable) {
                                            inFlightById.remove(pending.request.id)
                                            pending.deferred.completeExceptionally(
                                                sendError as? IOException
                                                    ?: IOException("Failed to send WebSocket frame.", sendError),
                                            )
                                            throw sendError
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    if (!intentionalClose.get()) {
                                        log.warn("WebSocket send loop terminated unexpectedly.", e)
                                        notifyUnexpectedClose(e)
                                    }
                                }
                            }

                        val startupTask =
                            async {
                                if (stabilizationDelayMs > 0L) {
                                    delay(stabilizationDelayMs)
                                }
                                if (coroutineContext.job.isActive && !closedOnce.get() && !intentionalClose.get()) {
                                    ready.complete(handle)
                                } else {
                                    ready.complete(null)
                                }
                            }

                        awaitAll(receiveTask, sendTask, startupTask)
                    }
                    if (!intentionalClose.get()) {
                        notifyUnexpectedClose(ClosedReceiveChannelException("WebSocket session ended."))
                    }
                } catch (e: CancellationException) {
                    openFlag.set(false)
                    ready.complete(null)
                    throw e
                } catch (e: Throwable) {
                    if (!intentionalClose.get()) {
                        log.error("Connection Error!", e)
                        notifyUnexpectedClose(e)
                    }
                } finally {
                    openFlag.set(false)
                    ready.complete(null)
                }
            }

        return ready.await()
    }

    override suspend fun health(): HealthResult {
        val response = httpClient.get("http://$websocketHost:$websocketPort/health")
        val jsonBody = response.bodyAsText()
        return OgmiosJson.mapper.readValue(jsonBody, HealthResult::class.java)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            transportJob.cancel()
            httpClient.close()
        }
    }

    private fun drainPendingWithException(
        outgoingChannel: Channel<PendingRpc>,
        inFlightById: ConcurrentHashMap<String, PendingRequest>,
        exception: Throwable,
    ) {
        while (true) {
            val unsent = outgoingChannel.tryReceive().getOrNull() ?: break
            unsent.deferred.completeExceptionally(exception)
        }
        inFlightById.keys.toList().forEach { key ->
            inFlightById.remove(key)?.deferred?.completeExceptionally(exception)
        }
    }

    internal data class PendingRequest(
        val id: String,
        val method: String,
        val deferred: CompletableDeferred<JsonRpcSuccessResponse>,
    )

    internal sealed interface EnvelopeParseResult {
        data class Success(
            val envelope: JsonRpcEnvelope,
            val rawJson: String,
        ) : EnvelopeParseResult

        data class Failure(
            val rawJson: String,
            val cause: Throwable,
        ) : EnvelopeParseResult
    }

    internal companion object {
        internal fun parseEnvelopeResult(jsonString: String): EnvelopeParseResult =
            try {
                EnvelopeParseResult.Success(
                    envelope = OgmiosJson.decodeEnvelope(jsonString),
                    rawJson = jsonString,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EnvelopeParseResult.Failure(
                    rawJson = jsonString,
                    cause = e,
                )
            }

        internal fun dispatchIncomingMessage(
            jsonString: String,
            pendingRequests: ConcurrentHashMap<String, PendingRequest>,
            log: Logger,
        ) {
            dispatchEnvelope(
                parseResult = parseEnvelopeResult(jsonString),
                pendingRequests = pendingRequests,
                log = log,
            )
        }

        internal fun dispatchEnvelope(
            parseResult: EnvelopeParseResult,
            pendingRequests: ConcurrentHashMap<String, PendingRequest>,
            log: Logger,
        ) {
            val (envelope, rawJson) =
                when (parseResult) {
                    is EnvelopeParseResult.Failure -> {
                        log.error(
                            "Received malformed JSON-RPC envelope; keeping WebSocket session active. payload={}",
                            parseResult.rawJson,
                            parseResult.cause,
                        )
                        return
                    }

                    is EnvelopeParseResult.Success -> {
                        parseResult.envelope to parseResult.rawJson
                    }
                }

            val correlationId = envelope.correlationId
            val pendingRequest = correlationId?.let { pendingRequests.remove(it) }

            val response =
                try {
                    OgmiosJson.decodeResponse(
                        envelope = envelope,
                        expectedMethod = pendingRequest?.method,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    JsonRpcErrorResponse(
                        error =
                            InternalErrorFault(
                                code = -1,
                                message = "Error parsing JsonRpcResponse!",
                                data = StringFaultData(rawJson),
                            ),
                        id = correlationId,
                        cause = e,
                    )
                }

            when (response) {
                is JsonRpcErrorResponse -> {
                    log.error("response: {}", response)
                    if (pendingRequest != null) {
                        pendingRequest.deferred.completeExceptionally(
                            KogmiosException(
                                message = response.error.message,
                                cause = response.cause ?: IOException(response.error.message),
                                jsonRpcErrorResponse = response,
                            ),
                        )
                    } else {
                        log.error(
                            "No pending request handler found for JSON-RPC error (id={}): {}",
                            correlationId,
                            response.error,
                        )
                        log.debug("pendingRequests keys: {}", pendingRequests.keys)
                    }
                }

                is JsonRpcSuccessResponse -> {
                    log.debug("response: {}", response)
                    if (pendingRequest != null) {
                        if (envelope.method != null && envelope.method != pendingRequest.method) {
                            val mismatchError =
                                JsonRpcErrorResponse(
                                    error =
                                        InternalErrorFault(
                                            code = -1,
                                            message =
                                                "Mismatched JSON-RPC response method '${envelope.method}' for pending '${pendingRequest.method}'",
                                            data = StringFaultData(rawJson),
                                        ),
                                    id = correlationId,
                                )
                            log.error("response method mismatch: {}", mismatchError)
                            pendingRequest.deferred.completeExceptionally(
                                KogmiosException(
                                    message = mismatchError.error.message,
                                    cause = IOException(mismatchError.error.message),
                                    jsonRpcErrorResponse = mismatchError,
                                ),
                            )
                        } else {
                            pendingRequest.deferred.complete(response)
                        }
                    } else {
                        log.warn("No handler found for: {}", correlationId)
                    }
                }
            }
        }
    }
}

internal class InteractionContextImpl(
    override val websocketHost: String,
    override val websocketPort: Int,
    override val secure: Boolean = false,
    override val ogmiosCompact: Boolean = false,
    override val interactionType: InteractionType = InteractionType.LONG_RUNNING,
    loggerName: String? = null,
    internal val drainGraceMs: Long = 500L,
    scopeDispatcher: CoroutineContext = Dispatchers.IO,
    stabilizationDelayMs: Long = 50L,
    private val requireExplicitConnect: Boolean = false,
    transportFactory: ((Logger) -> RpcTransport)? = null,
) : InteractionContext,
    CoroutineScope {
    internal val log: Logger =
        if (loggerName == null) {
            LoggerFactory.getLogger(InteractionContextImpl::class.java)
        } else {
            LoggerFactory.getLogger(loggerName)
        }

    private val supervisorJob = SupervisorJob()
    override val coroutineContext: CoroutineContext =
        supervisorJob + scopeDispatcher + DefaultCoroutineExceptionHandler(log)

    private val transport: RpcTransport =
        transportFactory?.invoke(log)
            ?: KtorRpcTransport(
                websocketHost = websocketHost,
                websocketPort = websocketPort,
                secure = secure,
                ogmiosCompact = ogmiosCompact,
                log = log,
                stabilizationDelayMs = stabilizationDelayMs,
            )

    private val connectionMutex = Mutex()
    private val stateLock = Any()
    private val shutDown = AtomicBoolean(false)

    private var currentSession: RpcSessionHandle? = null

    private var hasConnectedOnce: Boolean = false

    private var uncleanDisconnectCause: IOException? = null

    internal val chainSyncActor = ChainSyncActor(this)
    internal val stateQueryActor = StateQueryActor(this)
    internal val txMonitorActor = TxMonitorActor(this)
    internal val txSubmitActor = TxSubmitActor(this)

    override val isConnected: Boolean
        get() =
            !shutDown.get() &&
                synchronized(stateLock) {
                    val session = currentSession
                    session != null && session.isOpen
                }

    override suspend fun connect(): Boolean =
        connectionMutex.withLock {
            if (shutDown.get()) {
                return@withLock false
            }
            var activeFailure: IOException? = null
            val canReuseOrBlocked: Boolean? =
                synchronized(stateLock) {
                    val existing = currentSession
                    if (existing != null && (!existing.isOpen || existing.unexpectedCloseCause != null)) {
                        currentSession = null
                        activeFailure = classifyUnexpectedCloseLocked(existing.unexpectedCloseCause)
                    }
                    when {
                        uncleanDisconnectCause != null -> false
                        currentSession != null -> true
                        else -> null
                    }
                }
            activeFailure?.let { failActiveActors(it) }
            if (canReuseOrBlocked != null) {
                return@withLock canReuseOrBlocked
            }
            val session = openSessionLocked()
            if (session != null) {
                synchronized(stateLock) {
                    hasConnectedOnce = true
                }
            }
            session != null
        }

    override suspend fun reconnect(): Boolean =
        connectionMutex.withLock {
            if (shutDown.get()) {
                return@withLock false
            }
            closeCurrentSessionLocked()
            synchronized(stateLock) {
                uncleanDisconnectCause = null
                resetAllActors()
            }
            val session = openSessionLocked()
            if (session != null) {
                synchronized(stateLock) {
                    hasConnectedOnce = true
                }
            }
            session != null
        }

    override suspend fun health(): HealthResult {
        assertNotShutDown()
        return transport.health()
    }

    internal suspend fun ensureSession(): RpcSessionHandle =
        connectionMutex.withLock {
            assertNotShutDown()
            var activeFailure: IOException? = null
            var latchedFailure: IOException? = null
            val existingOpen =
                synchronized(stateLock) {
                    if (requireExplicitConnect && !hasConnectedOnce) {
                        throw IllegalStateException("Client is not connected! Call connect() first!")
                    }
                    val existing = currentSession
                    if (existing != null && (!existing.isOpen || existing.unexpectedCloseCause != null)) {
                        currentSession = null
                        activeFailure = classifyUnexpectedCloseLocked(existing.unexpectedCloseCause)
                    }
                    latchedFailure = uncleanDisconnectCause
                    if (latchedFailure == null) currentSession else null
                }
            activeFailure?.let { failActiveActors(it) }
            latchedFailure?.let { cause ->
                throw IOException(
                    "WebSocket connection closed while protocol state was active; call reconnect() to establish a new session.",
                    cause,
                )
            }
            if (existingOpen != null) {
                return@withLock existingOpen
            }
            synchronized(stateLock) {
                resetAllActors()
            }
            openSessionLocked()
                ?: throw IOException("Failed to connect to Ogmios server at $websocketHost:$websocketPort")
        }

    internal suspend fun <R : JsonRpcSuccessResponse> executeRpc(
        request: JsonRpcRequest,
        timeoutMs: Long,
    ): R {
        val session = ensureSession()
        val deferred = CompletableDeferred<JsonRpcSuccessResponse>()
        session.enqueue(request, deferred)
        @Suppress("UNCHECKED_CAST")
        return withOptionalTimeout(timeoutMs) {
            deferred.await() as R
        }
    }

    internal suspend fun recycleForChainSync(abandoned: Collection<CompletableDeferred<*>>): RpcSessionHandle =
        connectionMutex.withLock {
            assertNotShutDown()
            if (stateQueryActor.hasAcquiredState || txMonitorActor.hasAcquiredState) {
                throw IllegalStateException(
                    "Cannot recycle InteractionContext for new ChainSync intersection while StateQuery or TxMonitor holds an acquired snapshot.",
                )
            }
            var waitedMs = 0L
            while ((stateQueryActor.isBusy || txMonitorActor.isBusy || txSubmitActor.isBusy) && waitedMs < 1_000L) {
                delay(10L)
                waitedMs += 10L
            }
            closeCurrentSessionLocked()
            abandoned.forEach { it.cancel() }
            synchronized(stateLock) {
                uncleanDisconnectCause = null
                resetAllActors()
            }
            openSessionLocked()
                ?: throw IOException("Failed to reconnect Ogmios session at $websocketHost:$websocketPort")
        }

    internal suspend fun afterTopLevelOperation() {
        if (interactionType == InteractionType.ONE_TIME && areAllActorsIdle()) {
            connectionMutex.withLock {
                if (areAllActorsIdle()) {
                    closeCurrentSessionLocked()
                    synchronized(stateLock) {
                        resetAllActors()
                    }
                }
            }
        }
    }

    override fun close() {
        shutdown()
    }

    override fun shutdown() {
        if (shutDown.compareAndSet(false, true)) {
            val sessionToClose =
                synchronized(stateLock) {
                    val existing = currentSession
                    currentSession = null
                    existing
                }
            if (sessionToClose != null) {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(1_500L) {
                        runCatching { sessionToClose.closeGracefully() }
                    }
                }
            }
            chainSyncActor.close()
            stateQueryActor.close()
            txMonitorActor.close()
            txSubmitActor.close()
            supervisorJob.cancel()
            transport.close()
        }
    }

    private suspend fun openSessionLocked(): RpcSessionHandle? {
        val opened =
            transport.openSession { closedSession, cause ->
                onTransportClosedUnexpectedly(closedSession, cause)
            } ?: return null
        var activeFailure: IOException? = null
        val accepted =
            synchronized(stateLock) {
                val earlyClose = opened.unexpectedCloseCause
                if (earlyClose != null || !opened.isOpen) {
                    activeFailure = classifyUnexpectedCloseLocked(earlyClose)
                    null
                } else {
                    currentSession = opened
                    opened
                }
            }
        activeFailure?.let { failActiveActors(it) }
        return accepted
    }

    private suspend fun closeCurrentSessionLocked() {
        val existing =
            synchronized(stateLock) {
                val current = currentSession
                currentSession = null
                current
            }
        if (existing != null) {
            runCatching { existing.closeGracefully() }
        }
    }

    private fun onTransportClosedUnexpectedly(
        closedSession: RpcSessionHandle,
        cause: Throwable?,
    ) {
        if (shutDown.get()) return
        var activeFailure: IOException? = null
        synchronized(stateLock) {
            if (currentSession !== closedSession) return
            currentSession = null
            activeFailure = classifyUnexpectedCloseLocked(cause)
        }
        activeFailure?.let { failActiveActors(it) }
    }

    private fun classifyUnexpectedCloseLocked(cause: Throwable?): IOException? =
        if (areAllActorsIdle()) {
            log.debug("WebSocket closed while all protocol actors were Idle; will reconnect lazily on demand.")
            uncleanDisconnectCause = null
            resetAllActors()
            null
        } else {
            val ioError =
                cause as? IOException
                    ?: IOException("WebSocket closed unexpectedly while protocol state was active.", cause)
            log.warn("WebSocket closed while protocol state was active; auto-reconnect suppressed.", ioError)
            uncleanDisconnectCause = ioError
            ioError
        }

    internal fun areAllActorsIdle(): Boolean =
        chainSyncActor.isIdleForDisconnect &&
            stateQueryActor.isIdleForDisconnect &&
            txMonitorActor.isIdleForDisconnect &&
            txSubmitActor.isIdleForDisconnect

    private fun resetAllActors() {
        chainSyncActor.onSessionReset()
        stateQueryActor.onSessionReset()
        txMonitorActor.onSessionReset()
        txSubmitActor.onSessionReset()
    }

    private fun failActiveActors(error: IOException) {
        chainSyncActor.onUnexpectedActiveDisconnect(error)
        stateQueryActor.onUnexpectedActiveDisconnect(error)
        txMonitorActor.onUnexpectedActiveDisconnect(error)
        txSubmitActor.onUnexpectedActiveDisconnect(error)
    }

    private fun assertNotShutDown() {
        if (shutDown.get()) {
            throw IllegalStateException("InteractionContext has been shut down.")
        }
    }
}
