package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

/**
 * Container for an error response from Ogmios
 */
data class JsonRpcErrorResponse(
    @param:JsonProperty(value = "error", required = true)
    @get:JsonProperty("error")
    val error: Fault,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
    @get:JsonIgnore
    val cause: Throwable? = null,
) : JsonRpcResponse()
