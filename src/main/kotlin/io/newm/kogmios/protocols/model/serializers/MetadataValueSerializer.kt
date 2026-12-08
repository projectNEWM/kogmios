package io.newm.kogmios.protocols.model.serializers

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.BeanProperty
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import com.fasterxml.jackson.databind.deser.ContextualDeserializer
import com.fasterxml.jackson.databind.deser.std.StdDeserializer
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import io.newm.kogmios.protocols.model.MetadataBytes
import io.newm.kogmios.protocols.model.MetadataInteger
import io.newm.kogmios.protocols.model.MetadataJson
import io.newm.kogmios.protocols.model.MetadataList
import io.newm.kogmios.protocols.model.MetadataMap
import io.newm.kogmios.protocols.model.MetadataString
import io.newm.kogmios.protocols.model.MetadataValue
import io.newm.kogmios.serializers.DeepJsonNodeSerializer
import java.util.Collections
import java.util.IdentityHashMap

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
    ): MetadataValue {
        val node = readMetadataTree(parser, context, MetadataValue::class.java)
        return decodeMetadataValueIteratively(node, context)
    }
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
        val node = readMetadataTree(parser, context, MetadataMap::class.java)
        if (node !is ObjectNode) {
            return context.reportInputMismatch(MetadataMap::class.java, "Expected object for MetadataMap")
        }
        val mapField = if (node.size() == 1) node.get("map") else null
        return if (mapField is ArrayNode && isDetailedMapEntries(mapField)) {
            decodeDetailedMetadataMapIteratively(mapField, context)
        } else {
            decodeUntaggedMetadataMapIteratively(node, context)
        }
    }
}

internal class MetadataListDeserializer : StdDeserializer<MetadataList>(MetadataList::class.java) {
    override fun getNullValue(context: DeserializationContext): MetadataList = context.reportInputMismatch(MetadataList::class.java, "MetadataList cannot be null")

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): MetadataList {
        val node = readMetadataTree(parser, context, MetadataList::class.java)
        val elements =
            when {
                node is ArrayNode -> node
                node is ObjectNode && node.size() == 1 && node.get("list") is ArrayNode -> node.get("list") as ArrayNode
                else -> return context.reportInputMismatch(MetadataList::class.java, "Expected array or list wrapper for MetadataList")
            }
        return decodeMetadataListIteratively(elements, context)
    }
}

internal class MetadataMapSerializer : JsonSerializer<MetadataMap>() {
    override fun serialize(
        value: MetadataMap,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        serializeMetadata(value, generator)
    }
}

internal class MetadataListSerializer : JsonSerializer<MetadataList>() {
    override fun serialize(
        value: MetadataList,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        serializeMetadata(value, generator)
    }
}

private fun readMetadataTree(
    parser: JsonParser,
    context: DeserializationContext,
    targetType: Class<out MetadataValue>,
): JsonNode {
    if (parser.currentToken() == null && parser.nextToken() == null) {
        context.reportInputMismatch<MetadataValue>(targetType, "unexpected end of metadata stream")
    }
    val node = context.readTree(parser)
    if (node == null || node.isMissingNode) {
        context.reportInputMismatch<MetadataValue>(targetType, "unexpected end of metadata stream")
    }
    return node
}

private object PushedContainer

private sealed interface DecodeFrame

private class DecodeListFrame(
    val array: ArrayNode,
    val list: MetadataList,
    var index: Int = 0,
    var awaitingElement: Boolean = false,
) : DecodeFrame

private class DecodeDetailedMapFrame(
    val array: ArrayNode,
    val map: MetadataMap,
    var index: Int = 0,
    var pendingValueNode: JsonNode? = null,
    var completedKey: MetadataValue? = null,
    var awaitingKey: Boolean = false,
    var awaitingValue: Boolean = false,
) : DecodeFrame

private class DecodeUntaggedMapFrame(
    val entries: Iterator<Map.Entry<String, JsonNode>>,
    val map: MetadataMap,
    var pendingKey: MetadataString? = null,
) : DecodeFrame

