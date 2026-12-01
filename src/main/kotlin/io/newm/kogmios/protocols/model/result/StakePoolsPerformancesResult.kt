package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonProperty
import io.newm.kogmios.protocols.model.Ada
import java.math.BigDecimal
import java.math.BigInteger
import org.apache.commons.numbers.fraction.BigFraction

data class StakePoolsPerformancesResult(
    @param:JsonProperty(value = "desiredNumberOfStakePools", required = true)
    @get:JsonProperty("desiredNumberOfStakePools")
    val desiredNumberOfStakePools: BigInteger,
    @param:JsonProperty(value = "stakePoolPledgeInfluence", required = true)
    @get:JsonProperty("stakePoolPledgeInfluence")
    val stakePoolPledgeInfluence: BigFraction,
    @param:JsonProperty(value = "totalRewardsInEpoch", required = true)
    @get:JsonProperty("totalRewardsInEpoch")
    val totalRewardsInEpoch: Ada,
    @param:JsonProperty(value = "activeStakeInEpoch", required = true)
    @get:JsonProperty("activeStakeInEpoch")
    val activeStakeInEpoch: Ada,
    @param:JsonProperty(value = "totalStakeInEpoch", required = true)
    @get:JsonProperty("totalStakeInEpoch")
    val totalStakeInEpoch: Ada,
    @param:JsonProperty(value = "stakePools", required = true)
    @get:JsonProperty("stakePools")
    val stakePools: Map<String, StakePoolPerformanceSummary>,
) : OgmiosResult

data class StakePoolPerformanceSummary(
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    val id: String,
    @param:JsonProperty(value = "stake", required = true)
    @get:JsonProperty("stake")
    val stake: Ada,
    @param:JsonProperty(value = "ownerStake", required = true)
    @get:JsonProperty("ownerStake")
    val ownerStake: Ada,
    @param:JsonProperty(value = "approximatePerformance", required = true)
    @get:JsonProperty("approximatePerformance")
    val approximatePerformance: BigDecimal,
    @param:JsonProperty(value = "parameters", required = true)
    @get:JsonProperty("parameters")
    val parameters: StakePoolPerformanceParameters,
)

data class StakePoolPerformanceParameters(
    @param:JsonProperty(value = "cost", required = true)
    @get:JsonProperty("cost")
    val cost: Ada,
    @param:JsonProperty(value = "margin", required = true)
    @get:JsonProperty("margin")
    val margin: BigFraction,
    @param:JsonProperty(value = "pledge", required = true)
    @get:JsonProperty("pledge")
    val pledge: Ada,
)
