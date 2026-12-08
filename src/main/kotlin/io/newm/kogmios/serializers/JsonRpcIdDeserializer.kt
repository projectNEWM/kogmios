package io.newm.kogmios.serializers

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonToken
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.deser.std.StdDeserializer

/**
 * Deserializes JSON-RPC `id` fields that may be omitted, `null`, strings, numbers, booleans, or structured JSON containers.
 */
internal class JsonRpcIdDeserializer : StdDeserializer<String?>(String::class.java) {
    override fun getNullValue(ctxt: DeserializationContext): String? = null

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): String? {
        if (parser.currentToken == null || parser.currentToken == JsonToken.VALUE_NULL) {
            return null
        }
        val node = context.readTree(parser)
        return nodeToIdString(node)
    }

    companion object {
        fun nodeToIdString(node: JsonNode?): String? =
            when {
                node == null || node.isNull || node.isMissingNode -> null
                node.isTextual -> node.textValue()
                node.isValueNode -> node.asText()
                else -> OgmiosJson.writeJsonNodeAsString(node)
            }
    }
}
