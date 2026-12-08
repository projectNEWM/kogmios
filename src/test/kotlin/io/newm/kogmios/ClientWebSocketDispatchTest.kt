package io.newm.kogmios

import com.google.common.truth.Truth.assertThat
import io.newm.kogmios.exception.KogmiosException
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgQueryBlockHeightResponse
import io.newm.kogmios.protocols.messages.MsgQueryEpochResponse
import io.newm.kogmios.protocols.model.Origin
import io.newm.kogmios.protocols.model.PointDetail
import io.newm.kogmios.protocols.model.fault.EvaluateTransactionDeserializationErrorFault
import io.newm.kogmios.protocols.model.fault.ExecutionBudgetOutOfBoundsFault
import io.newm.kogmios.protocols.model.fault.InternalErrorFault
import io.newm.kogmios.protocols.model.fault.UnexpectedMempoolErrorFault
import io.newm.kogmios.protocols.model.fault.UnknownFault
import io.newm.kogmios.serializers.OgmiosJson
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.slf4j.LoggerFactory

class ClientWebSocketDispatchTest {
    @Test
    fun `dispatchIncomingMessage correlates strict RPC responses handles null-id errors and isolates payload failures`() =
        runBlocking {
            val pendingRequests = ConcurrentHashMap<String, KtorRpcTransport.PendingRequest>()
            val log = LoggerFactory.getLogger(ClientWebSocketDispatchTest::class.java)

            // 1. Unmatched null-ID, missing-ID, unknown-ID errors, and malformed frames never throw NPE or disturb pending requests
            val deferred1 = CompletableDeferred<JsonRpcSuccessResponse>()
            pendingRequests["req-ok"] =
                KtorRpcTransport.PendingRequest(
                    id = "req-ok",
                    method = "queryNetwork/blockHeight",
                    deferred = deferred1,
                )

            KtorRpcTransport.dispatchIncomingMessage("not-valid-json", pendingRequests, log)
            KtorRpcTransport.dispatchIncomingMessage(
                """{"jsonrpc":"2.0","error":{"code":-32700,"message":"Parse error"},"id":null}""",
                pendingRequests,
                log,
            )
            KtorRpcTransport.dispatchIncomingMessage(
                """{"jsonrpc":"2.0","error":{"code":-32600,"message":"Invalid Request"}}""",
                pendingRequests,
                log,
            )
            KtorRpcTransport.dispatchIncomingMessage(
                """{"jsonrpc":"2.0","error":{"code":-32000,"message":"Server busy","data":{"queue":99}},"id":"unmatched-id"}""",
                pendingRequests,
                log,
            )
            KtorRpcTransport.dispatchIncomingMessage(
                """{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":1,"id":"unmatched-success"}""",
                pendingRequests,
                log,
            )

            assertThat(deferred1.isActive).isTrue()

            // Strict RPC response without `method` resolves pending request via stored method metadata
            KtorRpcTransport.dispatchIncomingMessage("""{"jsonrpc":"2.0","result":888888,"id":"req-ok"}""", pendingRequests, log)
            val resolved1 = deferred1.await() as MsgQueryBlockHeightResponse
            assertThat(resolved1.result.value).isEqualTo(888_888L)

            // 2. Structured object ID and numeric ID correlation in strict RPC mode
            val objectId = """{"client":"kogmios","seq":42}"""
            val deferredObj = CompletableDeferred<JsonRpcSuccessResponse>()
            pendingRequests[objectId] =
                KtorRpcTransport.PendingRequest(
                    id = objectId,
                    method = "queryLedgerState/epoch",
                    deferred = deferredObj,
                )
            KtorRpcTransport.dispatchIncomingMessage(
                """{"jsonrpc":"2.0","result":515,"id":{"client":"kogmios","seq":42}}""",
                pendingRequests,
                log,
            )
            val resolvedObj = deferredObj.await() as MsgQueryEpochResponse
            assertThat(resolvedObj.result.value).isEqualTo(515L)

            // 3. Inner payload validation failure fails ONLY the matching request while concurrent requests succeed
            val badPayloadDeferred = CompletableDeferred<JsonRpcSuccessResponse>()
            val siblingDeferred = CompletableDeferred<JsonRpcSuccessResponse>()
            pendingRequests["req-bad-payload"] =
                KtorRpcTransport.PendingRequest(
                    id = "req-bad-payload",
                    method = "queryNetwork/blockHeight",
                    deferred = badPayloadDeferred,
                )
            pendingRequests["req-sibling"] =
                KtorRpcTransport.PendingRequest(
                    id = "req-sibling",
                    method = "queryNetwork/blockHeight",
                    deferred = siblingDeferred,
                )

            KtorRpcTransport.dispatchIncomingMessage(
                """{"jsonrpc":"2.0","result":{"not":"a-number"},"id":"req-bad-payload"}""",
                pendingRequests,
                log,
            )
            val badPayloadEx =
                assertThrows<KogmiosException> {
                    badPayloadDeferred.await()
                }
            assertThat(badPayloadEx.jsonRpcErrorResponse.id).isEqualTo("req-bad-payload")
            assertThat(badPayloadEx.jsonRpcErrorResponse.error).isInstanceOf(InternalErrorFault::class.java)
            assertThat(siblingDeferred.isActive).isTrue()

            KtorRpcTransport.dispatchIncomingMessage("""{"jsonrpc":"2.0","result":42,"id":"req-sibling"}""", pendingRequests, log)
            assertThat((siblingDeferred.await() as MsgQueryBlockHeightResponse).result.value).isEqualTo(42L)

            // 4. Mismatched response method fails only the matching request
            val mismatchDeferred = CompletableDeferred<JsonRpcSuccessResponse>()
            pendingRequests["req-mismatch"] =
                KtorRpcTransport.PendingRequest(
                    id = "req-mismatch",
                    method = "queryNetwork/blockHeight",
                    deferred = mismatchDeferred,
                )
            KtorRpcTransport.dispatchIncomingMessage(
                """{"jsonrpc":"2.0","method":"queryLedgerState/epoch","result":99,"id":"req-mismatch"}""",
                pendingRequests,
                log,
            )
            val mismatchEx =
                assertThrows<KogmiosException> {
                    mismatchDeferred.await()
                }
            assertThat(mismatchEx.message).contains("Mismatched JSON-RPC response method")
        }

