package io.newm.kogmios.testsupport

import com.fasterxml.jackson.databind.JsonNode
import io.newm.kogmios.serializers.OgmiosJson
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MockOgmiosServer(
    initialBlockCount: Int = 250,
    @Volatile var rttMs: Long = 0L,
    private val maxInFlight: Int = 1_000,
) : Closeable {
    data class ChainEvent(
        val isRollback: Boolean,
        val height: Long,
        val slot: Long,
        val id: String,
    )

    data class MempoolSnapshot(
        val slot: Long,
        val txIds: List<String>,
    )

    private val serverSocket = ServerSocket(0)
    val port: Int = serverSocket.localPort

    private val serverJob = SupervisorJob()
    private val scope = CoroutineScope(serverJob + Dispatchers.IO)
    private val closed = AtomicBoolean(false)

    val totalWebSocketConnections = AtomicInteger(0)
    val activeWebSocketConnections = AtomicInteger(0)
    val totalNodeSocketsOpened: Int
        get() = totalWebSocketConnections.get() * 2
    val activeNodeSockets: Int
        get() = activeWebSocketConnections.get() * 2

    val fault1001Count = AtomicInteger(0)
    val fault2000Count = AtomicInteger(0)
    val acquireLedgerCount = AtomicInteger(0)
    val releaseLedgerCount = AtomicInteger(0)
    val acquireMempoolRequestCount = AtomicInteger(0)
    val releaseMempoolCount = AtomicInteger(0)
    val transientTipAcquireFailuresRemaining = AtomicInteger(0)

    private val chainLock = Mutex()
    private val chainEvents = ArrayList<ChainEvent>()
    private val chainWaiters = CopyOnWriteArrayList<CompletableDeferred<Unit>>()

    private val mempoolLock = Mutex()
    private var currentMempool = MempoolSnapshot(slot = 50_000L, txIds = listOf("tx-initial"))
    private val mempoolWaiters = CopyOnWriteArrayList<CompletableDeferred<MempoolSnapshot>>()

    private val activeConnections = CopyOnWriteArrayList<ClientConnection>()

    init {
        for (h in 1..initialBlockCount) {
            chainEvents.add(
                ChainEvent(
                    isRollback = false,
                    height = h.toLong(),
                    slot = h * 20L,
                    id = "block-hash-$h",
                ),
            )
        }

        scope.launch {
            while (!closed.get()) {
                val socket =
                    try {
                        serverSocket.accept()
                    } catch (_: SocketException) {
                        break
                    }
                socket.tcpNoDelay = true
                handleSocket(socket)
            }
        }
    }

    suspend fun appendBlock(
        height: Long,
        slot: Long = height * 20L,
        id: String = "block-hash-$height",
    ) {
        val waitersToWake: List<CompletableDeferred<Unit>>
        chainLock.withLock {
            chainEvents.add(ChainEvent(isRollback = false, height = height, slot = slot, id = id))
            waitersToWake = chainWaiters.toList()
            chainWaiters.clear()
        }
        waitersToWake.forEach { it.complete(Unit) }
    }

    suspend fun appendRollback(
        slot: Long,
        id: String,
    ) {
        val waitersToWake: List<CompletableDeferred<Unit>>
        chainLock.withLock {
            val latestHeight = chainEvents.lastOrNull { !it.isRollback }?.height ?: 0L
            chainEvents.add(ChainEvent(isRollback = true, height = latestHeight, slot = slot, id = id))
            waitersToWake = chainWaiters.toList()
            chainWaiters.clear()
        }
        waitersToWake.forEach { it.complete(Unit) }
    }

    suspend fun publishMempoolSnapshot(
        slot: Long,
        txIds: List<String> = emptyList(),
    ) {
        val snapshot = MempoolSnapshot(slot = slot, txIds = txIds)
        val waitersToWake: List<CompletableDeferred<MempoolSnapshot>>
        mempoolLock.withLock {
            currentMempool = snapshot
            waitersToWake = mempoolWaiters.toList()
            mempoolWaiters.clear()
        }
        waitersToWake.forEach { it.complete(snapshot) }
    }

    suspend fun closeAllActiveWebSocketsFromServer(sendCloseFrame: Boolean = true) {
        val snapshot = activeConnections.toList()
        snapshot.forEach { conn ->
            conn.closeFromServer(sendCloseFrame)
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { serverSocket.close() }
            activeConnections.toList().forEach { it.forceClose() }
            serverJob.cancel()
        }
    }

    private fun handleSocket(socket: Socket) {
        scope.launch {
            try {
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())
                val requestLines = readHttpHeaders(input)
                if (requestLines.isEmpty()) {
                    socket.close()
                    return@launch
                }
                val requestLine = requestLines.first()
                if (requestLine.startsWith("GET /health ")) {
                    writeHealthResponse(output)
                    socket.close()
                    return@launch
                }

                val headers =
                    requestLines
                        .drop(1)
                        .mapNotNull { line ->
                            val idx = line.indexOf(':')
                            if (idx <= 0) null else line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
                        }.toMap()

                val wsKey = headers["sec-websocket-key"]
                if (wsKey == null) {
                    socket.close()
                    return@launch
                }
                val wsProtocol = headers["sec-websocket-protocol"]
                val acceptKey = computeWebSocketAccept(wsKey)
                val handshake =
                    buildString {
                        append("HTTP/1.1 101 Switching Protocols\r\n")
                        append("Upgrade: websocket\r\n")
                        append("Connection: Upgrade\r\n")
                        append("Sec-WebSocket-Accept: $acceptKey\r\n")
                        if (wsProtocol != null) {
                            append("Sec-WebSocket-Protocol: $wsProtocol\r\n")
                        }
                        append("\r\n")
                    }
                output.write(handshake.toByteArray(StandardCharsets.US_ASCII))
                output.flush()

                totalWebSocketConnections.incrementAndGet()
                activeWebSocketConnections.incrementAndGet()
                val connection = ClientConnection(socket, input, output)
                activeConnections.add(connection)
                try {
                    connection.runLoop()
                } finally {
                    activeConnections.remove(connection)
                    activeWebSocketConnections.decrementAndGet()
                    connection.forceClose()
                }
            } catch (_: Throwable) {
                runCatching { socket.close() }
            }
        }
    }

    private suspend fun currentTipEvent(): ChainEvent =
        chainLock.withLock {
            chainEvents.lastOrNull { !it.isRollback }
                ?: ChainEvent(isRollback = false, height = 0L, slot = 0L, id = "origin")
        }

    private fun writeHealthResponse(output: OutputStream) {
        val tip =
            chainEvents.lastOrNull { !it.isRollback }
                ?: ChainEvent(isRollback = false, height = 1L, slot = 20L, id = "block-hash-1")
        val body =
            """{"connectionStatus":"connected","currentEpoch":100,"currentEra":"conway","lastKnownTip":{"height":${tip.height},"id":"${tip.id}","slot":${tip.slot}},"lastTipUpdate":"2026-01-01T00:00:00Z","metrics":{"activeConnections":${activeWebSocketConnections.get()},"runtimeStats":{"cpuTime":1,"currentHeapSize":2,"gcCpuTime":1,"maxHeapSize":4},"sessionDurations":{"max":1,"mean":1,"min":1},"totalConnections":${totalWebSocketConnections.get()},"totalMessages":1,"totalUnrouted":0},"network":"preprod","networkSynchronization":1.0,"slotInEpoch":100,"startTime":"2026-01-01T00:00:00Z","version":"7.0.0"}"""
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val response =
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
        output.write(response.toByteArray(StandardCharsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private data class TimedPayload(
        val deliverAtNanos: Long,
        val payload: String,
    )

    private inner class ClientConnection(
        private val socket: Socket,
        private val input: InputStream,
        private val output: OutputStream,
    ) {
        private val connJob = SupervisorJob(serverJob)
        private val connScope = CoroutineScope(connJob + Dispatchers.IO)
        private val writeMutex = Mutex()
        private val connectionClosed = AtomicBoolean(false)

        private val inboundPipeline = Channel<TimedPayload>(Channel.UNLIMITED)
        private val outboundPipeline = Channel<TimedPayload>(Channel.UNLIMITED)

        // ChainSync per-connection state
        private val inFlightNextBlocks = AtomicInteger(0)
        private val chainSyncRequests = Channel<String>(Channel.UNLIMITED)

        @Volatile
        private var chainCursorIndex: Int = 0

        @Volatile
        private var emitInitialIntersectionRollback: Boolean = false

        @Volatile
        private var intersectionPointJson: String = """"origin""""

        // StateQuery per-connection state
        @Volatile
        private var acquiredLedgerSlot: Long? = null

        // TxMonitor per-connection state
        private val txMonitorQueue = Channel<JsonNode>(Channel.UNLIMITED)
        private var mempoolAcquired: Boolean = false
        private var acquiredMempoolSnapshot: MempoolSnapshot? = null
        private var mempoolTxCursor: Int = 0

        suspend fun runLoop() {
            val outboundWriter =
                connScope.launch {
                    val readyBatch = ArrayList<String>(64)
                    for (item in outboundPipeline) {
                        val remainingNanos = item.deliverAtNanos - System.nanoTime()
                        if (remainingNanos > 0L) {
                            delay((remainingNanos + 999_999L) / 1_000_000L)
                        }
                        readyBatch.clear()
                        readyBatch.add(item.payload)
                        while (true) {
                            // Do not consume next item unless its RTT deadline has also arrived
                            val peek = outboundPipeline.tryReceive().getOrNull() ?: break
                            val nextRemaining = peek.deliverAtNanos - System.nanoTime()
                            if (nextRemaining > 0L) {
                                sendTextFrames(readyBatch)
                                readyBatch.clear()
                                delay((nextRemaining + 999_999L) / 1_000_000L)
                            }
                            readyBatch.add(peek.payload)
                        }
                        sendTextFrames(readyBatch)
                    }
                }

            val chainSyncWorker =
                connScope.launch {
                    for (reqId in chainSyncRequests) {
                        try {
                            val responseJson = nextChainSyncResponseJson(reqId)
                            inFlightNextBlocks.decrementAndGet()
                            scheduleOutbound(responseJson)
                        } catch (_: Throwable) {
                            break
                        }
                    }
                }

            val txMonitorWorker =
                connScope.launch {
                    for (node in txMonitorQueue) {
                        try {
                            val responseJson = handleTxMonitorNode(node)
                            scheduleOutbound(responseJson)
                        } catch (_: Throwable) {
                            break
                        }
                    }
                }

            val inboundProcessor =
                connScope.launch {
                    for (item in inboundPipeline) {
                        val remainingNanos = item.deliverAtNanos - System.nanoTime()
                        if (remainingNanos > 0L) {
                            delay((remainingNanos + 999_999L) / 1_000_000L)
                        }
                        dispatchJsonRpc(item.payload)
                    }
                }

            try {
                while (!connectionClosed.get()) {
                    val frame = readFrame(input) ?: break
                    when (frame.opcode) {
                        0x1 -> {
                            val text = String(frame.payload, StandardCharsets.UTF_8)
                            val halfRttNanos = (rttMs * 1_000_000L) / 2L
                            inboundPipeline.trySend(TimedPayload(System.nanoTime() + halfRttNanos, text))
                        }

                        0x8 -> {
                            writeMutex.withLock {
                                runCatching {
                                    writeFrame(output, 0x8, ByteArray(0))
                                }
                            }
                            break
                        }

                        0x9 -> {
                            writeMutex.withLock {
                                runCatching {
                                    writeFrame(output, 0xA, frame.payload)
                                }
                            }
                        }
                    }
                }
            } catch (_: EOFException) {
                // client closed
            } catch (_: SocketException) {
                // socket closed
            } finally {
                inboundPipeline.close()
                chainSyncRequests.close()
                txMonitorQueue.close()
                outboundPipeline.close()
                connJob.cancel()
                outboundWriter.cancel()
                chainSyncWorker.cancel()
                txMonitorWorker.cancel()
                inboundProcessor.cancel()
            }
        }

        private suspend fun scheduleOutbound(json: String) {
            val halfRttNanos = (rttMs * 1_000_000L) - ((rttMs * 1_000_000L) / 2L)
            outboundPipeline.send(TimedPayload(System.nanoTime() + halfRttNanos, json))
        }

        private suspend fun dispatchJsonRpc(rawJson: String) {
            val node = OgmiosJson.mapper.readTree(rawJson)
            val method = node.path("method").asText()
            val id = node.path("id").asText()

            when (method) {
                "findIntersection" -> {
                    if (inFlightNextBlocks.get() > 0) {
                        fault1001Count.incrementAndGet()
                        scheduleOutbound(
                            """{"jsonrpc":"2.0","method":"findIntersection","error":{"code":1001,"message":"Cannot interleave 'findIntersection' with 'nextBlock' requests."},"id":${quote(id)}}""",
                        )
                        return
                    }
                    val pointsNode = node.path("params").path("points")
                    val responseJson = handleFindIntersection(id, pointsNode)
                    scheduleOutbound(responseJson)
                }

                "nextBlock" -> {
                    val currentInFlight = inFlightNextBlocks.incrementAndGet()
                    if (currentInFlight > maxInFlight) {
                        forceClose()
                        return
                    }
                    chainSyncRequests.send(id)
                }

                "acquireLedgerState" -> {
                    val pointNode = node.path("params").path("point")
                    if (pointNode.isTextual && pointNode.asText() == "origin") {
                        fault2000Count.incrementAndGet()
                        scheduleOutbound(
                            """{"jsonrpc":"2.0","method":"acquireLedgerState","error":{"code":2000,"message":"Failed to acquire requested point.","data":"Target point is too old."},"id":${quote(id)}}""",
                        )
                    } else if (transientTipAcquireFailuresRemaining.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
                        fault2000Count.incrementAndGet()
                        scheduleOutbound(
                            """{"jsonrpc":"2.0","method":"acquireLedgerState","error":{"code":2000,"message":"Failed to acquire requested point.","data":"Target point rolled back."},"id":${quote(id)}}""",
                        )
                    } else {
                        acquireLedgerCount.incrementAndGet()
                        val slot = pointNode.path("slot").asLong()
                        val blockId = pointNode.path("id").asText()
                        acquiredLedgerSlot = slot
                        scheduleOutbound(
                            """{"jsonrpc":"2.0","method":"acquireLedgerState","result":{"acquired":"ledgerState","point":{"slot":$slot,"id":${quote(blockId)}}},"id":${quote(id)}}""",
                        )
                    }
                }

                "releaseLedgerState" -> {
                    releaseLedgerCount.incrementAndGet()
                    acquiredLedgerSlot = null
                    scheduleOutbound(
                        """{"jsonrpc":"2.0","method":"releaseLedgerState","result":{"released":"ledgerState"},"id":${quote(id)}}""",
                    )
                }

                "queryNetwork/tip" -> {
                    val tip = currentTipEvent()
                    scheduleOutbound(
                        """{"jsonrpc":"2.0","method":"queryNetwork/tip","result":{"slot":${tip.slot},"id":${quote(tip.id)}},"id":${quote(id)}}""",
                    )
                }

                "queryNetwork/blockHeight" -> {
                    val tip = currentTipEvent()
                    scheduleOutbound(
                        """{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":${tip.height},"id":${quote(id)}}""",
                    )
                }

                "queryLedgerState/epoch" -> {
                    val effectiveSlot = acquiredLedgerSlot ?: currentTipEvent().slot
                    val epoch = effectiveSlot / 100L
                    scheduleOutbound(
                        """{"jsonrpc":"2.0","method":"queryLedgerState/epoch","result":$epoch,"id":${quote(id)}}""",
                    )
                }

                "acquireMempool", "releaseMempool", "hasTransaction", "sizeOfMempool", "nextTransaction" -> {
                    txMonitorQueue.send(node)
                }

                "submitTransaction" -> {
                    val cbor =
                        node
                            .path("params")
                            .path("transaction")
                            .path("cbor")
                            .asText()
                    val txId = "submitted-${cbor.take(16)}"
                    scheduleOutbound(
                        """{"jsonrpc":"2.0","method":"submitTransaction","result":{"transaction":{"id":${quote(txId)}}},"id":${quote(id)}}""",
                    )
                }

                "evaluateTransaction" -> {
                    scheduleOutbound(
                        """{"jsonrpc":"2.0","method":"evaluateTransaction","result":[],"id":${quote(id)}}""",
                    )
                }
            }
        }

        private suspend fun handleFindIntersection(
            id: String,
            pointsNode: JsonNode,
        ): String {
            chainLock.withLock {
                val tip =
                    chainEvents.lastOrNull { !it.isRollback }
                        ?: ChainEvent(isRollback = false, height = 0L, slot = 0L, id = "origin")
                for (pt in pointsNode) {
                    if (pt.isTextual && pt.asText() == "origin") {
                        chainCursorIndex = 0
                        emitInitialIntersectionRollback = true
                        intersectionPointJson = """"origin""""
                        return """{"jsonrpc":"2.0","method":"findIntersection","result":{"intersection":"origin","tip":{"slot":${tip.slot},"id":${quote(tip.id)},"height":${tip.height}}},"id":${quote(id)}}"""
                    } else if (pt.isObject) {
                        val targetSlot = pt.path("slot").asLong()
                        val targetId = pt.path("id").asText()
                        val matchIdx =
                            chainEvents.indexOfLast {
                                !it.isRollback && it.slot == targetSlot && it.id == targetId
                            }
                        if (matchIdx >= 0) {
                            chainCursorIndex = matchIdx + 1
                            emitInitialIntersectionRollback = true
                            intersectionPointJson = """{"slot":$targetSlot,"id":${quote(targetId)}}"""
                            return """{"jsonrpc":"2.0","method":"findIntersection","result":{"intersection":$intersectionPointJson,"tip":{"slot":${tip.slot},"id":${quote(tip.id)},"height":${tip.height}}},"id":${quote(id)}}"""
                        }
                    }
                }
                return """{"jsonrpc":"2.0","method":"findIntersection","error":{"code":1000,"message":"No intersection found.","data":{"tip":{"slot":${tip.slot},"id":${quote(tip.id)},"height":${tip.height}}}},"id":${quote(id)}}"""
            }
        }

        private suspend fun nextChainSyncResponseJson(id: String): String {
            if (emitInitialIntersectionRollback) {
                emitInitialIntersectionRollback = false
                val tip = currentTipEvent()
                return """{"jsonrpc":"2.0","method":"nextBlock","result":{"direction":"backward","point":$intersectionPointJson,"tip":{"slot":${tip.slot},"id":${quote(tip.id)},"height":${tip.height}}},"id":${quote(id)}}"""
            }

            while (true) {
                val waiter: CompletableDeferred<Unit>?
                val nextEvent: ChainEvent?
                val tip: ChainEvent
                chainLock.withLock {
                    tip =
                        chainEvents.lastOrNull { !it.isRollback }
                            ?: ChainEvent(isRollback = false, height = 0L, slot = 0L, id = "origin")
                    if (chainCursorIndex < chainEvents.size) {
                        nextEvent = chainEvents[chainCursorIndex]
                        chainCursorIndex++
                        waiter = null
                    } else {
                        nextEvent = null
                        waiter = CompletableDeferred<Unit>().also { chainWaiters.add(it) }
                    }
                }

                if (nextEvent != null) {
                    return if (nextEvent.isRollback) {
                        val pointJson =
                            if (nextEvent.id == "origin") {
                                """"origin""""
                            } else {
                                """{"slot":${nextEvent.slot},"id":${quote(nextEvent.id)}}"""
                            }
                        """{"jsonrpc":"2.0","method":"nextBlock","result":{"direction":"backward","point":$pointJson,"tip":{"slot":${tip.slot},"id":${quote(tip.id)},"height":${tip.height}}},"id":${quote(id)}}"""
                    } else {
                        blockRollForwardJson(id = id, block = nextEvent, tip = tip)
                    }
                }

                waiter!!.await()
            }
        }

        private suspend fun handleTxMonitorNode(node: JsonNode): String {
            val method = node.path("method").asText()
            val id = node.path("id").asText()

            if (method == "acquireMempool") {
                acquireMempoolRequestCount.incrementAndGet()
                val snapshot: MempoolSnapshot
                if (!mempoolAcquired) {
                    snapshot = mempoolLock.withLock { currentMempool }
                } else {
                    val lastSlot = acquiredMempoolSnapshot?.slot ?: -1L
                    while (true) {
                        val waiter: CompletableDeferred<MempoolSnapshot>?
                        val candidate: MempoolSnapshot?
                        mempoolLock.withLock {
                            if (currentMempool.slot > lastSlot) {
                                candidate = currentMempool
                                waiter = null
                            } else {
                                candidate = null
                                waiter = CompletableDeferred<MempoolSnapshot>().also { mempoolWaiters.add(it) }
                            }
                        }
                        if (candidate != null) {
                            snapshot = candidate
                            break
                        }
                        val awaited = waiter!!.await()
                        if (awaited.slot > lastSlot) {
                            snapshot = awaited
                            break
                        }
                    }
                }
                mempoolAcquired = true
                acquiredMempoolSnapshot = snapshot
                mempoolTxCursor = 0
                return """{"jsonrpc":"2.0","method":"acquireMempool","result":{"acquired":"mempool","slot":${snapshot.slot}},"id":${quote(id)}}"""
            }

            if (!mempoolAcquired) {
                return """{"jsonrpc":"2.0","method":${quote(method)},"error":{"code":4000,"message":"You must acquire a mempool snapshot prior to accessing it."},"id":${quote(id)}}"""
            }

            return when (method) {
                "releaseMempool" -> {
                    releaseMempoolCount.incrementAndGet()
                    mempoolAcquired = false
                    acquiredMempoolSnapshot = null
                    mempoolTxCursor = 0
                    """{"jsonrpc":"2.0","method":"releaseMempool","result":{"released":"mempool"},"id":${quote(id)}}"""
                }

                "hasTransaction" -> {
                    val txId = node.path("params").path("id").asText()
                    val exists = acquiredMempoolSnapshot?.txIds?.contains(txId) == true
                    """{"jsonrpc":"2.0","method":"hasTransaction","result":$exists,"id":${quote(id)}}"""
                }

                "sizeOfMempool" -> {
                    val count = acquiredMempoolSnapshot?.txIds?.size ?: 0
                    """{"jsonrpc":"2.0","method":"sizeOfMempool","result":{"maxCapacity":{"bytes":178176},"currentSize":{"bytes":${count * 256}},"transactions":{"count":$count}},"id":${quote(id)}}"""
                }

                "nextTransaction" -> {
                    val txs = acquiredMempoolSnapshot?.txIds.orEmpty()
                    if (mempoolTxCursor < txs.size) {
                        val txId = txs[mempoolTxCursor++]
                        """{"jsonrpc":"2.0","method":"nextTransaction","result":{"transaction":{"id":${quote(txId)},"spends":"inputs","inputs":[],"outputs":[],"fee":{"ada":{"lovelace":170000}},"signatories":[]}},"id":${quote(id)}}"""
                    } else {
                        """{"jsonrpc":"2.0","method":"nextTransaction","result":{"transaction":null},"id":${quote(id)}}"""
                    }
                }

                else -> {
                    error("Unexpected TxMonitor method: $method")
                }
            }
        }

        suspend fun closeFromServer(sendCloseFrame: Boolean) {
            if (sendCloseFrame) {
                writeMutex.withLock {
                    runCatching {
                        val codeBytes = byteArrayOf(0x03, 0xE8.toByte()) // 1000 Normal Closure
                        writeFrame(output, 0x8, codeBytes)
                    }
                }
            }
            forceClose()
        }

        fun forceClose() {
            if (connectionClosed.compareAndSet(false, true)) {
                connJob.cancel()
                runCatching { socket.close() }
            }
        }

        private suspend fun sendTextFrames(texts: List<String>) {
            if (texts.isEmpty() || connectionClosed.get()) return
            writeMutex.withLock {
                if (!connectionClosed.get()) {
                    for (text in texts) {
                        writeFrame(output, 0x1, text.toByteArray(StandardCharsets.UTF_8), flush = false)
                    }
                    output.flush()
                }
            }
        }
    }

    companion object {
        private val frameCounter = AtomicLong(0L)

        private fun quote(value: String): String = OgmiosJson.mapper.writeValueAsString(value)

        private fun blockRollForwardJson(
            id: String,
            block: ChainEvent,
            tip: ChainEvent,
        ): String {
            val ancestor = if (block.height <= 1L) "origin" else "block-hash-${block.height - 1L}"
            frameCounter.incrementAndGet()
            return """{"jsonrpc":"2.0","method":"nextBlock","result":{"direction":"forward","tip":{"slot":${tip.slot},"id":${quote(tip.id)},"height":${tip.height}},"block":{"type":"praos","era":"conway","id":${quote(block.id)},"ancestor":${quote(ancestor)},"height":${block.height},"slot":${block.slot},"size":{"bytes":512},"transactions":[],"protocol":{"version":{"major":9,"minor":0}},"issuer":{"verificationKey":"vk","vrfVerificationKey":"vrf","operationalCertificate":{"count":1,"kes":{"period":1,"verificationKey":"kes"}},"leaderValue":{"output":"out","proof":"proof"}}}},"id":${quote(id)}}"""
        }

        private fun readHttpHeaders(input: InputStream): List<String> {
            val lines = ArrayList<String>()
            while (true) {
                val sb = StringBuilder()
                while (true) {
                    val b = input.read()
                    if (b == -1) {
                        if (sb.isEmpty() && lines.isEmpty()) return emptyList()
                        break
                    }
                    if (b == '\n'.code) break
                    if (b != '\r'.code) sb.append(b.toChar())
                }
                val line = sb.toString()
                if (line.isEmpty()) break
                lines.add(line)
            }
            return lines
        }

        private fun computeWebSocketAccept(key: String): String {
            val magic = "${key}258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
            val sha1 = MessageDigest.getInstance("SHA-1").digest(magic.toByteArray(StandardCharsets.US_ASCII))
            return Base64.getEncoder().encodeToString(sha1)
        }

        private class WsFrame(
            val opcode: Int,
            val payload: ByteArray,
        )

        private fun readFrame(input: InputStream): WsFrame? {
            val b0 = input.read()
            if (b0 == -1) return null
            val b1 = input.read()
            if (b1 == -1) throw EOFException()

            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var length = (b1 and 0x7F).toLong()
            if (length == 126L) {
                val hi = readByteExact(input)
                val lo = readByteExact(input)
                length = ((hi shl 8) or lo).toLong()
            } else if (length == 127L) {
                length = 0L
                repeat(8) {
                    length = (length shl 8) or readByteExact(input).toLong()
                }
            }

            val maskKey =
                if (masked) {
                    ByteArray(4).also { readFully(input, it) }
                } else {
                    null
                }

            val payload = ByteArray(length.toInt())
            readFully(input, payload)
            if (maskKey != null) {
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                }
            }
            return WsFrame(opcode = opcode, payload = payload)
        }

        private fun writeFrame(
            output: OutputStream,
            opcode: Int,
            payload: ByteArray,
            flush: Boolean = true,
        ) {
            output.write(0x80 or (opcode and 0x0F))
            val size = payload.size
            when {
                size < 126 -> {
                    output.write(size)
                }

                size <= 0xFFFF -> {
                    output.write(126)
                    output.write((size ushr 8) and 0xFF)
                    output.write(size and 0xFF)
                }

                else -> {
                    output.write(127)
                    val longSize = size.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        output.write(((longSize ushr shift) and 0xFFL).toInt())
                    }
                }
            }
            output.write(payload)
            if (flush) {
                output.flush()
            }
        }

        private fun readByteExact(input: InputStream): Int {
            val b = input.read()
            if (b == -1) throw EOFException()
            return b and 0xFF
        }

        private fun readFully(
            input: InputStream,
            target: ByteArray,
        ) {
            var offset = 0
            while (offset < target.size) {
                val read = input.read(target, offset, target.size - offset)
                if (read == -1) throw EOFException()
                offset += read
            }
        }
    }
}
