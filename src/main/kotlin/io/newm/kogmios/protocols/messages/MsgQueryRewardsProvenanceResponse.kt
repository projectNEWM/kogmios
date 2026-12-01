package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.RewardsProvenanceResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

@JsonTypeName(MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARDS_PROVENANCE)
data class MsgQueryRewardsProvenanceResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: RewardsProvenanceResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
