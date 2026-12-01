package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.result.ConstitutionalCommitteeResult

@JsonTypeName(MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTIONAL_COMMITTEE)
data class MsgQueryConstitutionalCommitteeResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: ConstitutionalCommitteeResult?,
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    override val id: String,
) : JsonRpcSuccessResponse()
