package io.newm.kogmios

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.receiveDeserialized
import io.ktor.client.plugins.websocket.sendSerialized
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.serialization.WebsocketContentConverter
import io.ktor.util.reflect.TypeInfo
import io.ktor.utils.io.charsets.Charset
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.FrameType
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.newm.kogmios.exception.KogmiosException
import io.newm.kogmios.protocols.messages.Cbor
import io.newm.kogmios.protocols.messages.EvaluateTxParams
import io.newm.kogmios.protocols.messages.Fields
import io.newm.kogmios.protocols.messages.HasTransaction
import io.newm.kogmios.protocols.messages.JsonRpcEnvelope
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.JsonRpcRequest
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgAcquire
import io.newm.kogmios.protocols.messages.MsgAcquireMempool
import io.newm.kogmios.protocols.messages.MsgAcquireMempoolResponse
import io.newm.kogmios.protocols.messages.MsgAcquireResponse
import io.newm.kogmios.protocols.messages.MsgEvaluateTx
import io.newm.kogmios.protocols.messages.MsgEvaluateTxResponse
import io.newm.kogmios.protocols.messages.MsgFindIntersect
import io.newm.kogmios.protocols.messages.MsgFindIntersectResponse
import io.newm.kogmios.protocols.messages.MsgHasTransaction
import io.newm.kogmios.protocols.messages.MsgHasTransactionResponse
import io.newm.kogmios.protocols.messages.MsgNextBlock
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.messages.MsgNextTransaction
import io.newm.kogmios.protocols.messages.MsgNextTransactionResponse
import io.newm.kogmios.protocols.messages.MsgQuery
import io.newm.kogmios.protocols.messages.MsgQueryBlockHeightResponse
import io.newm.kogmios.protocols.messages.MsgQueryConstitutionResponse
import io.newm.kogmios.protocols.messages.MsgQueryConstitutionalCommitteeResponse
import io.newm.kogmios.protocols.messages.MsgQueryDelegateRepresentativesResponse
import io.newm.kogmios.protocols.messages.MsgQueryEpochResponse
import io.newm.kogmios.protocols.messages.MsgQueryEraStartResponse
import io.newm.kogmios.protocols.messages.MsgQueryEraSummariesResponse
import io.newm.kogmios.protocols.messages.MsgQueryGenesisConfigResponse
import io.newm.kogmios.protocols.messages.MsgQueryGovernanceProposalsResponse
import io.newm.kogmios.protocols.messages.MsgQueryLedgerTipResponse
import io.newm.kogmios.protocols.messages.MsgQueryLiveStakeDistributionResponse
import io.newm.kogmios.protocols.messages.MsgQueryNetworkStartTimeResponse
import io.newm.kogmios.protocols.messages.MsgQueryNoncesResponse
import io.newm.kogmios.protocols.messages.MsgQueryOperationalCertificatesResponse
import io.newm.kogmios.protocols.messages.MsgQueryProjectedRewardsResponse
import io.newm.kogmios.protocols.messages.MsgQueryProtocolParametersResponse
import io.newm.kogmios.protocols.messages.MsgQueryRewardAccountSummariesResponse
import io.newm.kogmios.protocols.messages.MsgQueryRewardsProvenanceResponse
import io.newm.kogmios.protocols.messages.MsgQueryStakePoolsPerformancesResponse
import io.newm.kogmios.protocols.messages.MsgQueryStakePoolsResponse
import io.newm.kogmios.protocols.messages.MsgQueryTipResponse
import io.newm.kogmios.protocols.messages.MsgQueryTreasuryAndReservesResponse
import io.newm.kogmios.protocols.messages.MsgQueryUtxoResponse
import io.newm.kogmios.protocols.messages.MsgRelease
import io.newm.kogmios.protocols.messages.MsgReleaseMempool
import io.newm.kogmios.protocols.messages.MsgReleaseMempoolResponse
import io.newm.kogmios.protocols.messages.MsgReleaseResponse
import io.newm.kogmios.protocols.messages.MsgSizeOfMempool
import io.newm.kogmios.protocols.messages.MsgSizeOfMempoolResponse
import io.newm.kogmios.protocols.messages.MsgSubmitTx
import io.newm.kogmios.protocols.messages.MsgSubmitTxResponse
import io.newm.kogmios.protocols.messages.SubmitOrEvalTx
import io.newm.kogmios.protocols.model.FindIntersect
import io.newm.kogmios.protocols.model.GenesisEra
import io.newm.kogmios.protocols.model.GovernanceProposalReference
import io.newm.kogmios.protocols.model.ParamsDelegateRepresentatives
import io.newm.kogmios.protocols.model.ParamsGenesisConfig
import io.newm.kogmios.protocols.model.ParamsGovernanceProposals
import io.newm.kogmios.protocols.model.ParamsPoolParameters
import io.newm.kogmios.protocols.model.ParamsProjectedRewards
import io.newm.kogmios.protocols.model.ParamsRewardAccountSummaries
import io.newm.kogmios.protocols.model.ParamsUtxo
import io.newm.kogmios.protocols.model.PointDetailOrOrigin
import io.newm.kogmios.protocols.model.PointOrOrigin
import io.newm.kogmios.protocols.model.StakePool
import io.newm.kogmios.protocols.model.fault.InternalErrorFault
import io.newm.kogmios.protocols.model.fault.StringFaultData
import io.newm.kogmios.protocols.model.result.HealthResult
import io.newm.kogmios.protocols.model.result.UtxoResultItem
import io.newm.kogmios.serializers.OgmiosJson
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory

