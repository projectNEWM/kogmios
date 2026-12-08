package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import io.newm.kogmios.serializers.DeepJsonNodeSerializer
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

/**
 * Stage-1 JSON-RPC outer envelope decoded prior to inner result or error payload binding.
 */
data class JsonRpcEnvelope(
    val jsonrpc: String? = null,
    val method: String? = null,
    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
    val result: JsonNode? = null,
    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
    val error: JsonNode? = null,
    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
    val id: JsonNode? = null,
    @get:JsonIgnore
    val hasResult: Boolean = false,
    @get:JsonIgnore
    val hasError: Boolean = false,
    @get:JsonIgnore
    val hasId: Boolean = false,
) {
    @get:JsonIgnore
    val correlationId: String? = JsonRpcIdDeserializer.nodeToIdString(id)

    override fun toString(): String = "JsonRpcEnvelope(jsonrpc=$jsonrpc, method=$method, hasResult=$hasResult, hasError=$hasError, hasId=$hasId, correlationId=$correlationId)"
}
