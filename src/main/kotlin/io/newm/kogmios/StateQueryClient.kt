package io.newm.kogmios

import io.newm.kogmios.Client.Companion.DEFAULT_REQUEST_TIMEOUT_MS
import io.newm.kogmios.Client.Companion.INSANE_REQUEST_TIMEOUT_MS
import io.newm.kogmios.Client.Companion.LONG_REQUEST_TIMEOUT_MS
import io.newm.kogmios.Client.Companion.MEDIUM_REQUEST_TIMEOUT_MS
import io.newm.kogmios.protocols.messages.MsgAcquireResponse
import io.newm.kogmios.protocols.messages.MsgQueryBlockHeightResponse
import io.newm.kogmios.protocols.messages.MsgQueryEpochResponse
import io.newm.kogmios.protocols.messages.MsgQueryEraStartResponse
import io.newm.kogmios.protocols.messages.MsgQueryEraSummariesResponse
import io.newm.kogmios.protocols.messages.MsgQueryGenesisConfigResponse
import io.newm.kogmios.protocols.messages.MsgQueryLiveStakeDistributionResponse
import io.newm.kogmios.protocols.messages.MsgQueryNetworkStartTimeResponse
import io.newm.kogmios.protocols.messages.MsgQueryProjectedRewardsResponse
import io.newm.kogmios.protocols.messages.MsgQueryProtocolParametersResponse
import io.newm.kogmios.protocols.messages.MsgQueryRewardAccountSummariesResponse
import io.newm.kogmios.protocols.messages.MsgQueryStakePoolsResponse
import io.newm.kogmios.protocols.messages.MsgQueryTipResponse
import io.newm.kogmios.protocols.messages.MsgQueryUtxoResponse
import io.newm.kogmios.protocols.messages.MsgReleaseResponse
import io.newm.kogmios.protocols.model.GenesisEra
import io.newm.kogmios.protocols.model.ParamsProjectedRewards
import io.newm.kogmios.protocols.model.ParamsUtxo
import io.newm.kogmios.protocols.model.PointOrOrigin
import io.newm.kogmios.protocols.model.result.AcquireResult
import io.newm.kogmios.protocols.model.result.HealthResult

/**
 * Client interface for querying the state of the node and ledger.
 */
interface StateQueryClient : Client {
    /**
     * Acquire an explicit point (or [io.newm.kogmios.protocols.model.Origin]) on the chain to query.
     * If no point is acquired, individual queries automatically use the current ledger tip.
     * To acquire a consistent snapshot at the current tip, use [acquireTip] or [withAcquiredLedgerState].
     */
    suspend fun acquire(
        pointOrOrigin: PointOrOrigin,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    ): MsgAcquireResponse

    /**
     * Query the current network tip and acquire a ledger state snapshot at that tip point.
     */
    suspend fun acquireTip(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgAcquireResponse

    /**
     * Acquire a ledger state snapshot at [pointOrOrigin] (or the current network tip when `null`),
     * run [block] against that snapshot, and automatically release the snapshot on completion.
     */
    suspend fun <T> withAcquiredLedgerState(
        pointOrOrigin: PointOrOrigin? = null,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
        block: suspend StateQueryClient.(AcquireResult) -> T,
    ): T

    /**
     * Release the previously acquired point on the chain.
     */
    suspend fun release(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgReleaseResponse

    /**
     * Get the most recent information about the chain's tip.
     */
    suspend fun chainTip(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryTipResponse

    /**
     * Get the information for a given pool(s)
     */
    suspend fun stakePools(
        pools: List<String>,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS
    ): MsgQueryStakePoolsResponse

    /**
     * Get the current block number of the network
     */
    suspend fun blockHeight(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryBlockHeightResponse

    /**
     * Get the current network protocol parameters
     */
    suspend fun protocolParameters(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryProtocolParametersResponse

    /**
     * Get the current network epoch
     */
    suspend fun epoch(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryEpochResponse

    /**
     * Get the rewards and delegation information for the given stake addresses.
     */
    suspend fun rewardAccountSummaries(
        stakeAddresses: List<String>,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS
    ): MsgQueryRewardAccountSummariesResponse

    /**
     * Get the beginning of this era.
     */
    suspend fun eraStart(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryEraStartResponse

    /**
     * Get summaries of all Cardano eras, necessary to do proper slotting arithmetic.
     */
    suspend fun eraSummaries(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryEraSummariesResponse

    /**
     * Get the genesis configuration for any era with genesis (e.g. "byron", "shelley", "alonzo", "conway", "dijkstra").
     */
    suspend fun genesisConfig(
        era: GenesisEra,
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS
    ): MsgQueryGenesisConfigResponse

    /**
     * Query the projected rewards of an account in a context where the top stake pools are fully saturated.
     * This projection gives, in principle, a ranking of stake pools that maximizes delegator rewards.
     */
    suspend fun projectedRewards(
        params: ParamsProjectedRewards,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS
    ): MsgQueryProjectedRewardsResponse

    /**
     * Get the current stake pool distribution. This request may be quite long, use with care.
     */
    suspend fun liveStakeDistribution(timeoutMs: Long = INSANE_REQUEST_TIMEOUT_MS): MsgQueryLiveStakeDistributionResponse

    /**
     * Get the start date of the network.
     */
    suspend fun networkStartTime(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryNetworkStartTimeResponse

    /**
     * Queries the Utxo details associated with some TxIn value(s)
     */
    suspend fun utxo(
        params: ParamsUtxo,
        timeoutMs: Long = MEDIUM_REQUEST_TIMEOUT_MS
    ): MsgQueryUtxoResponse

    /**
     * Get the health of the node.
     */
    suspend fun health(): HealthResult
}

fun createStateQueryClient(context: InteractionContext): StateQueryClient = StateQueryClientImpl(context.asInternal())

@Deprecated(
    message = "Create a shared InteractionContext via createInteractionContext(...) and pass it to createStateQueryClient(context).",
    replaceWith =
        ReplaceWith(
            "createStateQueryClient(createInteractionContext(websocketHost, websocketPort, secure, ogmiosCompact, loggerName = loggerName))",
        ),
)
fun createStateQueryClient(
    websocketHost: String,
    websocketPort: Int,
    secure: Boolean = false,
    ogmiosCompact: Boolean = false,
    loggerName: String? = null,
): StateQueryClient =
    StateQueryClientImpl(
        context =
            InteractionContextImpl(
                websocketHost = websocketHost,
                websocketPort = websocketPort,
                secure = secure,
                ogmiosCompact = ogmiosCompact,
                loggerName = loggerName,
            ),
        ownsContext = true,
    )
