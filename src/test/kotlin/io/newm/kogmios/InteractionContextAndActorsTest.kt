package io.newm.kogmios

import com.google.common.truth.Truth.assertThat
import io.newm.kogmios.exception.KogmiosException
import io.newm.kogmios.protocols.messages.JsonRpcRequest
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgAcquireMempool
import io.newm.kogmios.protocols.messages.MsgAcquireMempoolResponse
import io.newm.kogmios.protocols.messages.MsgFindIntersect
import io.newm.kogmios.protocols.messages.MsgFindIntersectResponse
import io.newm.kogmios.protocols.messages.MsgNextBlock
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.messages.MsgReleaseMempool
import io.newm.kogmios.protocols.messages.MsgReleaseMempoolResponse
import io.newm.kogmios.protocols.model.BlockPraos
import io.newm.kogmios.protocols.model.Origin
import io.newm.kogmios.protocols.model.OriginString
import io.newm.kogmios.protocols.model.Point
import io.newm.kogmios.protocols.model.PointDetail
import io.newm.kogmios.protocols.model.Tip
import io.newm.kogmios.protocols.model.fault.FailedToAcquirePointFault
import io.newm.kogmios.protocols.model.result.AcquireMempoolResult
import io.newm.kogmios.protocols.model.result.HealthResult
import io.newm.kogmios.protocols.model.result.IntersectionFoundResult
import io.newm.kogmios.protocols.model.result.ReleaseMempoolResult
import io.newm.kogmios.protocols.model.result.RollBackward
import io.newm.kogmios.protocols.model.result.RollForward
import io.newm.kogmios.serializers.OgmiosJson
import io.newm.kogmios.testsupport.MockOgmiosServer
import java.io.IOException
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class InteractionContextAndActorsTest {
    @Test
    fun `resume validates inFlight bounds within 1 to 1000`() {
        MockOgmiosServer(initialBlockCount = 5).use { server ->
            createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                val chainSync = createChainSyncClient(context)
                assertThrows<IllegalArgumentException> {
                    chainSync.resume(listOf(OriginString()), inFlight = 0)
                }
                assertThrows<IllegalArgumentException> {
                    chainSync.resume(listOf(OriginString()), inFlight = -5)
                }
                assertThrows<IllegalArgumentException> {
                    chainSync.resume(listOf(OriginString()), inFlight = 1_001)
                }
            }
        }
    }

    @Test
    fun `pipelined resume with inFlight 50 over 10ms RTT exceeds 400 blocks per second in exact height order`() =
        runBlocking {
            val blockCount = 300
            MockOgmiosServer(initialBlockCount = blockCount, rttMs = 10L).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    assertThat(context.connect()).isTrue()
                    val chainSync = createChainSyncClient(context)

                    // Measure unpipelined sequential baseline over the exact same 10ms RTT server
                    val sequentialSample = 20
                    chainSync.findIntersect(listOf(OriginString()))
                    chainSync.nextBlock() // initial RollBackward
                    val seqStartNanos = System.nanoTime()
                    repeat(sequentialSample) {
                        chainSync.nextBlock()
                    }
                    val seqElapsedSec = (System.nanoTime() - seqStartNanos) / 1_000_000_000.0
                    val sequentialRate = sequentialSample / seqElapsedSec

                    // Warm up pipelined resume path (JIT + Jackson + WebSocket coroutine pipeline) before timing
                    val warmupEvents =
                        chainSync
                            .resume(points = listOf(OriginString()), inFlight = 50)
                            .take(60)
                            .toList()
                    assertThat(warmupEvents).hasSize(60)

                    // Measure pipelined resume(inFlight = 50) over the 10ms RTT server
                    val startNanos = System.nanoTime()
                    val events =
                        chainSync
                            .resume(points = listOf(OriginString()), inFlight = 50)
                            .take(blockCount + 1) // 1 initial RollBackward + 300 RollForward blocks
                            .toList()
                    val elapsedSec = (System.nanoTime() - startNanos) / 1_000_000_000.0
                    val pipelinedRate = blockCount / elapsedSec

                    assertThat(events.first().result).isInstanceOf(RollBackward::class.java)
                    val heights =
                        events.drop(1).map { response ->
                            val forward = response.result as RollForward
                            (forward.block as BlockPraos).height
                        }

                    assertThat(heights).containsExactlyElementsIn((1L..blockCount.toLong()).toList()).inOrder()
                    assertThat(sequentialRate).isLessThan(120.0)
                    assertThat(pipelinedRate).isGreaterThan(400.0)
                    assertThat(server.fault1001Count.get()).isEqualTo(0)
                }
            }
        }

    @Test
    fun `pausing blocks past 10 seconds at tip in ChainSync resume causes zero timeouts and drops zero events`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 2, rttMs = 0L).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val chainSync = createChainSyncClient(context)
                    val received = ArrayList<MsgNextBlockResponse>()
                    val reachedInitialTip = CompletableDeferred<Unit>()

                    val collectJob =
                        launch {
                            chainSync
                                .resume(points = listOf(OriginString()), inFlight = 10)
                                .take(6) // RollBackward(origin), Block 1, Block 2, [10.3s pause], RollBackward(1), Block 2', Block 3
                                .collect { msg ->
                                    received.add(msg)
                                    if (received.size == 3) {
                                        reachedInitialTip.complete(Unit)
                                    }
                                }
                        }

                    reachedInitialTip.await()
                    // Pause > 10 seconds (past Client.DEFAULT_REQUEST_TIMEOUT_MS = 10_000L) while blocked at tip!
                    delay(10_300L)
                    assertThat(collectJob.isActive).isTrue()

                    // Emit a RollBackward followed by two RollForwards and verify zero events were dropped
                    server.appendRollback(slot = 20L, id = "block-hash-1")
                    server.appendBlock(height = 2L, slot = 42L, id = "block-hash-2-fork")
                    server.appendBlock(height = 3L, slot = 60L, id = "block-hash-3")

                    collectJob.join()
                    assertThat(received).hasSize(6)
                    assertThat(received[0].result).isInstanceOf(RollBackward::class.java)
                    assertThat(((received[1].result as RollForward).block as BlockPraos).height).isEqualTo(1L)
                    assertThat(((received[2].result as RollForward).block as BlockPraos).height).isEqualTo(2L)
                    val forkRollback = received[3].result as RollBackward
                    assertThat((forkRollback.point as PointDetail).id).isEqualTo("block-hash-1")
                    assertThat(((received[4].result as RollForward).block as BlockPraos).id).isEqualTo("block-hash-2-fork")
                    assertThat(((received[5].result as RollForward).block as BlockPraos).height).isEqualTo(3L)
                }
            }
        }

    @Test
    fun `pausing past 180 seconds in TxMonitor and ChainSync resume causes zero timeouts and deduplicates cancelled snapshot waits`() =
        runTest {
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val mempoolRequestsSent = AtomicInteger(0)
            var pendingMempoolDeferred: CompletableDeferred<JsonRpcSuccessResponse>? = null
            var pendingMempoolId: String? = null
            var nextBlockDeferred: CompletableDeferred<JsonRpcSuccessResponse>? = null
            var nextBlockId: String? = null

            val fakeHealthJson =
                """{"connectionStatus":"connected","currentEpoch":1,"currentEra":"conway","lastKnownTip":{"height":1,"id":"tip","slot":20},"lastTipUpdate":"now","metrics":{"activeConnections":1,"runtimeStats":{"cpuTime":1,"currentHeapSize":2,"gcCpuTime":1,"maxHeapSize":4},"sessionDurations":{"max":1,"mean":1,"min":1},"totalConnections":1,"totalMessages":1,"totalUnrouted":0},"network":"preprod","networkSynchronization":1.0,"slotInEpoch":1,"startTime":"then","version":"7.0.0"}"""

            val fakeTransport =
                object : RpcTransport {
                    override suspend fun openSession(onUnexpectedClose: (RpcSessionHandle, Throwable?) -> Unit): RpcSessionHandle =
                        object : RpcSessionHandle {
                            override var isOpen: Boolean = true

                            override fun enqueue(
                                request: JsonRpcRequest,
                                deferred: CompletableDeferred<JsonRpcSuccessResponse>,
                            ) {
                                when (request) {
                                    is MsgAcquireMempool -> {
                                        val count = mempoolRequestsSent.incrementAndGet()
                                        if (count == 1) {
                                            deferred.complete(
                                                MsgAcquireMempoolResponse(
                                                    result = AcquireMempoolResult(acquired = "mempool", slot = BigInteger.valueOf(100L)),
                                                    id = request.id,
                                                ),
                                            )
                                        } else {
                                            pendingMempoolId = request.id
                                            pendingMempoolDeferred = deferred
                                        }
                                    }

                                    is MsgReleaseMempool -> {
                                        deferred.complete(
                                            MsgReleaseMempoolResponse(
                                                result = ReleaseMempoolResult(released = "mempool"),
                                                id = request.id,
                                            ),
                                        )
                                    }

                                    is MsgFindIntersect -> {
                                        deferred.complete(
                                            MsgFindIntersectResponse(
                                                result =
                                                    IntersectionFoundResult(
                                                        intersection = OriginString(),
                                                        tip = Tip(slot = 20L, id = "b1", height = 1L),
                                                    ),
                                                id = request.id,
                                            ),
                                        )
                                    }

                                    is MsgNextBlock -> {
                                        if (nextBlockDeferred == null) {
                                            nextBlockId = request.id
                                            nextBlockDeferred = deferred
                                        }
                                    }

                                    else -> {
                                        error("Unexpected request: $request")
                                    }
                                }
                            }

                            override suspend fun closeGracefully() {
                                isOpen = false
                            }
                        }

                    override suspend fun health(): HealthResult = OgmiosJson.mapper.readValue(fakeHealthJson, HealthResult::class.java)

                    override fun close() = Unit
                }

            val context =
                InteractionContextImpl(
                    websocketHost = "localhost",
                    websocketPort = 1337,
                    scopeDispatcher = testDispatcher,
                    stabilizationDelayMs = 0L,
                    transportFactory = { fakeTransport },
                )
            val txMonitor = createTxMonitorClient(context)
            val chainSync = createChainSyncClient(context)

            // Initial acquire transitions TxMonitor from Idle -> Acquired(100)
            val firstSnapshot = txMonitor.acquireMempool()
            assertThat(firstSnapshot.result.slot).isEqualTo(BigInteger.valueOf(100L))

            // Second acquireMempool awaits SendMsgAwaitAcquire; pause 200_000 ms (> 180_000 ms LONG_REQUEST_TIMEOUT_MS)
            val secondSnapshotTask = backgroundScope.async(testDispatcher) { txMonitor.acquireMempool() }
            val chainTipBlockTask =
                backgroundScope.async(testDispatcher) {
                    chainSync.resume(listOf(OriginString()), inFlight = 5).first()
                }
            runCurrent()

            advanceTimeBy(200_000L) // 200 seconds (> 180s)
            runCurrent()
            assertThat(secondSnapshotTask.isActive).isTrue()
            assertThat(chainTipBlockTask.isActive).isTrue()

            // Cancel caller waiting on acquireMempool while snapshot #2 is still pending, then deliver snapshot #2, then retry!
            secondSnapshotTask.cancelAndJoin()
            assertThat(mempoolRequestsSent.get()).isEqualTo(2)

            // Snapshot #2 arrives while no caller is awaiting — must NOT be dropped!
            pendingMempoolDeferred!!.complete(
                MsgAcquireMempoolResponse(
                    result = AcquireMempoolResult(acquired = "mempool", slot = BigInteger.valueOf(250L)),
                    id = pendingMempoolId!!,
                ),
            )
            nextBlockDeferred!!.complete(
                MsgNextBlockResponse(
                    result = RollBackward(point = OriginString(), tip = Tip(slot = 20L, id = "b1", height = 1L)),
                    id = nextBlockId!!,
                ),
            )
            runCurrent()

            val recoveredSnapshot = txMonitor.acquireMempool()
            assertThat(recoveredSnapshot.result.slot).isEqualTo(BigInteger.valueOf(250L))
            // Deduplicated: no 3rd MsgAcquireMempool was sent!
            assertThat(mempoolRequestsSent.get()).isEqualTo(2)

            val chainEvent = chainTipBlockTask.await()
            assertThat(chainEvent.result).isInstanceOf(RollBackward::class.java)

            context.shutdown()
        }

    @Test
    fun `txMonitor deduplicates in-flight acquireMempool across finite timeout cancellation over live WebSocket`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 5).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val txMonitor = createTxMonitorClient(context)
                    val initial = txMonitor.acquireMempool()
                    assertThat(initial.result.slot).isEqualTo(BigInteger.valueOf(50_000L))
                    assertThat(server.acquireMempoolRequestCount.get()).isEqualTo(1)

                    // Start second acquireMempool with a short caller timeout so it cancels while blocked on server
                    assertThrows<TimeoutCancellationException> {
                        txMonitor.acquireMempool(timeoutMs = 100L)
                    }
                    withTimeout(2_000L) {
                        while (server.acquireMempoolRequestCount.get() < 2) {
                            delay(5L)
                        }
                    }
                    assertThat(server.acquireMempoolRequestCount.get()).isEqualTo(2)

                    // Retry acquireMempool (un-timed) — must attach to the already in-flight request (#2), NOT send #3!
                    val retryDeferred = async { txMonitor.acquireMempool() }
                    delay(60L)
                    assertThat(server.acquireMempoolRequestCount.get()).isEqualTo(2)

                    // Publish consecutive snapshots 50_001 and 50_002; neither may be dropped!
                    server.publishMempoolSnapshot(slot = 50_001L, txIds = listOf("tx-a", "tx-b"))
                    val second = retryDeferred.await()
                    assertThat(second.result.slot).isEqualTo(BigInteger.valueOf(50_001L))
                    assertThat(txMonitor.hasTransaction("tx-a").result.value).isTrue()
                    assertThat(
                        txMonitor
                            .sizeOfMempool()
                            .result.transactions.count
                    ).isEqualTo(2L)

                    val thirdDeferred = async { txMonitor.acquireMempool() }
                    delay(40L)
                    server.publishMempoolSnapshot(slot = 50_002L, txIds = listOf("tx-c"))
                    val third = thirdDeferred.await()
                    assertThat(third.result.slot).isEqualTo(BigInteger.valueOf(50_002L))
                    assertThat(
                        txMonitor
                            .nextTransaction()
                            .result.transaction
                            ?.id
                    ).isEqualTo("tx-c")
                    assertThat(txMonitor.nextTransaction().result.transaction).isNull()
                    assertThat(txMonitor.releaseMempool().result.released).isEqualTo("mempool")
                }
            }
        }

    @Test
    fun `cancelling active resume blocked at tip and starting a new intersection recycles session without fault 1001`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 10, rttMs = 0L).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val chainSync = createChainSyncClient(context)
                    val reachedTip = CompletableDeferred<Unit>()
                    val firstStreamEvents = ArrayList<MsgNextBlockResponse>()

                    // Collect all 10 blocks + 1 initial RollBackward so 50 in-flight MsgNextBlock requests stay blocked at tip!
                    val streamJob =
                        launch {
                            chainSync.resume(points = listOf(OriginString()), inFlight = 50).collect { event ->
                                firstStreamEvents.add(event)
                                if (firstStreamEvents.size == 11) {
                                    reachedTip.complete(Unit)
                                }
                            }
                        }

                    reachedTip.await()
                    delay(50L) // ensure all 50 replacement MsgNextBlock requests are sitting blocked at tip on server
                    streamJob.cancelAndJoin()

                    // Immediately start a new intersection via findIntersect AND via a second resume stream!
                    val intersectPoint = PointDetail(slot = 100L, id = "block-hash-5")
                    val intersectResp = chainSync.findIntersect(listOf(intersectPoint))
                    assertThat((intersectResp.result.intersection as PointDetail).slot).isEqualTo(100L)
                    assertThat(server.fault1001Count.get()).isEqualTo(0)

                    val secondEvents =
                        chainSync
                            .resume(points = listOf(intersectPoint), inFlight = 25)
                            .take(6) // RollBackward(5) + blocks 6..10
                            .toList()
                    assertThat(secondEvents).hasSize(6)
                    assertThat(((secondEvents[1].result as RollForward).block as BlockPraos).height).isEqualTo(6L)
                    assertThat(((secondEvents[5].result as RollForward).block as BlockPraos).height).isEqualTo(10L)
                    assertThat(server.fault1001Count.get()).isEqualTo(0)
                }
            }
        }

    @Test
    fun `cancelling resume mid-chain drains buffered responses on existing WebSocket without reconnecting or fault 1001`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 200, rttMs = 2L).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    assertThat(context.connect()).isTrue()
                    val chainSync = createChainSyncClient(context)

                    // Take only 10 events with inFlight = 20 while 190 blocks remain on server so buffered responses drain quickly
                    val batch1 = chainSync.resume(points = listOf(OriginString()), inFlight = 20).take(10).toList()
                    assertThat(batch1).hasSize(10)

                    val batch2 =
                        chainSync
                            .resume(points = listOf(PointDetail(slot = 2_000L, id = "block-hash-100")), inFlight = 20)
                            .take(10)
                            .toList()
                    assertThat(batch2).hasSize(10)
                    assertThat(((batch2[1].result as RollForward).block as BlockPraos).height).isEqualTo(101L)
                    assertThat(server.fault1001Count.get()).isEqualTo(0)
                    assertThat(server.totalWebSocketConnections.get()).isEqualTo(1)
                }
            }
        }

    @Test
    fun `StateQueryClient requires explicit point and acquireTip plus withAcquiredLedgerState succeed without fault 2000`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 25).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val stateQuery = createStateQueryClient(context)
                    assertThat(context.connect()).isTrue()

                    // Explicit Origin() fails with fault 2000 on synced node
                    val originError =
                        assertThrows<KogmiosException> {
                            stateQuery.acquire(Origin())
                        }
                    assertThat(originError.jsonRpcErrorResponse.error.code).isEqualTo(2000L)
                    assertThat(originError.jsonRpcErrorResponse.error).isInstanceOf(FailedToAcquirePointFault::class.java)
                    assertThat(server.fault2000Count.get()).isEqualTo(1)

                    // acquireTip() succeeds without fault 2000 (even if 1 transient tip rollback happens!)
                    server.transientTipAcquireFailuresRemaining.set(1)
                    val tipAcquire = stateQuery.acquireTip()
                    assertThat(tipAcquire.result.point.slot).isEqualTo(500L)
                    assertThat(tipAcquire.result.point.id).isEqualTo("block-hash-25")
                    stateQuery.release()

                    // Scoped withAcquiredLedgerState(point) acquires snapshot, reads consistently at that point, and auto-releases
                    val historicalPoint = Point(PointDetail(slot = 200L, id = "block-hash-10"))
                    val historicalEpoch =
                        stateQuery.withAcquiredLedgerState(historicalPoint) { acquired ->
                            assertThat(acquired.point.slot).isEqualTo(200L)
                            epoch().result.value
                        }
                    assertThat(historicalEpoch).isEqualTo(2L) // slot 200 / 100 = 2
                    assertThat(server.releaseLedgerCount.get()).isEqualTo(2)

                    // Subsequent unacquired query uses live tip (slot 500 -> epoch 5), proving release ran!
                    assertThat(stateQuery.epoch().result.value).isEqualTo(5L)

                    // Scoped withAcquiredLedgerState() (default tip) also releases automatically when block throws!
                    assertThrows<IllegalStateException> {
                        stateQuery.withAcquiredLedgerState {
                            error("boom inside scoped query")
                        }
                    }
                    assertThat(server.releaseLedgerCount.get()).isEqualTo(3)
                }
            }
        }

    @Test
    fun `four protocol clients attached to one InteractionContext share one WebSocket and two node sockets concurrently`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 60, rttMs = 2L).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val chainSync = createChainSyncClient(context)
                    val stateQuery = createStateQueryClient(context)
                    val txMonitor = createTxMonitorClient(context)
                    val txSubmit = createTxSubmitClient(context)

                    assertThat(context.connect()).isTrue()

                    coroutineScope {
                        val syncJob =
                            async {
                                chainSync.resume(listOf(OriginString()), inFlight = 20).take(41).toList()
                            }
                        val queryJob =
                            async {
                                stateQuery.withAcquiredLedgerState {
                                    val h = blockHeight().result.value
                                    val e = epoch().result.value
                                    h to e
                                }
                            }
                        val monitorJob =
                            async {
                                val snap = txMonitor.acquireMempool()
                                val has = txMonitor.hasTransaction("tx-initial").result.value
                                txMonitor.releaseMempool()
                                snap.result.slot to has
                            }
                        val submitJob =
                            async {
                                val sub = txSubmit.submit("deadbeef01020304")
                                val eval = txSubmit.evaluate("deadbeef01020304")
                                sub.result.transaction.id to eval.result.size
                            }

                        val results = awaitAll(syncJob, queryJob, monitorJob, submitJob)

                        @Suppress("UNCHECKED_CAST")
                        val synced = results[0] as List<MsgNextBlockResponse>
                        assertThat(synced).hasSize(41)
                        assertThat(results[1]).isEqualTo(60L to 12L)
                        assertThat(results[2]).isEqualTo(BigInteger.valueOf(50_000L) to true)
                        assertThat(results[3]).isEqualTo("submitted-deadbeef01020304" to 0)
                    }

                    val health = stateQuery.health()
                    assertThat(health.connectionStatus).isEqualTo("connected")
                    assertThat(server.totalWebSocketConnections.get()).isEqualTo(1)
                    assertThat(server.activeWebSocketConnections.get()).isEqualTo(1)
                    assertThat(server.totalNodeSocketsOpened).isEqualTo(2)
                    assertThat(server.activeNodeSockets).isEqualTo(2)
                }
                withTimeout(2_000L) {
                    while (server.activeWebSocketConnections.get() != 0) {
                        delay(10L)
                    }
                }
                assertThat(server.activeWebSocketConnections.get()).isEqualTo(0)
            }
        }

    @Test
    fun `idle InteractionContext reconnects lazily after 90s server idle close without ClosedReceiveChannelException or JobCancellationException`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 30).use { server ->
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val stateQuery = createStateQueryClient(context)
                    val txSubmit = createTxSubmitClient(context)
                    val chainSync = createChainSyncClient(context)
                    val txMonitor = createTxMonitorClient(context)

                    assertThat(context.connect()).isTrue()
                    assertThat(stateQuery.blockHeight().result.value).isEqualTo(30L)
                    assertThat(server.totalWebSocketConnections.get()).isEqualTo(1)

                    // Simulate Ogmios 90-second server idle close while all four actors sit Idle
                    server.closeAllActiveWebSocketsFromServer(sendCloseFrame = true)
                    withTimeout(2_000L) {
                        while (context.isConnected) {
                            delay(10L)
                        }
                    }
                    assertThat(context.isConnected).isFalse()

                    // Subsequent calls across all four clients lazily reconnect and succeed cleanly!
                    assertThat(stateQuery.blockHeight().result.value).isEqualTo(30L)
                    assertThat(context.isConnected).isTrue()
                    assertThat(server.totalWebSocketConnections.get()).isEqualTo(2)

                    assertThat(
                        txSubmit
                            .submit("cafebabe")
                            .result.transaction.id
                    ).isEqualTo("submitted-cafebabe")
                    val snap = txMonitor.acquireMempool()
                    assertThat(snap.result.slot).isEqualTo(BigInteger.valueOf(50_000L))
                    txMonitor.releaseMempool()

                    val blocks = chainSync.resume(listOf(OriginString()), inFlight = 10).take(5).toList()
                    assertThat(blocks).hasSize(5)

                    // Also test abrupt TCP drop (no WebSocket Close frame) while Idle
                    // First drain/close any leftover ChainSync pipelined requests via explicit reconnect, then go Idle
                    assertThat(context.reconnect()).isTrue()
                    server.closeAllActiveWebSocketsFromServer(sendCloseFrame = false)
                    withTimeout(2_000L) {
                        while (context.isConnected) {
                            delay(10L)
                        }
                    }
                    assertThat(stateQuery.chainTip().result.slot).isEqualTo(600L)
                }
            }
        }

    @Test
    fun `does not silently auto-reconnect while StateQuery or TxMonitor holds Acquired snapshot or ChainSync streams blocks`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 15).use { server ->
                // 1. StateQuery holding Acquired snapshot
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val stateQuery = createStateQueryClient(context)
                    stateQuery.acquireTip()
                    val connectionsBeforeDrop = server.totalWebSocketConnections.get()

                    server.closeAllActiveWebSocketsFromServer()
                    withTimeout(2_000L) {
                        while (context.isConnected) delay(10L)
                    }

                    // Must fail instead of silently reconnecting and querying unacquired tip!
                    assertThrows<IOException> {
                        stateQuery.epoch()
                    }
                    assertThat(server.totalWebSocketConnections.get()).isEqualTo(connectionsBeforeDrop)

                    // Explicit reconnect() resets actor states and restores operation
                    assertThat(context.reconnect()).isTrue()
                    assertThat(stateQuery.epoch().result.value).isEqualTo(3L)
                }

                // 2. TxMonitor holding Acquired snapshot
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val txMonitor = createTxMonitorClient(context)
                    txMonitor.acquireMempool()
                    val connectionsBeforeDrop = server.totalWebSocketConnections.get()

                    server.closeAllActiveWebSocketsFromServer()
                    withTimeout(2_000L) {
                        while (context.isConnected) delay(10L)
                    }

                    assertThrows<IOException> {
                        txMonitor.sizeOfMempool()
                    }
                    assertThat(server.totalWebSocketConnections.get()).isEqualTo(connectionsBeforeDrop)

                    assertThat(context.reconnect()).isTrue()
                    assertThat(txMonitor.acquireMempool().result.slot).isEqualTo(BigInteger.valueOf(50_000L))
                    txMonitor.releaseMempool()
                }

                // 3. ChainSync actively streaming blocks
                createInteractionContext(websocketHost = "localhost", websocketPort = server.port).use { context ->
                    val chainSync = createChainSyncClient(context)
                    val atTip = CompletableDeferred<Unit>()
                    var count = 0

                    val streamError =
                        async {
                            assertThrows<IOException> {
                                chainSync.resume(listOf(OriginString()), inFlight = 10).collect {
                                    count++
                                    if (count == 16) {
                                        atTip.complete(Unit)
                                    }
                                }
                            }
                        }

                    atTip.await()
                    val connectionsBeforeDrop = server.totalWebSocketConnections.get()
                    server.closeAllActiveWebSocketsFromServer()
                    streamError.await()

                    // No silent auto-reconnect happened during or after active stream failure
                    assertThat(server.totalWebSocketConnections.get()).isEqualTo(connectionsBeforeDrop)
                    assertThrows<IOException> {
                        chainSync.findIntersect(listOf(OriginString()))
                    }

                    assertThat(context.reconnect()).isTrue()
                    assertThat(chainSync.findIntersect(listOf(OriginString())).result).isInstanceOf(
                        IntersectionFoundResult::class.java,
                    )
                }
            }
        }

    @Test
    @Suppress("DEPRECATION")
    fun `deprecated standalone client factories and ONE_TIME InteractionContext work cleanly`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 10).use { server ->
                // Deprecated standalone factory owns its dedicated InteractionContext
                createStateQueryClient(websocketHost = "localhost", websocketPort = server.port).use { standalone ->
                    assertThat(standalone.connect()).isTrue()
                    assertThat(standalone.isConnected).isTrue()
                    assertThat(standalone.blockHeight().result.value).isEqualTo(10L)
                }

                // ONE_TIME InteractionContext automatically closes WebSocket once operation returns to Idle
                createInteractionContext(
                    websocketHost = "localhost",
                    websocketPort = server.port,
                    interactionType = InteractionType.ONE_TIME,
                ).use { oneTime ->
                    val stateQuery = createStateQueryClient(oneTime)
                    val epochVal =
                        stateQuery.withAcquiredLedgerState {
                            // Remains connected across multi-query scoped snapshot!
                            assertThat(oneTime.isConnected).isTrue()
                            blockHeight()
                            epoch().result.value
                        }
                    assertThat(epochVal).isEqualTo(2L)
                    assertThat(oneTime.isConnected).isFalse()
                }
            }
        }

    @Test
    fun `actors survive finite request timeouts and repeated active-state disconnects never race isConnected`() =
        runBlocking {
            MockOgmiosServer(initialBlockCount = 5, rttMs = 120L).use { slowServer ->
                createInteractionContext(websocketHost = "localhost", websocketPort = slowServer.port).use { context ->
                    val stateQuery = createStateQueryClient(context)
                    val txSubmit = createTxSubmitClient(context)
                    assertThat(context.connect()).isTrue()

                    // Finite per-request timeouts throw TimeoutCancellationException without killing actor coroutines
                    assertThrows<TimeoutCancellationException> {
                        stateQuery.blockHeight(timeoutMs = 20L)
                    }
                    assertThrows<TimeoutCancellationException> {
                        txSubmit.submit("deadbeef", timeoutMs = 20L)
                    }

                    slowServer.rttMs = 0L
                    assertThat(stateQuery.blockHeight().result.value).isEqualTo(5L)
                    assertThat(
                        txSubmit
                            .submit("deadbeef")
                            .result.transaction.id
                    ).isEqualTo("submitted-deadbeef")

                    // Repeated active-state disconnects must atomically latch uncleanDisconnectCause before isConnected turns false
                    repeat(10) {
                        stateQuery.acquireTip()
                        val before = slowServer.totalWebSocketConnections.get()
                        slowServer.closeAllActiveWebSocketsFromServer(sendCloseFrame = it % 2 == 0)
                        withTimeout(2_000L) {
                            while (context.isConnected) {
                                delay(1L)
                            }
                        }
                        assertThrows<IOException> {
                            stateQuery.epoch()
                        }
                        assertThat(slowServer.totalWebSocketConnections.get()).isEqualTo(before)
                        assertThat(context.reconnect()).isTrue()
                    }
                }
            }
        }
}
