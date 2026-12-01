package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty

import io.newm.kogmios.protocols.model.Params

import java.util.UUID

/**
 * Message sent to query various ledger state items.
 */

data class MsgQuery(
    @param:JsonProperty(value = "method", required = true)
    @get:JsonProperty("method")
    override val method: String,
    val params: Params? = null,
    override val id: String = "$method: ${UUID.randomUUID()}",
) : JsonRpcRequest() {
    companion object {
        const val METHOD_QUERY_NETWORK_BLOCK_HEIGHT = "queryNetwork/blockHeight"
        const val METHOD_QUERY_NETWORK_GENESIS_CONFIGURATION = "queryNetwork/genesisConfiguration"
        const val METHOD_QUERY_NETWORK_START_TIME = "queryNetwork/startTime"
        const val METHOD_QUERY_NETWORK_TIP = "queryNetwork/tip"
        const val METHOD_QUERY_LEDGER_STATE_CONSTITUTION = "queryLedgerState/constitution"
        const val METHOD_QUERY_LEDGER_STATE_CONSTITUTIONAL_COMMITTEE = "queryLedgerState/constitutionalCommittee"
        const val METHOD_QUERY_LEDGER_STATE_DELEGATE_REPRESENTATIVES = "queryLedgerState/delegateRepresentatives"
        const val METHOD_QUERY_LEDGER_STATE_EPOCH = "queryLedgerState/epoch"
        const val METHOD_QUERY_LEDGER_STATE_ERA_START = "queryLedgerState/eraStart"
        const val METHOD_QUERY_LEDGER_STATE_ERA_SUMMARIES = "queryLedgerState/eraSummaries"
        const val METHOD_QUERY_LEDGER_STATE_GOVERNANCE_PROPOSALS = "queryLedgerState/governanceProposals"
        const val METHOD_QUERY_LEDGER_STATE_LIVE_STAKE_DISTRIBUTION = "queryLedgerState/liveStakeDistribution"
        const val METHOD_QUERY_LEDGER_STATE_NONCES = "queryLedgerState/nonces"
        const val METHOD_QUERY_LEDGER_STATE_OPERATIONAL_CERTIFICATES = "queryLedgerState/operationalCertificates"
        const val METHOD_QUERY_LEDGER_STATE_PROJECTED_REWARDS = "queryLedgerState/projectedRewards"
        const val METHOD_QUERY_LEDGER_STATE_PROTOCOL_PARAMETERS = "queryLedgerState/protocolParameters"
        const val METHOD_QUERY_LEDGER_STATE_REWARD_ACCOUNT_SUMMARIES = "queryLedgerState/rewardAccountSummaries"
        const val METHOD_QUERY_LEDGER_STATE_REWARDS_PROVENANCE = "queryLedgerState/rewardsProvenance"
        const val METHOD_QUERY_LEDGER_STATE_STAKE_POOLS = "queryLedgerState/stakePools"
        const val METHOD_QUERY_LEDGER_STATE_STAKE_POOLS_PERFORMANCES = "queryLedgerState/stakePoolsPerformances"
        const val METHOD_QUERY_LEDGER_STATE_TIP = "queryLedgerState/tip"
        const val METHOD_QUERY_LEDGER_STATE_TREASURY_AND_RESERVES = "queryLedgerState/treasuryAndReserves"
        const val METHOD_QUERY_LEDGER_STATE_UTXO = "queryLedgerState/utxo"
    }
}