    @Test
    fun `WebSocket session survives null-id errors unknown faults v7 faults and strict RPC responses without method`() =
        runBlocking {
            EmbeddedWebSocketServer { ws ->
                // 1. Handle acquire (strict RPC response omitting "method") + interleave unsolicited null-ID & unknown errors
                val req1 = OgmiosJson.mapper.readTree(ws.readTextFrame())
                val id1 = req1.get("id").textValue()
                ws.sendTextFrame("""{"jsonrpc":"2.0","error":{"code":-32700,"message":"Parse error","data":"bad frame"},"id":null}""")
                ws.sendTextFrame("""{"jsonrpc":"2.0","error":{"code":9999,"message":"Future Ogmios fault","data":{"future":true}},"id":null}""")
                ws.sendTextFrame("<<<malformed non-json frame>>>")
                ws.sendTextFrame("""{"jsonrpc":"2.0","result":{"acquired":"ledgerState","point":{"slot":100,"id":"tip-100"}},"id":"$id1"}""")

                // 2. Handle evaluateTx returning Ogmios v7.0.0 fault 3161 (ExecutionBudgetOutOfBoundsFault)
                val req2 = OgmiosJson.mapper.readTree(ws.readTextFrame())
                val id2 = req2.get("id").textValue()
                ws.sendTextFrame(
                    """{"jsonrpc":"2.0","error":{"code":3161,"message":"Execution budget out of bounds","data":{"budgetUsed":{"memory":999,"cpu":8888}}},"id":"$id2"}""",
                )

                // 3. Handle submitTx returning Ogmios v7.0.0 fault 3997 (UnexpectedMempoolErrorFault)
                val req3 = OgmiosJson.mapper.readTree(ws.readTextFrame())
                val id3 = req3.get("id").textValue()
                ws.sendTextFrame(
                    """{"jsonrpc":"2.0","error":{"code":3997,"message":"Mempool rule rejected tx","data":{"error":"custom policy"}},"id":"$id3"}""",
                )

                // 4. Handle evaluateTx returning -32602 with dijkstra era deserialization error
                val req4 = OgmiosJson.mapper.readTree(ws.readTextFrame())
                val id4 = req4.get("id").textValue()
                ws.sendTextFrame(
                    """{"jsonrpc":"2.0","error":{"code":-32602,"message":"Deserialization failed","data":{"conway":"bad conway","dijkstra":"bad dijkstra"}},"id":"$id4"}""",
                )

                // 5. Handle queryBlockHeight returning generic -32602 Invalid Params (UnknownFault)
                val req5 = OgmiosJson.mapper.readTree(ws.readTextFrame())
                val id5 = req5.get("id").textValue()
                ws.sendTextFrame(
                    """{"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid params","data":"unexpected parameter"},"id":"$id5"}""",
                )

                // 6. Session is STILL alive: subsequent strict-RPC queryBlockHeight succeeds!
                val req6 = OgmiosJson.mapper.readTree(ws.readTextFrame())
                val id6 = req6.get("id").textValue()
                ws.sendTextFrame("""{"jsonrpc":"2.0","result":7777777,"id":"$id6"}""")

                // Wait until client closes
                runCatching { ws.readTextFrame() }
            }.use { server ->
                createInteractionContext(websocketHost = "127.0.0.1", websocketPort = server.port).use { context ->
                    val stateQueryClient = createStateQueryClient(context)
                    val txSubmitClient = createTxSubmitClient(context)
                    assertThat(context.connect()).isTrue()
                    assertThat(context.isConnected).isTrue()

                    val acquireResp = stateQueryClient.acquire(Origin())
                    assertThat(acquireResp.result.point).isEqualTo(PointDetail(slot = 100L, id = "tip-100"))

                    val budgetEx =
                        assertThrows<KogmiosException> {
                            txSubmitClient.evaluate("00")
                        }
                    val budgetFault = budgetEx.jsonRpcErrorResponse.error as ExecutionBudgetOutOfBoundsFault
                    assertThat(budgetFault.data.budgetUsed.memory).isEqualTo(BigInteger.valueOf(999))
                    assertThat(budgetFault.data.budgetUsed.cpu).isEqualTo(BigInteger.valueOf(8_888))

                    val mempoolEx =
                        assertThrows<KogmiosException> {
                            txSubmitClient.submit("00")
                        }
                    val mempoolFault = mempoolEx.jsonRpcErrorResponse.error as UnexpectedMempoolErrorFault
                    assertThat(mempoolFault.data.error).isEqualTo("custom policy")

                    val deserEx =
                        assertThrows<KogmiosException> {
                            txSubmitClient.evaluate("ff")
                        }
                    val deserFault = deserEx.jsonRpcErrorResponse.error as EvaluateTransactionDeserializationErrorFault
                    assertThat(deserFault.data.dijkstra).isEqualTo("bad dijkstra")

                    val invalidParamsEx =
                        assertThrows<KogmiosException> {
                            stateQueryClient.blockHeight()
                        }
                    assertThat(invalidParamsEx.jsonRpcErrorResponse.error).isInstanceOf(UnknownFault::class.java)

                    // Connection remains healthy after all error responses
                    assertThat(context.isConnected).isTrue()
                    val heightResp = stateQueryClient.blockHeight()
                    assertThat(heightResp.result.value).isEqualTo(7_777_777L)

                    context.shutdown()
                    assertThat(context.isConnected).isFalse()
                }
            }
        }

