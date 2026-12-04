package io.newm.kogmios.protocols.model.serializers

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonToken
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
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

internal class MetadataValueDeserializer : StdDeserializer<MetadataValue>(MetadataValue::class.java) {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): MetadataValue {
        val startToken =
            parser.currentToken()
                ?: parser.nextToken()
                ?: return context.reportInputMismatch(MetadataValue::class.java, "unexpected end of metadata stream")
        val node = context.readTree(parser)
        if (node.isMissingNode) {
            return context.reportInputMismatch(MetadataValue::class.java, "unexpected end of metadata stream")
        }
        if (startToken != JsonToken.START_OBJECT) {
            return MetadataJson(node)
        }
        return tryDecodeDetailedMetadata(node) ?: MetadataJson(node)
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
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): MetadataMap = deserializeDetailedMetadata(parser, context, this, MetadataMap::class.java) as MetadataMap
}

internal class MetadataListDeserializer : StdDeserializer<MetadataList>(MetadataList::class.java) {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): MetadataList = deserializeDetailedMetadata(parser, context, this, MetadataList::class.java) as MetadataList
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

private object PushedContainer

private sealed interface DecodeFrame

private class DecodeListFrame(
    val array: ArrayNode,
    val list: MetadataList,
    var index: Int = 0,
    var awaitingElement: Boolean = false,
) : DecodeFrame

private class DecodeMapFrame(
    val array: ArrayNode,
    val map: MetadataMap,
    var index: Int = 0,
    var pendingValueNode: JsonNode? = null,
    var completedKey: MetadataValue? = null,
    var awaitingKey: Boolean = false,
    var awaitingValue: Boolean = false,
) : DecodeFrame

