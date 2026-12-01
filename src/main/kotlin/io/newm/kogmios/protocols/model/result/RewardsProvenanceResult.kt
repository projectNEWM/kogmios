package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonProperty
import io.newm.kogmios.protocols.model.Ada
import java.math.BigInteger
import org.apache.commons.numbers.fraction.BigFraction

data class RewardsProvenanceResult(
    @param:JsonProperty(value = "totalStake", required = true)
    @get:JsonProperty("totalStake")
    val totalStake: Ada,
    @param:JsonProperty(value = "activeStake", required = true)
    @get:JsonProperty("activeStake")
    val activeStake: Ada,
    @param:JsonProperty(value = "fees", required = true)
    @get:JsonProperty("fees")
    val fees: Ada,
    @param:JsonProperty(value = "incentives", required = true)
    @get:JsonProperty("incentives")
    val incentives: Ada,
    @param:JsonProperty(value = "treasuryTax", required = true)
    @get:JsonProperty("treasuryTax")
    val treasuryTax: Ada,
    @param:JsonProperty(value = "totalRewards", required = true)
    @get:JsonProperty("totalRewards")
    val totalRewards: Ada,
    @param:JsonProperty(value = "efficiency", required = true)
    @get:JsonProperty("efficiency")
    val efficiency: BigFraction,
    @param:JsonProperty(value = "stakePools", required = true)
    @get:JsonProperty("stakePools")
    val stakePools: Map<String, StakePoolRewardsProvenance>,
) : OgmiosResult

data class StakePoolRewardsProvenance(
    @param:JsonProperty(value = "relativeStake", required = true)
    @get:JsonProperty("relativeStake")
    val relativeStake: BigFraction,
    @param:JsonProperty(value = "blocksMade", required = true)
    @get:JsonProperty("blocksMade")
    val blocksMade: BigInteger,
    @param:JsonProperty(value = "totalRewards", required = true)
    @get:JsonProperty("totalRewards")
    val totalRewards: Ada,
    @param:JsonProperty(value = "leaderReward", required = true)
    @get:JsonProperty("leaderReward")
    val leaderReward: Ada,
    @param:JsonProperty(value = "delegators", required = true)
    @get:JsonProperty("delegators")
    val delegators: List<RewardsProvenanceDelegator>,
)

data class RewardsProvenanceDelegator(
    @param:JsonProperty(value = "from", required = true)
    @get:JsonProperty("from")
    val from: String,
    @param:JsonProperty(value = "credential", required = true)
    @get:JsonProperty("credential")
    val credential: String,
    @param:JsonProperty(value = "stake", required = true)
    @get:JsonProperty("stake")
    val stake: Ada,
)
