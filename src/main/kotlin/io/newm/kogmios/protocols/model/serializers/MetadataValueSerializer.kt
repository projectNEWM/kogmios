package io.newm.kogmios.protocols.model.serializers

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.BeanProperty
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import com.fasterxml.jackson.databind.deser.ContextualDeserializer
import com.fasterxml.jackson.databind.deser.std.StdDeserializer
import io.newm.kogmios.protocols.model.MetadataBytes
import io.newm.kogmios.protocols.model.MetadataInteger
import io.newm.kogmios.protocols.model.MetadataJson
import io.newm.kogmios.protocols.model.MetadataList
import io.newm.kogmios.protocols.model.MetadataMap
import io.newm.kogmios.protocols.model.MetadataString
import io.newm.kogmios.protocols.model.MetadataValue
import io.newm.kogmios.serializers.DeepJsonNodeSerializer

internal class MetadataValueDeserializer(
    private val allowNull: Boolean = false,
) : StdDeserializer<MetadataValue>(MetadataValue::class.java),
    ContextualDeserializer {
    override fun createContextual(
        ctxt: DeserializationContext,
        property: BeanProperty?,
    ): JsonDeserializer<*> =
        if (property != null) {
            MetadataValueDeserializer(allowNull = true)
        } else {
            this
        }

    override fun getNullValue(context: DeserializationContext): MetadataValue? =
        if (allowNull) {
            null
        } else {
            context.reportInputMismatch(MetadataValue::class.java, "MetadataValue cannot be null")
        }

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): MetadataValue = deserializeMetadataValue(context.readTree(parser), context)
}

internal class MetadataJsonSerializer : JsonSerializer<MetadataJson>() {
    override fun serialize(
        value: MetadataJson,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        DeepJsonNodeSerializer().serialize(value.value, generator, serializers)
    }
}

internal class MetadataMapDeserializer : StdDeserializer<MetadataMap>(MetadataMap::class.java) {
    override fun getNullValue(context: DeserializationContext): MetadataMap = context.reportInputMismatch(MetadataMap::class.java, "MetadataMap cannot be null")

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): MetadataMap {
        val node = context.readTree(parser)
        if (!node.isObject) {
            return context.reportInputMismatch(MetadataMap::class.java, "Expected object for MetadataMap")
        }
        val mapField = if (node.size() == 1) node.get("map") else null
        return if (mapField != null && isDetailedMapEntries(mapField)) {
            deserializeDetailedMetadataMap(mapField, context)
        } else {
            deserializeUntaggedMetadataMap(node, context)
        }
    }
}

internal class MetadataListDeserializer : StdDeserializer<MetadataList>(MetadataList::class.java) {
    override fun getNullValue(context: DeserializationContext): MetadataList = context.reportInputMismatch(MetadataList::class.java, "MetadataList cannot be null")

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): MetadataList {
        val node = context.readTree(parser)
        val elements =
            when {
                node.isArray -> node
                node.isObject && node.size() == 1 && node.get("list")?.isArray == true -> node.get("list")
                else -> return context.reportInputMismatch(MetadataList::class.java, "Expected array or list wrapper for MetadataList")
            }
        return deserializeMetadataListElements(elements, context)
    }
}

private fun deserializeMetadataValue(
    node: JsonNode,
    context: DeserializationContext
): MetadataValue {
    if (node.isObject) {
        if (node.size() == 1) {
            val (key, value) = node.properties().first()
            when (key) {
                "int" -> if (value.isIntegralNumber) return MetadataInteger(value.bigIntegerValue())
                "string" -> if (value.isTextual) return MetadataString(value.textValue())
                "bytes" -> if (value.isTextual && isHexBytes(value.textValue())) return MetadataBytes(value.textValue())
                "list" -> if (value.isArray) return deserializeMetadataListElements(value, context)
                "map" -> if (isDetailedMapEntries(value)) return deserializeDetailedMetadataMap(value, context)
            }
        }
        return deserializeUntaggedMetadataMap(node, context)
    }
    return when {
        node.isArray -> deserializeMetadataListElements(node, context)
        node.isIntegralNumber -> MetadataInteger(node.bigIntegerValue())
        node.isTextual -> MetadataString(node.textValue())
        else -> context.reportInputMismatch(MetadataValue::class.java, "Unsupported metadata value: ${node.nodeType}")
    }
}

private fun deserializeDetailedMetadataMap(
    entriesNode: JsonNode,
    context: DeserializationContext
): MetadataMap =
    MetadataMap().apply {
        entriesNode.forEach { entry ->
            val key = deserializeMetadataValue(entry.get("k"), context)
            val value = deserializeMetadataValue(entry.get("v"), context)
            this[key] = value
        }
    }

private fun deserializeUntaggedMetadataMap(
    objectNode: JsonNode,
    context: DeserializationContext
): MetadataMap =
    MetadataMap().apply {
        objectNode.properties().forEach { (fieldName, fieldValue) ->
            this[MetadataString(fieldName)] = deserializeMetadataValue(fieldValue, context)
        }
    }

private fun deserializeMetadataListElements(
    arrayNode: JsonNode,
    context: DeserializationContext
): MetadataList =
    MetadataList().apply {
        arrayNode.forEach { element ->
            add(deserializeMetadataValue(element, context))
        }
    }

private fun isDetailedMapEntries(node: JsonNode): Boolean =
    node.isArray &&
        node.all { entry ->
            entry.isObject && entry.size() == 2 && entry.has("k") && entry.has("v")
        }

private fun isHexBytes(value: String): Boolean =
    value.length % 2 == 0 &&
        value.all { char ->
            char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'
        }

internal class MetadataMapSerializer : JsonSerializer<MetadataMap>() {
    override fun serialize(
        value: MetadataMap,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        generator.writeStartObject()
        generator.writeArrayFieldStart("map")
        value.forEach { (key, item) ->
            generator.writeStartObject()
            generator.writeObjectField("k", key)
            generator.writeObjectField("v", item)
            generator.writeEndObject()
        }
        generator.writeEndArray()
        generator.writeEndObject()
    }
}

internal class MetadataListSerializer : JsonSerializer<MetadataList>() {
    override fun serialize(
        value: MetadataList,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        generator.writeStartObject()
        generator.writeArrayFieldStart("list")
        value.forEach(generator::writeObject)
        generator.writeEndArray()
        generator.writeEndObject()
    }
}
