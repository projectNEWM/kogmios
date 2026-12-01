package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.ReleaseResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

/**
 * Response that comes back from Ogmios after a release message is sent.
 */

@JsonTypeName(MsgRelease.METHOD_NAME)
data class MsgReleaseResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: ReleaseResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
