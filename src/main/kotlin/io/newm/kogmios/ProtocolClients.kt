package io.newm.kogmios

import io.newm.kogmios.protocols.messages.Fields
import io.newm.kogmios.protocols.messages.HasTransaction
import io.newm.kogmios.protocols.messages.MsgAcquireMempoolResponse
import io.newm.kogmios.protocols.messages.MsgAcquireResponse
import io.newm.kogmios.protocols.messages.MsgEvaluateTxResponse
import io.newm.kogmios.protocols.messages.MsgFindIntersectResponse
import io.newm.kogmios.protocols.messages.MsgHasTransaction
import io.newm.kogmios.protocols.messages.MsgHasTransactionResponse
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
import io.newm.kogmios.protocols.messages.MsgReleaseMempoolResponse
import io.newm.kogmios.protocols.messages.MsgReleaseResponse
import io.newm.kogmios.protocols.messages.MsgSizeOfMempool
import io.newm.kogmios.protocols.messages.MsgSizeOfMempoolResponse
import io.newm.kogmios.protocols.messages.MsgSubmitTxResponse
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
import io.newm.kogmios.protocols.model.result.AcquireResult
import io.newm.kogmios.protocols.model.result.HealthResult
import io.newm.kogmios.protocols.model.result.UtxoResultItem
import kotlinx.coroutines.flow.Flow

internal abstract class BaseProtocolClient(
    protected val context: InteractionContextImpl,
    private val ownsContext: Boolean,
) : Client {
    override val isConnected: Boolean
        get() = context.isConnected

    override suspend fun connect(): Boolean = context.connect()

    override fun shutdown() {
        if (ownsContext) {
            context.shutdown()
        }
    }

    override fun close() {
        shutdown()
    }
}

internal fun InteractionContext.asInternal(): InteractionContextImpl =
    this as? InteractionContextImpl
        ?: throw IllegalArgumentException(
            "Unsupported InteractionContext implementation: ${this::class.java.name}",
        )

internal class ChainSyncClientImpl(
    context: InteractionContextImpl,
    ownsContext: Boolean = false,
) : BaseProtocolClient(context, ownsContext),
    ChainSyncClient {
    override suspend fun findIntersect(
        points: List<PointDetailOrOrigin>,
        timeoutMs: Long,
    ): MsgFindIntersectResponse = context.chainSyncActor.findIntersect(points, timeoutMs)

    override suspend fun nextBlock(timeoutMs: Long): MsgNextBlockResponse = context.chainSyncActor.nextBlock(timeoutMs)

    override fun resume(
        points: List<PointDetailOrOrigin>?,
        inFlight: Int,
    ): Flow<MsgNextBlockResponse> = context.chainSyncActor.resume(points, inFlight)
}