private fun decodeMetadataValueIteratively(
    root: JsonNode,
    context: DeserializationContext,
): MetadataValue {
    val stack = ArrayDeque<DecodeFrame>()
    when (val initial = decodeNodeOrPush(root, stack, context)) {
        is MetadataValue -> return initial
        PushedContainer -> return runDecodeLoop(stack, context)
        else -> return context.reportInputMismatch(MetadataValue::class.java, "Unsupported metadata value: ${root.nodeType}")
    }
}

private fun decodeDetailedMetadataMapIteratively(
    entriesNode: ArrayNode,
    context: DeserializationContext,
): MetadataMap {
    if (entriesNode.isEmpty) {
        return MetadataMap()
    }
    val stack = ArrayDeque<DecodeFrame>()
    stack.addLast(DecodeDetailedMapFrame(entriesNode, MetadataMap()))
    return runDecodeLoop(stack, context) as MetadataMap
}

private fun decodeUntaggedMetadataMapIteratively(
    objectNode: ObjectNode,
    context: DeserializationContext,
): MetadataMap {
    if (objectNode.isEmpty) {
        return MetadataMap()
    }
    val stack = ArrayDeque<DecodeFrame>()
    stack.addLast(DecodeUntaggedMapFrame(objectNode.properties().iterator(), MetadataMap()))
    return runDecodeLoop(stack, context) as MetadataMap
}

private fun decodeMetadataListIteratively(
    arrayNode: ArrayNode,
    context: DeserializationContext,
): MetadataList {
    if (arrayNode.isEmpty) {
        return MetadataList()
    }
    val stack = ArrayDeque<DecodeFrame>()
    stack.addLast(DecodeListFrame(arrayNode, MetadataList()))
    return runDecodeLoop(stack, context) as MetadataList
}

private fun runDecodeLoop(
    stack: ArrayDeque<DecodeFrame>,
    context: DeserializationContext,
): MetadataValue {
    var completedChild: MetadataValue? = null
    outer@ while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is DecodeListFrame -> {
                if (frame.awaitingElement) {
                    frame.list.add(completedChild!!)
                    frame.awaitingElement = false
                }
                while (frame.index < frame.array.size()) {
                    val elementNode = frame.array.get(frame.index++)
                    when (val step = decodeNodeOrPush(elementNode, stack, context)) {
                        is MetadataValue -> {
                            frame.list.add(step)
                        }

                        PushedContainer -> {
                            frame.awaitingElement = true
                            continue@outer
                        }
                    }
                }
                completedChild = frame.list
                stack.removeLast()
            }

            is DecodeDetailedMapFrame -> {
                if (frame.awaitingKey) {
                    frame.awaitingKey = false
                    val entryKey = completedChild!!
                    val valueNode = frame.pendingValueNode!!
                    frame.pendingValueNode = null
                    when (val valueStep = decodeNodeOrPush(valueNode, stack, context)) {
                        is MetadataValue -> {
                            frame.map[entryKey] = valueStep
                        }

                        PushedContainer -> {
                            frame.completedKey = entryKey
                            frame.awaitingValue = true
                            continue@outer
                        }
                    }
                } else if (frame.awaitingValue) {
                    frame.awaitingValue = false
                    val entryKey = frame.completedKey!!
                    frame.completedKey = null
                    frame.map[entryKey] = completedChild!!
                }
                while (frame.index < frame.array.size()) {
                    val entryNode = frame.array.get(frame.index++)
                    val keyNode = entryNode.get("k")
                    val valueNode = entryNode.get("v")
                    val decodedKey =
                        when (val keyStep = decodeNodeOrPush(keyNode, stack, context)) {
                            is MetadataValue -> {
                                keyStep
                            }

                            PushedContainer -> {
                                frame.pendingValueNode = valueNode
                                frame.awaitingKey = true
                                continue@outer
                            }

                            else -> {
                                return context.reportInputMismatch(MetadataMap::class.java, "Unsupported metadata map key")
                            }
                        }
                    when (val valueStep = decodeNodeOrPush(valueNode, stack, context)) {
                        is MetadataValue -> {
                            frame.map[decodedKey] = valueStep
                        }

                        PushedContainer -> {
                            frame.completedKey = decodedKey
                            frame.awaitingValue = true
                            continue@outer
                        }
                    }
                }
                completedChild = frame.map
                stack.removeLast()
            }

            is DecodeUntaggedMapFrame -> {
                val pendingKey = frame.pendingKey
                if (pendingKey != null) {
                    frame.map[pendingKey] = completedChild!!
                    frame.pendingKey = null
                }
                while (frame.entries.hasNext()) {
                    val (fieldName, fieldValue) = frame.entries.next()
                    val key = MetadataString(fieldName)
                    when (val valueStep = decodeNodeOrPush(fieldValue, stack, context)) {
                        is MetadataValue -> {
                            frame.map[key] = valueStep
                        }

                        PushedContainer -> {
                            frame.pendingKey = key
                            continue@outer
                        }
                    }
                }
                completedChild = frame.map
                stack.removeLast()
            }
        }
    }
    return completedChild!!
}

