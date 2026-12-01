package io.newm.kogmios.protocols.model.serializers

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonToken
import com.fasterxml.jackson.databind.BeanProperty
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.JsonMappingException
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
        context: DeserializationContext,
    ): MetadataValue = deserializeMetadata(parser, context, MetadataValue::class.java)
}

internal class MetadataJsonSerializer : JsonSerializer<MetadataJson>() {
    override fun serialize(
        value: MetadataJson,
        generator: JsonGenerator,
        serializers: SerializerProvider,
    ) {
        DeepJsonNodeSerializer().serialize(value.value, generator, serializers)
    }
}

internal class MetadataMapDeserializer : StdDeserializer<MetadataMap>(MetadataMap::class.java) {
    override fun getNullValue(context: DeserializationContext): MetadataMap = context.reportInputMismatch(MetadataMap::class.java, "MetadataMap cannot be null")

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext,
    ): MetadataMap = deserializeMetadata(parser, context, MetadataMap::class.java) as MetadataMap
}

internal class MetadataListDeserializer : StdDeserializer<MetadataList>(MetadataList::class.java) {
    override fun getNullValue(context: DeserializationContext): MetadataList = context.reportInputMismatch(MetadataList::class.java, "MetadataList cannot be null")

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext,
    ): MetadataList = deserializeMetadata(parser, context, MetadataList::class.java) as MetadataList
}

internal class MetadataMapSerializer : JsonSerializer<MetadataMap>() {
    override fun serialize(
        value: MetadataMap,
        generator: JsonGenerator,
        serializers: SerializerProvider,
    ) {
        serializeMetadata(value, generator, serializers)
    }
}

internal class MetadataListSerializer : JsonSerializer<MetadataList>() {
    override fun serialize(
        value: MetadataList,
        generator: JsonGenerator,
        serializers: SerializerProvider,
    ) {
        serializeMetadata(value, generator, serializers)
    }
}

private enum class RawJsonKind {
    INT,
    STRING,
    ARRAY,
    OBJECT,
    DETAILED_WRAPPER,
}

private class ParsedMetadata(
    val value: MetadataValue,
    val rawKind: RawJsonKind,
    val detailedMapEntries: List<Pair<MetadataValue, MetadataValue>>? = null,
    val kvEntry: Pair<MetadataValue, MetadataValue>? = null,
)

private sealed interface ReadFrame

private class ArrayReadFrame(
    val elements: ArrayList<MetadataValue> = ArrayList(),
    var kvEntries: ArrayList<Pair<MetadataValue, MetadataValue>>? = ArrayList(),
) : ReadFrame {
    fun addElement(parsed: ParsedMetadata) {
        val currentKv = kvEntries
        if (currentKv != null) {
            val pair = parsed.kvEntry
            if (pair != null && parsed.rawKind == RawJsonKind.OBJECT) {
                currentKv.add(pair)
            } else {
                // Flush previously deferred kv entries into elements before switching to plain list mode.
                if (elements.isEmpty() && currentKv.isNotEmpty()) {
                    for ((k, v) in currentKv) {
                        elements.add(kvPairToMetadataMap(k, v))
                    }
                }
                kvEntries = null
                elements.add(parsed.value)
            }
        } else {
            elements.add(parsed.value)
        }
    }

    fun toMetadataList(): MetadataList {
        val currentKv = kvEntries
        if (currentKv != null && elements.isEmpty() && currentKv.isNotEmpty()) {
            val materialized = ArrayList<MetadataValue>(currentKv.size)
            for ((k, v) in currentKv) {
                materialized.add(kvPairToMetadataMap(k, v))
            }
            return MetadataList(materialized)
        }
        return MetadataList(elements)
    }
}

