package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.TreasuryAndReservesResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

@JsonTypeName(MsgQuery.METHOD_QUERY_LEDGER_STATE_TREASURY_AND_RESERVES)
data class MsgQueryTreasuryAndReservesResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: TreasuryAndReservesResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