    @Test
    fun `fatal WebSocket disconnect resets isConnected and fails pending callers via shutdownExceptionally`() =
        runBlocking {
            EmbeddedWebSocketServer { ws ->
                // Read incoming request and immediately drop the TCP connection without replying
                ws.readTextFrame()
                ws.closeAbruptly()
            }.use { server ->
                createInteractionContext(websocketHost = "127.0.0.1", websocketPort = server.port).use { context ->
                    val client = createStateQueryClient(context)
                    assertThat(context.connect()).isTrue()
                    assertThat(context.isConnected).isTrue()

                    val inFlight =
                        async {
                            // Use a long timeout to prove unexpected disconnect wakes the caller immediately instead of timing out
                            client.blockHeight(timeoutMs = 30_000L)
                        }

                    val thrown =
                        withTimeout(5_000L) {
                            runCatching { inFlight.await() }.exceptionOrNull()
                        }
                    assertThat(thrown).isNotNull()
                    assertThat(thrown).isInstanceOf(IOException::class.java)

                    // Poll briefly if needed for connection loop teardown
                    repeat(20) {
                        if (!context.isConnected) return@repeat
                        delay(25)
                    }
                    assertThat(context.isConnected).isFalse()

                    // Subsequent requests fail fast with the latched disconnect exception rather than hanging or silently reconnecting
                    assertThrows<IOException> {
                        client.blockHeight(timeoutMs = 1_000L)
                    }
                }
            }
        }