private class ObjectReadFrame(
    val isRoot: Boolean,
    val rootExpectedType: Class<out MetadataValue>,
    var pendingFieldName: String? = null,
    var fieldCount: Int = 0,
    var firstKey: String? = null,
    var firstValue: ParsedMetadata? = null,
    var secondKey: String? = null,
    var secondValue: ParsedMetadata? = null,
    var overflowMap: MetadataMap? = null,
) : ReadFrame {
    fun addField(
        name: String,
        parsed: ParsedMetadata,
    ) {
        when (fieldCount) {
            0 -> {
                firstKey = name
                firstValue = parsed
            }

            1 -> {
                if (firstKey == "map") {
                    val prev = firstValue!!
                    if (prev.rawKind == RawJsonKind.ARRAY &&
                        prev.detailedMapEntries != null &&
                        (prev.value as MetadataList).isEmpty() &&
                        prev.detailedMapEntries.isNotEmpty()
                    ) {
                        val materialized = ArrayList<MetadataValue>(prev.detailedMapEntries.size)
                        for ((k, v) in prev.detailedMapEntries) {
                            materialized.add(kvPairToMetadataMap(k, v))
                        }
                        firstValue = ParsedMetadata(MetadataList(materialized), RawJsonKind.ARRAY)
                    }
                }
                secondKey = name
                secondValue = parsed
            }

            else -> {
                val map =
                    overflowMap
                        ?: MetadataMap().also { m ->
                            m[MetadataString(firstKey!!)] = firstValue!!.value
                            m[MetadataString(secondKey!!)] = secondValue!!.value
                            firstValue = null
                            secondValue = null
                            overflowMap = m
                        }
                map[MetadataString(name)] = parsed.value
            }
        }
        fieldCount++
    }
}

private fun kvPairToMetadataMap(
    key: MetadataValue,
    value: MetadataValue,
): MetadataMap =
    MetadataMap().apply {
        this[MetadataString("k")] = key
        this[MetadataString("v")] = value
    }

private fun deserializeMetadata(
    parser: JsonParser,
    context: DeserializationContext,
    rootExpectedType: Class<out MetadataValue>,
): MetadataValue {
    val startToken = parser.currentToken() ?: parser.nextToken()
    when (rootExpectedType) {
        MetadataMap::class.java -> {
            if (startToken != JsonToken.START_OBJECT) {
                return context.reportInputMismatch(MetadataMap::class.java, "Expected object for MetadataMap")
            }
        }

        MetadataList::class.java -> {
            if (startToken != JsonToken.START_ARRAY && startToken != JsonToken.START_OBJECT) {
                return context.reportInputMismatch(
                    MetadataList::class.java,
                    "Expected array or list wrapper for MetadataList",
                )
            }
        }

        else -> {
            when (startToken) {
                JsonToken.VALUE_NUMBER_INT -> return MetadataInteger(parser.bigIntegerValue)
                JsonToken.VALUE_STRING -> return MetadataString(parser.text)
                JsonToken.START_ARRAY, JsonToken.START_OBJECT -> Unit
                else -> return context.reportInputMismatch(MetadataValue::class.java, "Unsupported metadata token: $startToken")
            }
        }
    }

    val stack = ArrayDeque<ReadFrame>()
    if (startToken == JsonToken.START_ARRAY) {
        stack.addLast(ArrayReadFrame())
    } else {
        stack.addLast(ObjectReadFrame(isRoot = true, rootExpectedType = rootExpectedType))
    }

    while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is ArrayReadFrame -> {
                when (val token = parser.nextToken()) {
                    JsonToken.END_ARRAY -> {
                        stack.removeLast()
                        val listValue =
                            if (frame.kvEntries != null && stack.lastOrNull() is ObjectReadFrame &&
                                (stack.last() as ObjectReadFrame).pendingFieldName == "map" &&
                                (stack.last() as ObjectReadFrame).fieldCount == 0
                            ) {
                                // Defer materializing MetadataMap list elements unless the parent turns out not to be a single-field "map" wrapper.
                                MetadataList()
                            } else {
                                frame.toMetadataList()
                            }
                        val completed =
                            ParsedMetadata(
                                value = listValue,
                                rawKind = RawJsonKind.ARRAY,
                                detailedMapEntries = frame.kvEntries,
                            )
                        if (stack.isEmpty()) {
                            return frame.toMetadataList()
                        }
                        deliverToParent(stack.last(), completed)
                    }

                    JsonToken.VALUE_NUMBER_INT -> {
                        frame.addElement(ParsedMetadata(MetadataInteger(parser.bigIntegerValue), RawJsonKind.INT))
                    }

                    JsonToken.VALUE_STRING -> {
                        frame.addElement(ParsedMetadata(MetadataString(parser.text), RawJsonKind.STRING))
                    }

                    JsonToken.START_ARRAY -> {
                        stack.addLast(ArrayReadFrame())
                    }

                    JsonToken.START_OBJECT -> {
                        stack.addLast(ObjectReadFrame(isRoot = false, rootExpectedType = MetadataValue::class.java))
                    }

                    else -> {
                        return context.reportInputMismatch(MetadataValue::class.java, "Unsupported metadata value: $token")
                    }
                }
            }

            is ObjectReadFrame -> {
                when (val token = parser.nextToken()) {
                    JsonToken.END_OBJECT -> {
                        stack.removeLast()
                        val completed = finishObjectFrame(frame, stack.lastOrNull(), context)
                        if (stack.isEmpty()) {
                            return completed.value
                        }
                        deliverToParent(stack.last(), completed)
                    }

                    JsonToken.FIELD_NAME -> {
                        val fieldName = parser.currentName()
                        val valueToken =
                            parser.nextToken()
                                ?: return context.reportInputMismatch(
                                    frame.rootExpectedType,
                                    "Unexpected end of metadata value",
                                )
                        when (valueToken) {
                            JsonToken.VALUE_NUMBER_INT -> {
                                frame.addField(
                                    fieldName,
                                    ParsedMetadata(MetadataInteger(parser.bigIntegerValue), RawJsonKind.INT),
                                )
                            }

                            JsonToken.VALUE_STRING -> {
                                frame.addField(
                                    fieldName,
                                    ParsedMetadata(MetadataString(parser.text), RawJsonKind.STRING),
                                )
                            }

                            JsonToken.START_ARRAY -> {
                                frame.pendingFieldName = fieldName
                                stack.addLast(ArrayReadFrame())
                            }

                            JsonToken.START_OBJECT -> {
                                frame.pendingFieldName = fieldName
                                stack.addLast(ObjectReadFrame(isRoot = false, rootExpectedType = MetadataValue::class.java))
                            }

                            else -> {
                                return context.reportInputMismatch(
                                    MetadataValue::class.java,
                                    "Unsupported metadata value: $valueToken",
                                )
                            }
                        }
                    }

                    else -> {
                        return context.reportInputMismatch(
                            frame.rootExpectedType,
                            "Unexpected token in metadata object: $token",
                        )
                    }
                }
            }
        }
    }
    return context.reportInputMismatch(rootExpectedType, "Unexpected end of metadata stream")
}

