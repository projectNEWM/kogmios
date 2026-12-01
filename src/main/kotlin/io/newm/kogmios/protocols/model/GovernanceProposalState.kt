package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonProperty

data class GovernanceProposalState(
    @param:JsonProperty(value = "proposal", required = true)
    @get:JsonProperty("proposal")
    val proposal: GovernanceProposalReference,
    @param:JsonProperty(value = "deposit", required = true)
    @get:JsonProperty("deposit")
    val deposit: Ada,
    @param:JsonProperty(value = "returnAccount", required = true)
    @get:JsonProperty("returnAccount")
    val returnAccount: String,
    @param:JsonProperty(value = "metadata", required = true)
    @get:JsonProperty("metadata")
    val metadata: AnchorMetadata,
    @param:JsonProperty(value = "action", required = true)
    @get:JsonProperty("action")
    val action: GovernanceAction,
    @param:JsonProperty(value = "since", required = true)
    @get:JsonProperty("since")
    val since: Mandate,
    @param:JsonProperty(value = "until", required = true)
    @get:JsonProperty("until")
    val until: Mandate,
    @param:JsonProperty(value = "votes", required = true)
    @get:JsonProperty("votes")
    val votes: List<GovernanceVote>,
)
