package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.GenesisConfigResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

/**
 * Response that comes back from Ogmios after a queryNetworkGenesisConfiguration message is sent.
 */

@JsonTypeName(MsgQuery.METHOD_QUERY_NETWORK_GENESIS_CONFIGURATION)
data class MsgQueryGenesisConfigResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: GenesisConfigResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