private fun deliverToParent(
    parent: ReadFrame,
    completed: ParsedMetadata,
) {
    when (parent) {
        is ArrayReadFrame -> {
            parent.addElement(completed)
        }

        is ObjectReadFrame -> {
            val fieldName = parent.pendingFieldName!!
            parent.pendingFieldName = null
            parent.addField(fieldName, completed)
        }
    }
}

private fun finishObjectFrame(
    frame: ObjectReadFrame,
    parent: ReadFrame?,
    context: DeserializationContext,
): ParsedMetadata {
    if (frame.isRoot && frame.rootExpectedType == MetadataList::class.java) {
        if (frame.fieldCount == 1 && frame.firstKey == "list" && frame.firstValue!!.rawKind == RawJsonKind.ARRAY) {
            return ParsedMetadata(frame.firstValue!!.value, RawJsonKind.DETAILED_WRAPPER)
        }
        return context.reportInputMismatch(
            MetadataList::class.java,
            "Expected array or list wrapper for MetadataList",
        )
    }

    if (frame.fieldCount == 0) {
        return ParsedMetadata(MetadataMap(), RawJsonKind.OBJECT)
    }

    if (frame.fieldCount == 1) {
        val key = frame.firstKey!!
        val value = frame.firstValue!!
        if (frame.isRoot && frame.rootExpectedType == MetadataMap::class.java) {
            if (key == "map" && value.rawKind == RawJsonKind.ARRAY && value.detailedMapEntries != null) {
                val map = MetadataMap()
                for ((entryKey, entryValue) in value.detailedMapEntries) {
                    map[entryKey] = entryValue
                }
                return ParsedMetadata(map, RawJsonKind.DETAILED_WRAPPER)
            }
            val mapValue =
                if (key == "map" && value.rawKind == RawJsonKind.ARRAY && value.detailedMapEntries != null) {
                    val materialized = ArrayList<MetadataValue>(value.detailedMapEntries.size)
                    for ((k, v) in value.detailedMapEntries) {
                        materialized.add(kvPairToMetadataMap(k, v))
                    }
                    MetadataList(materialized)
                } else {
                    value.value
                }
            return ParsedMetadata(
                MetadataMap().apply { this[MetadataString(key)] = mapValue },
                RawJsonKind.OBJECT,
            )
        }
        when (key) {
            "int" -> {
                if (value.rawKind == RawJsonKind.INT) {
                    return ParsedMetadata(value.value, RawJsonKind.DETAILED_WRAPPER)
                }
            }

            "string" -> {
                if (value.rawKind == RawJsonKind.STRING) {
                    return ParsedMetadata(value.value, RawJsonKind.DETAILED_WRAPPER)
                }
            }

            "bytes" -> {
                if (value.rawKind == RawJsonKind.STRING) {
                    val text = (value.value as MetadataString).string
                    if (isHexBytes(text)) {
                        return ParsedMetadata(MetadataBytes(text), RawJsonKind.DETAILED_WRAPPER)
                    }
                }
            }

            "list" -> {
                if (value.rawKind == RawJsonKind.ARRAY) {
                    return ParsedMetadata(value.value, RawJsonKind.DETAILED_WRAPPER)
                }
            }

            "map" -> {
                if (value.rawKind == RawJsonKind.ARRAY && value.detailedMapEntries != null) {
                    val map = MetadataMap()
                    for ((entryKey, entryValue) in value.detailedMapEntries) {
                        map[entryKey] = entryValue
                    }
                    return ParsedMetadata(map, RawJsonKind.DETAILED_WRAPPER)
                }
            }
        }
        return ParsedMetadata(
            MetadataMap().apply { this[MetadataString(key)] = value.value },
            RawJsonKind.OBJECT,
        )
    }

    if (frame.fieldCount == 2) {
        val k1 = frame.firstKey!!
        val v1 = frame.firstValue!!
        val k2 = frame.secondKey!!
        val v2 = frame.secondValue!!
        val kvPair =
            when {
                k1 == "k" && k2 == "v" -> v1.value to v2.value
                k1 == "v" && k2 == "k" -> v2.value to v1.value
                else -> null
            }
        if (kvPair != null && parent is ArrayReadFrame && parent.kvEntries != null) {
            return ParsedMetadata(
                value = MetadataMap(),
                rawKind = RawJsonKind.OBJECT,
                kvEntry = kvPair,
            )
        }
        val map =
            MetadataMap().apply {
                this[MetadataString(k1)] = v1.value
                this[MetadataString(k2)] = v2.value
            }
        return ParsedMetadata(map, RawJsonKind.OBJECT, kvEntry = kvPair)
    }

    return ParsedMetadata(frame.overflowMap!!, RawJsonKind.OBJECT)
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
    serializers: SerializerProvider,
) {
    val stack = ArrayDeque<WriteFrame>()
    val ancestors = Collections.newSetFromMap(IdentityHashMap<MetadataValue, Boolean>())
    writeScalarOrPushContainer(root, generator, serializers, stack, ancestors)
    outer@ while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is WriteListFrame -> {
                while (frame.iterator.hasNext()) {
                    val item = frame.iterator.next()
                    if (writeScalarOrPushContainer(item, generator, serializers, stack, ancestors)) {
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
                    if (writeScalarOrPushContainer(pendingValue, generator, serializers, stack, ancestors)) {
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
                    if (writeScalarOrPushContainer(entryKey, generator, serializers, stack, ancestors)) {
                        frame.pendingValue = entryValue
                        continue@outer
                    }
                    generator.writeFieldName("v")
                    if (writeScalarOrPushContainer(entryValue, generator, serializers, stack, ancestors)) {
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
    serializers: SerializerProvider,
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
            DeepJsonNodeSerializer().serialize(value.value, generator, serializers)
            false
        }
    }
