package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.TipResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

/**
 * Response that comes back from Ogmios after a queryNetworkTip message is sent.
 */

@JsonTypeName(MsgQuery.METHOD_QUERY_NETWORK_TIP)
data class MsgQueryTipResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: TipResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