private fun decodeNodeOrPush(
    node: JsonNode,
    stack: ArrayDeque<DecodeFrame>,
    context: DeserializationContext,
): Any {
    if (node is ObjectNode) {
        if (node.size() == 1) {
            val (key, value) = node.properties().first()
            when (key) {
                "int" -> if (value.isIntegralNumber) return MetadataInteger(value.bigIntegerValue())
                "string" -> if (value.isTextual) return MetadataString(value.textValue())
                "bytes" -> if (value.isTextual && isHexBytes(value.textValue())) return MetadataBytes(value.textValue())
                "list" -> if (value is ArrayNode) return pushListOrEmpty(value, stack)
                "map" -> if (value is ArrayNode && isDetailedMapEntries(value)) return pushDetailedMapOrEmpty(value, stack)
            }
        }
        return pushUntaggedMapOrEmpty(node, stack)
    }
    return when {
        node is ArrayNode -> pushListOrEmpty(node, stack)
        node.isIntegralNumber -> MetadataInteger(node.bigIntegerValue())
        node.isTextual -> MetadataString(node.textValue())
        else -> context.reportInputMismatch(MetadataValue::class.java, "Unsupported metadata value: ${node.nodeType}")
    }
}

private fun pushListOrEmpty(
    arrayNode: ArrayNode,
    stack: ArrayDeque<DecodeFrame>,
): Any =
    if (arrayNode.isEmpty) {
        MetadataList()
    } else {
        stack.addLast(DecodeListFrame(arrayNode, MetadataList()))
        PushedContainer
    }

private fun pushDetailedMapOrEmpty(
    arrayNode: ArrayNode,
    stack: ArrayDeque<DecodeFrame>,
): Any =
    if (arrayNode.isEmpty) {
        MetadataMap()
    } else {
        stack.addLast(DecodeDetailedMapFrame(arrayNode, MetadataMap()))
        PushedContainer
    }