    /**
     * Minimal RFC 6455 WebSocket server over java.net.ServerSocket for deterministic local transport tests.
     */
    private class EmbeddedWebSocketServer(
        private val handler: (WebSocketConnection) -> Unit,
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0)
        private val sockets = CopyOnWriteArrayList<Socket>()
        val port: Int = serverSocket.localPort

        private val acceptThread =
            thread(isDaemon = true, name = "embedded-ws-accept") {
                runCatching {
                    val socket = serverSocket.accept()
                    sockets.add(socket)
                    val conn = WebSocketConnection(socket)
                    conn.performServerHandshake()
                    handler(conn)
                }
            }

        override fun close() {
            runCatching { serverSocket.close() }
            sockets.forEach { runCatching { it.close() } }
            acceptThread.join(1_000)
        }
    }

    private class WebSocketConnection(
        private val socket: Socket,
    ) {
        private val input: InputStream = BufferedInputStream(socket.getInputStream())
        private val output: OutputStream = BufferedOutputStream(socket.getOutputStream())

        fun performServerHandshake() {
            val headers = mutableMapOf<String, String>()
            val requestLine = readAsciiLine()
            check(requestLine.startsWith("GET ")) { "Unexpected HTTP request line: $requestLine" }
            while (true) {
                val line = readAsciiLine()
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }
            val key = headers["sec-websocket-key"] ?: error("Missing Sec-WebSocket-Key")
            val accept =
                Base64.getEncoder().encodeToString(
                    MessageDigest
                        .getInstance("SHA-1")
                        .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(StandardCharsets.US_ASCII)),
                )
            val response =
                "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n"
            output.write(response.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
        }

        fun readTextFrame(): String {
            while (true) {
                val b0 = readByte()
                val b1 = readByte()
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var length = (b1 and 0x7F).toLong()
                if (length == 126L) {
                    length = ((readByte().toLong() shl 8) or readByte().toLong())
                } else if (length == 127L) {
                    length = 0L
                    repeat(8) {
                        length = (length shl 8) or readByte().toLong()
                    }
                }
                val mask =
                    if (masked) {
                        ByteArray(4) { readByte().toByte() }
                    } else {
                        null
                    }
                val payload = ByteArray(length.toInt())
                var offset = 0
                while (offset < payload.size) {
                    val read = input.read(payload, offset, payload.size - offset)
                    if (read < 0) throw EOFException("Unexpected EOF in WebSocket frame")
                    offset += read
                }
                if (mask != null) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                    }
                }
                when (opcode) {
                    0x1 -> {
                        return String(payload, StandardCharsets.UTF_8)
                    }

                    0x8 -> {
                        sendFrame(0x8, ByteArray(0))
                        throw EOFException("Client closed WebSocket")
                    }

                    0x9 -> {
                        sendFrame(0xA, payload)
                    } // reply Pong to Ping
                }
            }
        }

        @Synchronized
        fun sendTextFrame(text: String) {
            sendFrame(0x1, text.toByteArray(StandardCharsets.UTF_8))
        }

        @Synchronized
        private fun sendFrame(
            opcode: Int,
            payload: ByteArray
        ) {
            output.write(0x80 or (opcode and 0x0F))
            val len = payload.size
            when {
                len <= 125 -> {
                    output.write(len)
                }

                len <= 65_535 -> {
                    output.write(126)
                    output.write((len ushr 8) and 0xFF)
                    output.write(len and 0xFF)
                }

                else -> {
                    output.write(127)
                    val longLen = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        output.write(((longLen ushr shift) and 0xFF).toInt())
                    }
                }
            }
            output.write(payload)
            output.flush()
        }

        fun closeAbruptly() {
            socket.close()
        }

        private fun readAsciiLine(): String {
            val sb = StringBuilder()
            while (true) {
                val ch = readByte()
                if (ch == '\r'.code) {
                    val next = readByte()
                    if (next == '\n'.code) {
                        return sb.toString()
                    }
                    sb.append(ch.toChar()).append(next.toChar())
                } else {
                    sb.append(ch.toChar())
                }
            }
        }

        private fun readByte(): Int {
            val b = input.read()
            if (b < 0) throw EOFException("Unexpected EOF")
            return b
        }
    }
}
