package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.GovernanceVoter
import io.newm.kogmios.protocols.model.UtxoOutputReference

/**
 * The transaction contains votes for an expired proposal. The field 'data.invalidVotes' indicates the faulty voters and the proposal they attempted to vote for.
 */

@JsonTypeName("3160")
data class VotingOnExpiredActionsFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: VotingOnExpiredActionsFaultData,
) : Fault

data class VotingOnExpiredActionsFaultData(
    @param:JsonProperty(value = "invalidVotes", required = true)
    @get:JsonProperty("invalidVotes")
    val invalidVotes: List<InvalidVote>,
) : FaultData

data class InvalidVote(
    @param:JsonProperty(value = "proposal", required = true)
    @get:JsonProperty("proposal")
    val proposal: UtxoOutputReference,
    @param:JsonProperty(value = "voter", required = true)
    @get:JsonProperty("voter")
    val voter: GovernanceVoter,
)
