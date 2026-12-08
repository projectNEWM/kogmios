package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.DelegateRepresentativesResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

@JsonTypeName(MsgQuery.METHOD_QUERY_LEDGER_STATE_DELEGATE_REPRESENTATIVES)
data class MsgQueryDelegateRepresentativesResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: DelegateRepresentativesResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