internal class StateQueryClientImpl(
    context: InteractionContextImpl,
    ownsContext: Boolean = false,
) : BaseProtocolClient(context, ownsContext),
    StateQueryClient {
    override suspend fun acquire(
        pointOrOrigin: PointOrOrigin,
        timeoutMs: Long,
    ): MsgAcquireResponse = context.stateQueryActor.acquire(pointOrOrigin, timeoutMs)

    override suspend fun acquireTip(timeoutMs: Long): MsgAcquireResponse = context.stateQueryActor.acquireTip(timeoutMs)

    override suspend fun <T> withAcquiredLedgerState(
        pointOrOrigin: PointOrOrigin?,
        timeoutMs: Long,
        block: suspend StateQueryClient.(AcquireResult) -> T,
    ): T =
        context.stateQueryActor.withAcquiredLedgerState(pointOrOrigin, timeoutMs) { acquired ->
            this@StateQueryClientImpl.block(acquired)
        }

    override suspend fun release(timeoutMs: Long): MsgReleaseResponse = context.stateQueryActor.release(timeoutMs)

    override suspend fun chainTip(timeoutMs: Long): MsgQueryTipResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_NETWORK_TIP),
            timeoutMs = timeoutMs,
        )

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
    ): MsgQueryStakePoolsResponse =
        context.stateQueryActor.query(
            request =
                MsgQuery(
                    method = MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS,
                    params = params,
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun blockHeight(timeoutMs: Long): MsgQueryBlockHeightResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_NETWORK_BLOCK_HEIGHT),
            timeoutMs = timeoutMs,
        )

    override suspend fun protocolParameters(timeoutMs: Long): MsgQueryProtocolParametersResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_PROTOCOL_PARAMETERS),
            timeoutMs = timeoutMs,
        )

    override suspend fun epoch(timeoutMs: Long): MsgQueryEpochResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_EPOCH),
            timeoutMs = timeoutMs,
        )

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
    ): MsgQueryRewardAccountSummariesResponse =
        context.stateQueryActor.query(
            request =
                MsgQuery(
                    method = MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARD_ACCOUNT_SUMMARIES,
                    params = params,
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun eraStart(timeoutMs: Long): MsgQueryEraStartResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_ERA_START),
            timeoutMs = timeoutMs,
        )

    override suspend fun eraSummaries(timeoutMs: Long): MsgQueryEraSummariesResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_ERA_SUMMARIES),
            timeoutMs = timeoutMs,
        )

    override suspend fun genesisConfig(
        era: GenesisEra,
        timeoutMs: Long,
    ): MsgQueryGenesisConfigResponse =
        context.stateQueryActor.query(
            request =
                MsgQuery(
                    method = MsgQuery.METHOD_QUERY_NETWORK_GENESIS_CONFIGURATION,
                    params = ParamsGenesisConfig(era.wireValue),
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun projectedRewards(
        params: ParamsProjectedRewards,
        timeoutMs: Long,
    ): MsgQueryProjectedRewardsResponse =
        context.stateQueryActor.query(
            request =
                MsgQuery(
                    method = MsgQuery.METHOD_QUERY_LEDGER_STATE_PROJECTED_REWARDS,
                    params = params,
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun liveStakeDistribution(timeoutMs: Long): MsgQueryLiveStakeDistributionResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_LIVE_STAKE_DISTRIBUTION),
            timeoutMs = timeoutMs,
        )

    override suspend fun networkStartTime(timeoutMs: Long): MsgQueryNetworkStartTimeResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_NETWORK_START_TIME),
            timeoutMs = timeoutMs,
        )

    override suspend fun utxo(
        params: ParamsUtxo,
        timeoutMs: Long,
    ): MsgQueryUtxoResponse =
        context.stateQueryActor.query(
            request =
                MsgQuery(
                    method = MsgQuery.METHOD_QUERY_LEDGER_STATE_UTXO,
                    params = params,
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun constitution(timeoutMs: Long): MsgQueryConstitutionResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTION),
            timeoutMs = timeoutMs,
        )

    override suspend fun constitutionalCommittee(timeoutMs: Long): MsgQueryConstitutionalCommitteeResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTIONAL_COMMITTEE),
            timeoutMs = timeoutMs,
        )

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
    ): MsgQueryDelegateRepresentativesResponse =
        context.stateQueryActor.query(
            request =
                MsgQuery(
                    method = MsgQuery.METHOD_QUERY_LEDGER_STATE_DELEGATE_REPRESENTATIVES,
                    params = params,
                ),
            timeoutMs = timeoutMs,
        )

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
    ): MsgQueryGovernanceProposalsResponse =
        context.stateQueryActor.query(
            request =
                MsgQuery(
                    method = MsgQuery.METHOD_QUERY_LEDGER_STATE_GOVERNANCE_PROPOSALS,
                    params = params,
                ),
            timeoutMs = timeoutMs,
        )

    override suspend fun nonces(timeoutMs: Long): MsgQueryNoncesResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_NONCES),
            timeoutMs = timeoutMs,
        )

    override suspend fun operationalCertificates(timeoutMs: Long): MsgQueryOperationalCertificatesResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_OPERATIONAL_CERTIFICATES),
            timeoutMs = timeoutMs,
        )

    override suspend fun rewardsProvenance(timeoutMs: Long): MsgQueryRewardsProvenanceResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARDS_PROVENANCE),
            timeoutMs = timeoutMs,
        )

    override suspend fun stakePoolsPerformances(timeoutMs: Long): MsgQueryStakePoolsPerformancesResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS_PERFORMANCES),
            timeoutMs = timeoutMs,
        )

    override suspend fun ledgerTip(timeoutMs: Long): MsgQueryLedgerTipResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_TIP),
            timeoutMs = timeoutMs,
        )

    override suspend fun treasuryAndReserves(timeoutMs: Long): MsgQueryTreasuryAndReservesResponse =
        context.stateQueryActor.query(
            request = MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_TREASURY_AND_RESERVES),
            timeoutMs = timeoutMs,
        )

    override suspend fun health(): HealthResult = context.health()
}

internal class TxMonitorClientImpl(
    context: InteractionContextImpl,
    ownsContext: Boolean = false,
) : BaseProtocolClient(context, ownsContext),
    TxMonitorClient {
    override suspend fun acquireMempool(timeoutMs: Long): MsgAcquireMempoolResponse = context.txMonitorActor.acquireMempool(timeoutMs)

    override suspend fun releaseMempool(timeoutMs: Long): MsgReleaseMempoolResponse = context.txMonitorActor.releaseMempool(timeoutMs)

    override suspend fun hasTransaction(
        txId: String,
        timeoutMs: Long,
    ): MsgHasTransactionResponse =
        context.txMonitorActor.queryMempool(
            request = MsgHasTransaction(params = HasTransaction(id = txId)),
            timeoutMs = timeoutMs,
        )

    override suspend fun sizeOfMempool(timeoutMs: Long): MsgSizeOfMempoolResponse =
        context.txMonitorActor.queryMempool(
            request = MsgSizeOfMempool(),
            timeoutMs = timeoutMs,
        )

    override suspend fun nextTransaction(timeoutMs: Long): MsgNextTransactionResponse =
        nextTransaction(
            includeAllFields = true,
            timeoutMs = timeoutMs,
        )

    override suspend fun nextTransaction(
        includeAllFields: Boolean,
        timeoutMs: Long,
    ): MsgNextTransactionResponse =
        context.txMonitorActor.queryMempool(
            request =
                MsgNextTransaction(
                    params = if (includeAllFields) Fields("all") else Fields(fields = null),
                ),
            timeoutMs = timeoutMs,
        )
}

internal class TxSubmitClientImpl(
    context: InteractionContextImpl,
    ownsContext: Boolean = false,
) : BaseProtocolClient(context, ownsContext),
    TxSubmitClient {
    override suspend fun submit(
        tx: String,
        timeoutMs: Long,
    ): MsgSubmitTxResponse = context.txSubmitActor.submit(tx, timeoutMs)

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
    ): MsgEvaluateTxResponse = context.txSubmitActor.evaluate(tx = tx, additionalUtxo = additionalUtxo, timeoutMs = timeoutMs)
}