private fun pushUntaggedMapOrEmpty(
    objectNode: ObjectNode,
    stack: ArrayDeque<DecodeFrame>,
): Any =
    if (objectNode.isEmpty) {
        MetadataMap()
    } else {
        stack.addLast(DecodeUntaggedMapFrame(objectNode.properties().iterator(), MetadataMap()))
        PushedContainer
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

private sealed interface WriteFrame

private class WriteListFrame(
    val list: MetadataList,
    val iterator: Iterator<MetadataValue>,
) : WriteFrame

private class WriteMapFrame(
    val map: MetadataMap,
    val iterator: Iterator<Map.Entry<MetadataValue, MetadataValue>>,
    var pendingValue: MetadataValue? = null,
    var closeEntryAfterChild: Boolean = false,
) : WriteFrame

private fun serializeMetadata(
    root: MetadataValue,
    generator: JsonGenerator,
) {
    val stack = ArrayDeque<WriteFrame>()
    val ancestors = Collections.newSetFromMap(IdentityHashMap<MetadataValue, Boolean>())
    writeScalarOrPushContainer(root, generator, stack, ancestors)
    outer@ while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is WriteListFrame -> {
                while (frame.iterator.hasNext()) {
                    val item = frame.iterator.next()
                    if (writeScalarOrPushContainer(item, generator, stack, ancestors)) {
                        continue@outer
                    }
                }
                generator.writeEndArray()
                generator.writeEndObject()
                ancestors.remove(frame.list)
                stack.removeLast()
            }

            is WriteMapFrame -> {
                val pendingValue = frame.pendingValue
                if (pendingValue != null) {
                    frame.pendingValue = null
                    generator.writeFieldName("v")
                    if (writeScalarOrPushContainer(pendingValue, generator, stack, ancestors)) {
                        frame.closeEntryAfterChild = true
                        continue@outer
                    }
                    generator.writeEndObject()
                } else if (frame.closeEntryAfterChild) {
                    frame.closeEntryAfterChild = false
                    generator.writeEndObject()
                }
                while (frame.iterator.hasNext()) {
                    val (entryKey, entryValue) = frame.iterator.next()
                    generator.writeStartObject()
                    generator.writeFieldName("k")
                    if (writeScalarOrPushContainer(entryKey, generator, stack, ancestors)) {
                        frame.pendingValue = entryValue
                        continue@outer
                    }
                    generator.writeFieldName("v")
                    if (writeScalarOrPushContainer(entryValue, generator, stack, ancestors)) {
                        frame.closeEntryAfterChild = true
                        continue@outer
                    }
                    generator.writeEndObject()
                }
                generator.writeEndArray()
                generator.writeEndObject()
                ancestors.remove(frame.map)
                stack.removeLast()
            }
        }
    }
}

private fun writeScalarOrPushContainer(
    value: MetadataValue,
    generator: JsonGenerator,
    stack: ArrayDeque<WriteFrame>,
    ancestors: MutableSet<MetadataValue>,
): Boolean =
    when (value) {
        is MetadataList -> {
            if (!ancestors.add(value)) {
                throw JsonMappingException.from(generator, "Direct self-reference leading to cycle")
            }
            generator.writeStartObject()
            generator.writeArrayFieldStart("list")
            if (value.isEmpty()) {
                generator.writeEndArray()
                generator.writeEndObject()
                ancestors.remove(value)
                false
            } else {
                stack.addLast(WriteListFrame(value, value.iterator()))
                true
            }
        }

        is MetadataMap -> {
            if (!ancestors.add(value)) {
                throw JsonMappingException.from(generator, "Direct self-reference leading to cycle")
            }
            generator.writeStartObject()
            generator.writeArrayFieldStart("map")
            if (value.isEmpty()) {
                generator.writeEndArray()
                generator.writeEndObject()
                ancestors.remove(value)
                false
            } else {
                stack.addLast(WriteMapFrame(value, value.entries.iterator()))
                true
            }
        }

        is MetadataInteger -> {
            generator.writeStartObject()
            generator.writeFieldName("int")
            generator.writeNumber(value.int)
            generator.writeEndObject()
            false
        }

        is MetadataString -> {
            generator.writeStartObject()
            generator.writeStringField("string", value.string)
            generator.writeEndObject()
            false
        }

        is MetadataBytes -> {
            generator.writeStartObject()
            generator.writeStringField("bytes", value.bytes)
            generator.writeEndObject()
            false
        }

        is MetadataJson -> {
            value.value.traverse(generator.codec).use { parser ->
                if (parser.nextToken() != null) {
                    generator.copyCurrentStructure(parser)
                }
            }
            false
        }
    }