internal class ClientImpl(
    private val websocketHost: String,
    private val websocketPort: Int,
    private val secure: Boolean = false,
    private val ogmiosCompact: Boolean = false,
    loggerName: String? = null,
) : CoroutineScope,
    StateQueryClient,
    TxMonitorClient,
    ChainSyncClient,
    TxSubmitClient {
    private val log by lazy {
        if (loggerName == null) {
            LoggerFactory.getLogger(ClientImpl::class.java)
        } else {
            LoggerFactory.getLogger(loggerName)
        }
    }

    override var isConnected: Boolean = false
        private set
    private var isClosing = false
    private var fatalException: Throwable? = null
    private val sendClose = CompletableDeferred<Unit>()
    private val receiveClose = CompletableDeferred<Unit>()

    private val sendQueue = Channel<JsonRpcRequest>(Channel.BUFFERED)
    internal val pendingRequests = ConcurrentHashMap<String, PendingRequest>()

    private lateinit var session: DefaultClientWebSocketSession
    private val httpClient by lazy {
        HttpClient(CIO) {
            engine {
                // no timeout for websockets since they will stay open
                requestTimeout = 0L
            }
            install(WebSockets) {
                contentConverter =
                    object : WebsocketContentConverter {
                        override fun isApplicable(frame: Frame): Boolean = frame.frameType == FrameType.TEXT

                        override suspend fun serialize(
                            charset: Charset,
                            typeInfo: TypeInfo,
                            value: Any?
                        ): Frame {
                            log.trace("serialize() - charset: {}, typeInfo: {}, value: {}", charset, typeInfo, value)
                            return Frame.Text(
                                when (value) {
                                    is JsonRpcRequest -> {
                                        OgmiosJson.mapper.writeValueAsString(value).also {
                                            // temporary while we need to figure out how all the requests look
                                            log.debug("sending: {}", it)
                                        }
                                    }

                                    else -> {
                                        throw IllegalArgumentException("Unable to serialize ${value!!::class.java.canonicalName}")
                                    }
                                },
                            )
                        }

                        override suspend fun deserialize(
                            charset: Charset,
                            typeInfo: TypeInfo,
                            content: Frame
                        ): Any {
                            log.trace(
                                "deserialize() - charset: {}, typeInfo: {}, content: {}",
                                charset,
                                typeInfo,
                                content
                            )
                            val jsonString = (content as Frame.Text).readText()
                            log.debug("received: {}", jsonString)
                            return parseEnvelopeResult(jsonString)
                        }
                    }
            }
        }
    }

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

    internal fun dispatchIncomingMessage(jsonString: String) {
        dispatchEnvelope(parseEnvelopeResult(jsonString))
    }

    internal fun dispatchEnvelope(parseResult: EnvelopeParseResult) {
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
                                        message = "Mismatched JSON-RPC response method '${envelope.method}' for pending '${pendingRequest.method}'",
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

    override suspend fun connect(): Boolean = connectInternal().await()

    @OptIn(DelicateCoroutinesApi::class)
    private fun connectInternal(): CompletableDeferred<Boolean> {
        val result = CompletableDeferred<Boolean>()

        launch {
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
                    delay(1000) // wait a bit in case server disconnects us immediately.
                    if (!coroutineContext.job.isActive) {
                        result.complete(false)
                    } else {
                        session = this
                        isConnected = true
                        val startupMutex = Mutex()
                        var receivingReady = false
                        var sendingReady = false
                        awaitAll(
                            // Receive Loop
                            async {
                                while (!session.incoming.isClosedForReceive) {
                                    try {
                                        startupMutex.withLock {
                                            if (!receivingReady) {
                                                receivingReady = true
                                                if (sendingReady) {
                                                    result.complete(true)
                                                }
                                            }
                                        }
                                        val parseResult = session.receiveDeserialized<EnvelopeParseResult>()
                                        dispatchEnvelope(parseResult)
                                    } catch (e: ClosedReceiveChannelException) {
                                        if (!isClosing) {
                                            log.warn("websocketClient.incoming was closed unexpectedly.")
                                            fatalException = e
                                            isConnected = false
                                            break
                                        }
                                    }
                                }
                                if (isClosing) {
                                    log.debug("websocketClient.incoming was closed.")
                                } else if (fatalException == null) {
                                    log.warn("websocketClient.incoming was closed unexpectedly.")
                                    fatalException = ClosedReceiveChannelException("WebSocket incoming channel closed unexpectedly.")
                                    isConnected = false
                                }
                                receiveClose.complete(Unit)
                                fatalException?.let {
                                    shutdownExceptionally()
                                    throw it
                                }
                            },
                            // Send Loop
                            async {
                                while (!session.outgoing.isClosedForSend) {
                                    try {
                                        startupMutex.withLock {
                                            if (!sendingReady) {
                                                sendingReady = true
                                                if (receivingReady) {
                                                    result.complete(true)
                                                }
                                            }
                                        }
                                        sendQueue.consumeEach { request ->
                                            log.debug("request: {}", request)
                                            pendingRequests[request.id] =
                                                PendingRequest(
                                                    id = request.id,
                                                    method = request.method,
                                                    deferred = request.completableDeferred,
                                                )
                                            session.sendSerialized(request)
                                        }
                                    } catch (e: ClosedSendChannelException) {
                                        if (!isClosing) {
                                            log.warn("websocketClient.outgoing was closed unexpectedly.")
                                            fatalException = e
                                            isConnected = false
                                            break
                                        }
                                    }
                                }
                                if (isClosing) {
                                    log.debug("websocketClient.outgoing was closed.")
                                } else if (fatalException == null) {
                                    log.warn("websocketClient.outgoing was closed unexpectedly.")
                                    fatalException = ClosedSendChannelException("WebSocket outgoing channel closed unexpectedly.")
                                    isConnected = false
                                }
                                sendClose.complete(Unit)
                                fatalException?.let {
                                    shutdownExceptionally()
                                    throw it
                                }
                            },
                        )
                    }
                    isConnected = false
                    log.debug("Websocket completed normally.")
                    if (result.isActive) {
                        result.complete(false)
                    }
                }
            } catch (e: CancellationException) {
                // rethrow to continue coroutine cancellation chain
                throw e
            } catch (e: Throwable) {
                log.error("Connection Error!", e)
                e.printStackTrace()
                fatalException = fatalException ?: e
                isConnected = false
                shutdownExceptionally()
                if (result.isActive) {
                    result.complete(false)
                }
            }
        }
        return result
    }

    override suspend fun acquire(
        pointOrOrigin: PointOrOrigin,
        timeoutMs: Long
    ): MsgAcquireResponse {
        assertConnected()

        val message =
            MsgAcquire(
                params = pointOrOrigin,
            )

        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgAcquireResponse
            }
        }
    }

    override suspend fun release(timeoutMs: Long): MsgReleaseResponse {
        assertConnected()
        val message = MsgRelease()
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgReleaseResponse
            }
        }
    }

    override suspend fun chainTip(timeoutMs: Long): MsgQueryTipResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_NETWORK_TIP,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryTipResponse
            }
        }
    }

    override suspend fun stakePools(
        pools: List<String>,
        timeoutMs: Long,
    ): MsgQueryStakePoolsResponse =
        stakePools(
            params = ParamsPoolParameters(stakePools = pools.map { StakePool(it) }),
            timeoutMs = timeoutMs,
        )

    override suspend fun stakePools(
        pools: List<String>?,
        includeStake: Boolean?,
        timeoutMs: Long,
    ): MsgQueryStakePoolsResponse =
        stakePools(
            params =
                ParamsPoolParameters(
                    stakePools = pools?.map { StakePool(it) },
                    includeStake = includeStake,
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun stakePools(
        params: ParamsPoolParameters,
        timeoutMs: Long,
    ): MsgQueryStakePoolsResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS,
                params = params,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryStakePoolsResponse
            }
        }
    }

    override suspend fun blockHeight(timeoutMs: Long): MsgQueryBlockHeightResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_NETWORK_BLOCK_HEIGHT,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryBlockHeightResponse
            }
        }
    }

    override suspend fun protocolParameters(timeoutMs: Long): MsgQueryProtocolParametersResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_PROTOCOL_PARAMETERS,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryProtocolParametersResponse
            }
        }
    }

    override suspend fun epoch(timeoutMs: Long): MsgQueryEpochResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_EPOCH,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryEpochResponse
            }
        }
    }

    override suspend fun rewardAccountSummaries(
        stakeAddresses: List<String>,
        timeoutMs: Long,
    ): MsgQueryRewardAccountSummariesResponse =
        rewardAccountSummaries(
            params = ParamsRewardAccountSummaries(keys = stakeAddresses),
            timeoutMs = timeoutMs,
        )

    override suspend fun rewardAccountSummaries(
        stakeAddresses: List<String>?,
        scripts: List<String>?,
        timeoutMs: Long,
    ): MsgQueryRewardAccountSummariesResponse =
        rewardAccountSummaries(
            params =
                ParamsRewardAccountSummaries(
                    keys = stakeAddresses,
                    scripts = scripts,
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun rewardAccountSummaries(
        params: ParamsRewardAccountSummaries,
        timeoutMs: Long,
    ): MsgQueryRewardAccountSummariesResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARD_ACCOUNT_SUMMARIES,
                params = params,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryRewardAccountSummariesResponse
            }
        }
    }

    override suspend fun eraStart(timeoutMs: Long): MsgQueryEraStartResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_ERA_START,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryEraStartResponse
            }
        }
    }

    override suspend fun eraSummaries(timeoutMs: Long): MsgQueryEraSummariesResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_ERA_SUMMARIES,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryEraSummariesResponse
            }
        }
    }

    override suspend fun genesisConfig(
        era: GenesisEra,
        timeoutMs: Long
    ): MsgQueryGenesisConfigResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_NETWORK_GENESIS_CONFIGURATION,
                params = ParamsGenesisConfig(era.wireValue),
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryGenesisConfigResponse
            }
        }
    }

    override suspend fun projectedRewards(
        params: ParamsProjectedRewards,
        timeoutMs: Long
    ): MsgQueryProjectedRewardsResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_PROJECTED_REWARDS,
                params = params,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryProjectedRewardsResponse
            }
        }
    }

    override suspend fun liveStakeDistribution(timeoutMs: Long): MsgQueryLiveStakeDistributionResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_LIVE_STAKE_DISTRIBUTION,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryLiveStakeDistributionResponse
            }
        }
    }

    override suspend fun networkStartTime(timeoutMs: Long): MsgQueryNetworkStartTimeResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_NETWORK_START_TIME,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryNetworkStartTimeResponse
            }
        }
    }

    override suspend fun utxo(
        params: ParamsUtxo,
        timeoutMs: Long,
    ): MsgQueryUtxoResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_UTXO,
                params = params,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryUtxoResponse
            }
        }
    }

    override suspend fun constitution(timeoutMs: Long): MsgQueryConstitutionResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTION,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryConstitutionResponse
            }
        }
    }

    override suspend fun constitutionalCommittee(timeoutMs: Long): MsgQueryConstitutionalCommitteeResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTIONAL_COMMITTEE,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryConstitutionalCommitteeResponse
            }
        }
    }

    override suspend fun delegateRepresentatives(
        keys: List<String>?,
        scripts: List<String>?,
        timeoutMs: Long,
    ): MsgQueryDelegateRepresentativesResponse =
        delegateRepresentatives(
            params = ParamsDelegateRepresentatives(keys = keys, scripts = scripts),
            timeoutMs = timeoutMs,
        )

    override suspend fun delegateRepresentatives(
        params: ParamsDelegateRepresentatives,
        timeoutMs: Long,
    ): MsgQueryDelegateRepresentativesResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_DELEGATE_REPRESENTATIVES,
                params = params,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryDelegateRepresentativesResponse
            }
        }
    }

    override suspend fun governanceProposals(
        proposals: List<GovernanceProposalReference>?,
        timeoutMs: Long,
    ): MsgQueryGovernanceProposalsResponse =
        governanceProposals(
            params = ParamsGovernanceProposals(proposals = proposals),
            timeoutMs = timeoutMs,
        )

    override suspend fun governanceProposals(
        params: ParamsGovernanceProposals,
        timeoutMs: Long,
    ): MsgQueryGovernanceProposalsResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_GOVERNANCE_PROPOSALS,
                params = params,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryGovernanceProposalsResponse
            }
        }
    }

    override suspend fun nonces(timeoutMs: Long): MsgQueryNoncesResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_NONCES,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryNoncesResponse
            }
        }
    }

    override suspend fun operationalCertificates(timeoutMs: Long): MsgQueryOperationalCertificatesResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_OPERATIONAL_CERTIFICATES,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryOperationalCertificatesResponse
            }
        }
    }

    override suspend fun rewardsProvenance(timeoutMs: Long): MsgQueryRewardsProvenanceResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARDS_PROVENANCE,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryRewardsProvenanceResponse
            }
        }
    }

    override suspend fun stakePoolsPerformances(timeoutMs: Long): MsgQueryStakePoolsPerformancesResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS_PERFORMANCES,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryStakePoolsPerformancesResponse
            }
        }
    }

    override suspend fun ledgerTip(timeoutMs: Long): MsgQueryLedgerTipResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_TIP,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryLedgerTipResponse
            }
        }
    }

    override suspend fun treasuryAndReserves(timeoutMs: Long): MsgQueryTreasuryAndReservesResponse {
        assertConnected()
        val message =
            MsgQuery(
                method = MsgQuery.METHOD_QUERY_LEDGER_STATE_TREASURY_AND_RESERVES,
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgQueryTreasuryAndReservesResponse
            }
        }
    }

    override suspend fun health(): HealthResult {
        val response = httpClient.get("http://$websocketHost:$websocketPort/health")
        val jsonBody = response.bodyAsText()
        return OgmiosJson.mapper.readValue(jsonBody, HealthResult::class.java)
    }

    override suspend fun acquireMempool(timeoutMs: Long): MsgAcquireMempoolResponse {
        assertConnected()
        val message = MsgAcquireMempool()
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgAcquireMempoolResponse
            }
        }
    }

    override suspend fun releaseMempool(timeoutMs: Long): MsgReleaseMempoolResponse {
        assertConnected()
        val message = MsgReleaseMempool()
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgReleaseMempoolResponse
            }
        }
    }

    override suspend fun hasTransaction(
        txId: String,
        timeoutMs: Long
    ): MsgHasTransactionResponse {
        assertConnected()
        val message = MsgHasTransaction(params = HasTransaction(id = txId))
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgHasTransactionResponse
            }
        }
    }

    override suspend fun sizeOfMempool(timeoutMs: Long): MsgSizeOfMempoolResponse {
        assertConnected()
        val message = MsgSizeOfMempool()
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgSizeOfMempoolResponse
            }
        }
    }

    override suspend fun nextTransaction(timeoutMs: Long): MsgNextTransactionResponse =
        nextTransaction(
            includeAllFields = true,
            timeoutMs = timeoutMs,
        )

    override suspend fun nextTransaction(
        includeAllFields: Boolean,
        timeoutMs: Long,
    ): MsgNextTransactionResponse {
        assertConnected()
        val message =
            MsgNextTransaction(
                params = if (includeAllFields) Fields("all") else Fields(fields = null),
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgNextTransactionResponse
            }
        }
    }

    override suspend fun findIntersect(
        points: List<PointDetailOrOrigin>,
        timeoutMs: Long
    ): MsgFindIntersectResponse {
        assertConnected()
        val message = MsgFindIntersect(params = FindIntersect(points))
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgFindIntersectResponse
            }
        }
    }

    override suspend fun nextBlock(timeoutMs: Long): MsgNextBlockResponse {
        assertConnected()
        val message = MsgNextBlock()
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgNextBlockResponse
            }
        }
    }

    override suspend fun submit(
        tx: String,
        timeoutMs: Long
    ): MsgSubmitTxResponse {
        assertConnected()
        val message =
            MsgSubmitTx(
                params = SubmitOrEvalTx(Cbor(tx)),
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgSubmitTxResponse
            }
        }
    }

    override suspend fun evaluate(
        tx: String,
        timeoutMs: Long,
    ): MsgEvaluateTxResponse =
        evaluate(
            tx = tx,
            additionalUtxo = null,
            timeoutMs = timeoutMs,
        )

    override suspend fun evaluate(
        tx: String,
        additionalUtxo: List<UtxoResultItem>?,
        timeoutMs: Long,
    ): MsgEvaluateTxResponse {
        assertConnected()
        val message =
            MsgEvaluateTx(
                params =
                    EvaluateTxParams(
                        transaction = Cbor(tx),
                        additionalUtxo = additionalUtxo,
                    ),
            )
        sendQueue.send(message)
        return coroutineScope {
            withTimeout(timeoutMs) {
                message.completableDeferred.await() as MsgEvaluateTxResponse
            }
        }
    }

    override fun close() {
        shutdown()
    }

    /**
     * Disconnect from the Ogmios server
     */
    override fun shutdown() {
        if (isConnected) {
            runBlocking {
                isClosing = true
                log.debug("Closing WebSocket...")
                session.close(CloseReason(CloseReason.Codes.NORMAL, "Ok"))
                sendQueue.close()
                httpClient.close()
            }
            isConnected = false
        }
    }

    private fun shutdownExceptionally() {
        isConnected = false
        fatalException?.let { cause ->
            while (true) {
                val queuedRequest = sendQueue.tryReceive().getOrNull() ?: break
                queuedRequest.completableDeferred.completeExceptionally(cause)
            }
            // blow up any pending requests to us
            pendingRequests.keys.forEach { key ->
                pendingRequests.remove(key)?.deferred?.completeExceptionally(cause)
            }
        }
    }

    @Throws(IllegalStateException::class)
    private fun assertConnected() {
        if (!isConnected) {
            fatalException?.let {
                throw it
            } ?: throw IllegalStateException("Kogmios client must be connected! Did you forget to call connect()?")
        }
    }

    private val job by lazy { SupervisorJob() }
    override val coroutineContext: CoroutineContext by lazy {
        job + Dispatchers.IO + DefaultCoroutineExceptionHandler(log)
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
}
