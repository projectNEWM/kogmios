package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.GovernanceVoter

/**
 * Some voters in the transaction are unknown.
 */
@JsonTypeName("3167")
data class UnknownVotersFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: UnknownVotersFaultData,
) : Fault

data class UnknownVotersFaultData(
    @param:JsonProperty(value = "unknownVoters", required = true)
    @get:JsonProperty("unknownVoters")
    val unknownVoters: List<GovernanceVoter>,
) : FaultData
