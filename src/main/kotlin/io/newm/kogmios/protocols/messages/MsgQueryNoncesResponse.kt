package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.result.NoncesResult

@JsonTypeName(MsgQuery.METHOD_QUERY_LEDGER_STATE_NONCES)
data class MsgQueryNoncesResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: NoncesResult,
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    override val id: String,
) : JsonRpcSuccessResponse()
