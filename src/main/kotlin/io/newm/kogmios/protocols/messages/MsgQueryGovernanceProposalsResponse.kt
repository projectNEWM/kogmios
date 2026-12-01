package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.result.GovernanceProposalsResult

@JsonTypeName(MsgQuery.METHOD_QUERY_LEDGER_STATE_GOVERNANCE_PROPOSALS)
data class MsgQueryGovernanceProposalsResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: GovernanceProposalsResult,
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    override val id: String,
) : JsonRpcSuccessResponse()