private fun tryDecodeDetailedMetadata(root: JsonNode): MetadataValue? {
    val stack = ArrayDeque<DecodeFrame>()
    when (val initial = decodeImmediateOrPush(root, stack)) {
        null -> return null
        is MetadataValue -> return initial
        PushedContainer -> Unit
    }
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
                    when (val step = decodeImmediateOrPush(elementNode, stack)) {
                        null -> {
                            return null
                        }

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

            is DecodeMapFrame -> {
                if (frame.awaitingKey) {
                    frame.awaitingKey = false
                    val entryKey = completedChild!!
                    val valueNode = frame.pendingValueNode!!
                    frame.pendingValueNode = null
                    when (val valueStep = decodeImmediateOrPush(valueNode, stack)) {
                        null -> {
                            return null
                        }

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
                    if (entryNode !is ObjectNode || entryNode.size() != 2) {
                        return null
                    }
                    val keyNode = entryNode.get("k") ?: return null
                    val valueNode = entryNode.get("v") ?: return null
                    val decodedKey =
                        when (val keyStep = decodeImmediateOrPush(keyNode, stack)) {
                            null -> {
                                return null
                            }

                            is MetadataValue -> {
                                keyStep
                            }

                            PushedContainer -> {
                                frame.pendingValueNode = valueNode
                                frame.awaitingKey = true
                                continue@outer
                            }

                            else -> {
                                return null
                            }
                        }
                    when (val valueStep = decodeImmediateOrPush(valueNode, stack)) {
                        null -> {
                            return null
                        }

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
        }
    }
    return completedChild
}

private fun decodeImmediateOrPush(
    node: JsonNode,
    stack: ArrayDeque<DecodeFrame>,
): Any? {
    if (node !is ObjectNode || node.size() != 1) {
        return null
    }
    val fieldName = node.fieldNames().next()
    val child = node.get(fieldName) ?: return null
    return when (fieldName) {
        "int" -> {
            if (child.isIntegralNumber) MetadataInteger(child.bigIntegerValue()) else null
        }

        "string" -> {
            if (child.isTextual) MetadataString(child.textValue()) else null
        }

        "bytes" -> {
            if (child.isTextual) MetadataBytes(child.textValue()) else null
        }

        "list" -> {
            if (child !is ArrayNode) {
                null
            } else {
                val list = MetadataList()
                if (child.isEmpty) {
                    list
                } else {
                    stack.addLast(DecodeListFrame(child, list))
                    PushedContainer
                }
            }
        }

        "map" -> {
            if (child !is ArrayNode) {
                null
            } else {
                val map = MetadataMap()
                if (child.isEmpty) {
                    map
                } else {
                    stack.addLast(DecodeMapFrame(child, map))
                    PushedContainer
                }
            }
        }

        else -> {
            null
        }
    }
}

private sealed interface ReadFrame

private class WrapperFrame(
    val expectedType: Class<out MetadataValue>,
    var value: MetadataValue? = null,
) : ReadFrame

private class ListFrame(
    val list: MetadataList,
) : ReadFrame

private class MapArrayFrame(
    val map: MetadataMap,
) : ReadFrame

private class MapEntryFrame(
    val map: MetadataMap,
    var key: MetadataValue? = null,
    var value: MetadataValue? = null,
    var awaitingKey: Boolean = false,
) : ReadFrame

private fun deserializeDetailedMetadata(
    parser: JsonParser,
    context: DeserializationContext,
    deserializer: StdDeserializer<*>,
    rootExpectedType: Class<out MetadataValue>,
): MetadataValue {
    val startToken = parser.currentToken() ?: parser.nextToken()
    if (startToken != JsonToken.START_OBJECT) {
        return context.reportInputMismatch(rootExpectedType, "expected metadata object")
    }
    val stack = ArrayDeque<ReadFrame>()
    stack.addLast(WrapperFrame(rootExpectedType))
    while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is WrapperFrame -> {
                when (parser.nextToken()) {
                    JsonToken.END_OBJECT -> {
                        val completed =
                            frame.value
                                ?: return context.reportInputMismatch(frame.expectedType, "unknown metadata value")
                        stack.removeLast()
                        if (stack.isEmpty()) {
                            return completed
                        }
                        when (val parent = stack.last()) {
                            is ListFrame -> {
                                parent.list.add(completed)
                            }

                            is MapEntryFrame -> {
                                if (parent.awaitingKey) {
                                    parent.key = completed
                                } else {
                                    parent.value = completed
                                }
                            }

                            is WrapperFrame,
                            is MapArrayFrame,
                            -> {
                                return context.reportInputMismatch(frame.expectedType, "unexpected parent metadata frame")
                            }
                        }
                    }

                    JsonToken.FIELD_NAME -> {
                        val fieldName = parser.currentName()
                        val valueToken =
                            parser.nextToken()
                                ?: return context.reportInputMismatch(frame.expectedType, "unexpected end of metadata value")
                        when (fieldName) {
                            "int" -> {
                                if (frame.expectedType != MetadataValue::class.java || frame.value != null) {
                                    return context.reportInputMismatch(frame.expectedType, "unexpected int metadata tag")
                                }
                                if (valueToken != JsonToken.VALUE_NUMBER_INT) {
                                    return context.reportInputMismatch(MetadataInteger::class.java, "expected integer metadata value")
                                }
                                frame.value = MetadataInteger(parser.bigIntegerValue)
                            }

                            "string" -> {
                                if (frame.expectedType != MetadataValue::class.java || frame.value != null) {
                                    return context.reportInputMismatch(frame.expectedType, "unexpected string metadata tag")
                                }
                                if (valueToken != JsonToken.VALUE_STRING) {
                                    return context.reportInputMismatch(MetadataString::class.java, "expected string metadata value")
                                }
                                frame.value = MetadataString(parser.text)
                            }

                            "bytes" -> {
                                if (frame.expectedType != MetadataValue::class.java || frame.value != null) {
                                    return context.reportInputMismatch(frame.expectedType, "unexpected bytes metadata tag")
                                }
                                if (valueToken != JsonToken.VALUE_STRING) {
                                    return context.reportInputMismatch(MetadataBytes::class.java, "expected bytes metadata value")
                                }
                                frame.value = MetadataBytes(parser.text)
                            }

                            "list" -> {
                                val allowsList =
                                    frame.expectedType == MetadataValue::class.java ||
                                        frame.expectedType == MetadataList::class.java
                                if (!allowsList || frame.value != null) {
                                    return context.reportInputMismatch(frame.expectedType, "unexpected list metadata tag")
                                }
                                if (valueToken != JsonToken.START_ARRAY) {
                                    return context.reportInputMismatch(MetadataList::class.java, "expected metadata list array")
                                }
                                val list = MetadataList()
                                frame.value = list
                                stack.addLast(ListFrame(list))
                            }

                            "map" -> {
                                val allowsMap =
                                    frame.expectedType == MetadataValue::class.java ||
                                        frame.expectedType == MetadataMap::class.java
                                if (!allowsMap || frame.value != null) {
                                    return context.reportInputMismatch(frame.expectedType, "unexpected map metadata tag")
                                }
                                if (valueToken != JsonToken.START_ARRAY) {
                                    return context.reportInputMismatch(MetadataMap::class.java, "expected metadata map array")
                                }
                                val map = MetadataMap()
                                frame.value = map
                                stack.addLast(MapArrayFrame(map))
                            }

                            else -> {
                                if (!context.handleUnknownProperty(parser, deserializer, frame.expectedType, fieldName)) {
                                    parser.skipChildren()
                                }
                            }
                        }
                    }

                    else -> {
                        return context.reportInputMismatch(frame.expectedType, "unexpected token in metadata value")
                    }
                }
            }

            is ListFrame -> {
                when (parser.nextToken()) {
                    JsonToken.END_ARRAY -> stack.removeLast()
                    JsonToken.START_OBJECT -> stack.addLast(WrapperFrame(MetadataValue::class.java))
                    else -> return context.reportInputMismatch(MetadataValue::class.java, "expected metadata object in list")
                }
            }

            is MapArrayFrame -> {
                when (parser.nextToken()) {
                    JsonToken.END_ARRAY -> stack.removeLast()
                    JsonToken.START_OBJECT -> stack.addLast(MapEntryFrame(frame.map))
                    else -> return context.reportInputMismatch(MetadataMap::class.java, "expected metadata map entry object")
                }
            }

            is MapEntryFrame -> {
                when (parser.nextToken()) {
                    JsonToken.END_OBJECT -> {
                        val entryKey =
                            frame.key
                                ?: return context.reportInputMismatch(MetadataMap::class.java, "missing metadata map key")
                        val entryValue =
                            frame.value
                                ?: return context.reportInputMismatch(MetadataMap::class.java, "missing metadata map value")
                        frame.map[entryKey] = entryValue
                        stack.removeLast()
                    }

                    JsonToken.FIELD_NAME -> {
                        val fieldName = parser.currentName()
                        val valueToken =
                            parser.nextToken()
                                ?: return context.reportInputMismatch(MetadataMap::class.java, "unexpected end of metadata map entry")
                        when (fieldName) {
                            "k" -> {
                                if (frame.key != null) {
                                    return context.reportInputMismatch(MetadataMap::class.java, "duplicate metadata map key")
                                }
                                if (valueToken != JsonToken.START_OBJECT) {
                                    return context.reportInputMismatch(MetadataValue::class.java, "expected metadata key object")
                                }
                                frame.awaitingKey = true
                                stack.addLast(WrapperFrame(MetadataValue::class.java))
                            }

                            "v" -> {
                                if (frame.value != null) {
                                    return context.reportInputMismatch(MetadataMap::class.java, "duplicate metadata map value")
                                }
                                if (valueToken != JsonToken.START_OBJECT) {
                                    return context.reportInputMismatch(MetadataValue::class.java, "expected metadata value object")
                                }
                                frame.awaitingKey = false
                                stack.addLast(WrapperFrame(MetadataValue::class.java))
                            }

                            else -> {
                                if (!context.handleUnknownProperty(parser, deserializer, MetadataMap::class.java, fieldName)) {
                                    parser.skipChildren()
                                }
                            }
                        }
                    }

                    else -> {
                        return context.reportInputMismatch(MetadataMap::class.java, "unexpected token in metadata map entry")
                    }
                }
            }
        }
    }
    return context.reportInputMismatch(rootExpectedType, "unexpected end of metadata stream")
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
