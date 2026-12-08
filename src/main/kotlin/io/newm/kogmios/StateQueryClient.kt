package io.newm.kogmios

import io.newm.kogmios.Client.Companion.DEFAULT_REQUEST_TIMEOUT_MS
import io.newm.kogmios.Client.Companion.INSANE_REQUEST_TIMEOUT_MS
import io.newm.kogmios.Client.Companion.LONG_REQUEST_TIMEOUT_MS
import io.newm.kogmios.Client.Companion.MEDIUM_REQUEST_TIMEOUT_MS
import io.newm.kogmios.protocols.messages.MsgAcquireResponse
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
import io.newm.kogmios.protocols.messages.MsgReleaseResponse
import io.newm.kogmios.protocols.model.GenesisEra
import io.newm.kogmios.protocols.model.GovernanceProposalReference
import io.newm.kogmios.protocols.model.ParamsDelegateRepresentatives
import io.newm.kogmios.protocols.model.ParamsGovernanceProposals
import io.newm.kogmios.protocols.model.ParamsPoolParameters
import io.newm.kogmios.protocols.model.ParamsProjectedRewards
import io.newm.kogmios.protocols.model.ParamsRewardAccountSummaries
import io.newm.kogmios.protocols.model.ParamsUtxo
import io.newm.kogmios.protocols.model.ParamsWholeUtxo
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
        timeoutMs: Long,
    ): MsgQueryStakePoolsResponse

    /**
     * Get the information for all registered stake pools or a filtered list, optionally including voting stake totals.
     */
    suspend fun stakePools(
        pools: List<String>? = null,
        includeStake: Boolean? = null,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
    ): MsgQueryStakePoolsResponse

    /**
     * Get the information for stake pools using explicit filter parameters.
     */
    suspend fun stakePools(
        params: ParamsPoolParameters,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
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
        timeoutMs: Long,
    ): MsgQueryRewardAccountSummariesResponse

    /**
     * Get the rewards and delegation information filtered by verification-key and/or script stake credentials.
     */
    suspend fun rewardAccountSummaries(
        stakeAddresses: List<String>? = null,
        scripts: List<String>? = null,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
    ): MsgQueryRewardAccountSummariesResponse

    /**
     * Get the rewards and delegation information using explicit credential filter parameters.
     */
    suspend fun rewardAccountSummaries(
        params: ParamsRewardAccountSummaries,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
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
        timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    ): MsgQueryGenesisConfigResponse

    /**
     * Query the projected rewards of an account in a context where the top stake pools are fully saturated.
     * This projection gives, in principle, a ranking of stake pools that maximizes delegator rewards.
     */
    suspend fun projectedRewards(
        params: ParamsProjectedRewards,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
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
     * Queries the Utxo details associated with some TxIn value(s), address(es), or the whole ledger UTxO set.
     */
    suspend fun utxo(
        params: ParamsUtxo = ParamsWholeUtxo,
        timeoutMs: Long = MEDIUM_REQUEST_TIMEOUT_MS,
    ): MsgQueryUtxoResponse

    /**
     * Query the active on-chain constitution.
     */
    suspend fun constitution(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryConstitutionResponse

    /**
     * Query the current constitutional committee state (or null when in a state of no-confidence).
     */
    suspend fun constitutionalCommittee(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryConstitutionalCommitteeResponse

    /**
     * Query registered and predefined delegate representatives, optionally filtered by verification-key or script credentials.
     */
    suspend fun delegateRepresentatives(
        keys: List<String>? = null,
        scripts: List<String>? = null,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
    ): MsgQueryDelegateRepresentativesResponse

    /**
     * Query delegate representatives using explicit credential filter parameters.
     */
    suspend fun delegateRepresentatives(
        params: ParamsDelegateRepresentatives,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
    ): MsgQueryDelegateRepresentativesResponse

    /**
     * Query active governance proposals, optionally filtered by proposal references.
     */
    suspend fun governanceProposals(
        proposals: List<GovernanceProposalReference>? = null,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
    ): MsgQueryGovernanceProposalsResponse

    /**
     * Query active governance proposals using explicit filter parameters.
     */
    suspend fun governanceProposals(
        params: ParamsGovernanceProposals,
        timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS,
    ): MsgQueryGovernanceProposalsResponse

    /**
     * Query Praos consensus nonces for the ongoing epoch.
     */
    suspend fun nonces(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryNoncesResponse

    /**
     * Query operational certificate counters for operating stake pools.
     */
    suspend fun operationalCertificates(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryOperationalCertificatesResponse

    /**
     * Query provenance details for rewards computation.
     */
    suspend fun rewardsProvenance(timeoutMs: Long = INSANE_REQUEST_TIMEOUT_MS): MsgQueryRewardsProvenanceResponse

    /**
     * Query stake pools performance indicators for the ongoing epoch.
     */
    suspend fun stakePoolsPerformances(timeoutMs: Long = LONG_REQUEST_TIMEOUT_MS): MsgQueryStakePoolsPerformancesResponse

    /**
     * Query the current tip of the ledger state.
     */
    suspend fun ledgerTip(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryLedgerTipResponse

    /**
     * Query the Ada balances of the treasury and reserves accounts.
     */
    suspend fun treasuryAndReserves(timeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS): MsgQueryTreasuryAndReservesResponse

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
                requireExplicitConnect = true,
            ),
        ownsContext = true,
    )
