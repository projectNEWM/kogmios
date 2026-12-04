package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import io.newm.kogmios.serializers.DeepJsonNodeSerializer
import io.newm.kogmios.serializers.jsonNodeHashCode
import io.newm.kogmios.serializers.jsonNodeToString
import io.newm.kogmios.serializers.jsonNodesEqual
import java.math.BigInteger
import java.util.Collections
import java.util.IdentityHashMap

sealed interface MetadataValue

class MetadataMap :
    MetadataValue,
    MutableMap<MetadataValue, MetadataValue> by mutableMapOf() {
    override fun equals(other: Any?): Boolean = this === other || other is MetadataMap

    override fun hashCode(): Int = javaClass.hashCode()

    override fun toString(): String = formatMetadataValue(this)
}

class MetadataList :
    MetadataValue,
    MutableList<MetadataValue> by mutableListOf() {
    override fun equals(other: Any?): Boolean = this === other || other is MetadataList

    override fun hashCode(): Int = javaClass.hashCode()

    override fun toString(): String = formatMetadataValue(this)
}

private sealed interface FormatFrame

private class FormatListFrame(
    val list: MetadataList,
    val iterator: Iterator<MetadataValue>,
    var first: Boolean = true,
) : FormatFrame

private class FormatMapFrame(
    val map: MetadataMap,
    val iterator: Iterator<Map.Entry<MetadataValue, MetadataValue>>,
    var first: Boolean = true,
    var pendingValue: MetadataValue? = null,
    var closeEntryAfterChild: Boolean = false,
) : FormatFrame

private fun formatMetadataValue(root: MetadataValue): String {
    val builder = StringBuilder()
    val stack = ArrayDeque<FormatFrame>()
    val ancestors = Collections.newSetFromMap(IdentityHashMap<MetadataValue, Boolean>())
    appendScalarOrPushContainer(root, builder, stack, ancestors)
    outer@ while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is FormatListFrame -> {
                while (frame.iterator.hasNext()) {
                    if (!frame.first) {
                        builder.append(", ")
                    }
                    frame.first = false
                    val item = frame.iterator.next()
                    if (appendScalarOrPushContainer(item, builder, stack, ancestors)) {
                        continue@outer
                    }
                }
                builder.append("])")
                ancestors.remove(frame.list)
                stack.removeLast()
            }

            is FormatMapFrame -> {
                val pendingValue = frame.pendingValue
                if (pendingValue != null) {
                    frame.pendingValue = null
                    builder.append(":")
                    if (appendScalarOrPushContainer(pendingValue, builder, stack, ancestors)) {
                        frame.closeEntryAfterChild = true
                        continue@outer
                    }
                    builder.append("}")
                } else if (frame.closeEntryAfterChild) {
                    frame.closeEntryAfterChild = false
                    builder.append("}")
                }
                while (frame.iterator.hasNext()) {
                    if (!frame.first) {
                        builder.append(", ")
                    }
                    frame.first = false
                    val (entryKey, entryValue) = frame.iterator.next()
                    builder.append("{")
                    if (appendScalarOrPushContainer(entryKey, builder, stack, ancestors)) {
                        frame.pendingValue = entryValue
                        continue@outer
                    }
                    builder.append(":")
                    if (appendScalarOrPushContainer(entryValue, builder, stack, ancestors)) {
                        frame.closeEntryAfterChild = true
                        continue@outer
                    }
                    builder.append("}")
                }
                builder.append(")")
                ancestors.remove(frame.map)
                stack.removeLast()
            }
        }
    }
    return builder.toString()
}

private fun appendScalarOrPushContainer(
    value: MetadataValue,
    builder: StringBuilder,
    stack: ArrayDeque<FormatFrame>,
    ancestors: MutableSet<MetadataValue>,
): Boolean =
    when (value) {
        is MetadataList -> {
            if (!ancestors.add(value)) {
                builder.append("MetadataList([...])")
                false
            } else if (value.isEmpty()) {
                builder.append("MetadataList([])")
                ancestors.remove(value)
                false
            } else {
                builder.append("MetadataList([")
                stack.addLast(FormatListFrame(value, value.iterator()))
                true
            }
        }

        is MetadataMap -> {
            if (!ancestors.add(value)) {
                builder.append("MetadataMap({...})")
                false
            } else if (value.isEmpty()) {
                builder.append("MetadataMap()")
                ancestors.remove(value)
                false
            } else {
                builder.append("MetadataMap(")
                stack.addLast(FormatMapFrame(value, value.entries.iterator()))
                true
            }
        }

        is MetadataString,
        is MetadataInteger,
        is MetadataBytes,
        is MetadataJson,
        -> {
            builder.append(value.toString())
            false
        }
    }

data class MetadataString(
    @param:JsonProperty(value = "string", required = true)
    @get:JsonProperty("string")
    val string: String,
) : MetadataValue

data class MetadataInteger(
    @param:JsonProperty(value = "int", required = true)
    @get:JsonProperty("int")
    val int: BigInteger,
) : MetadataValue

data class MetadataBytes(
    @param:JsonProperty(value = "bytes", required = true)
    @get:JsonProperty("bytes")
    val bytes: String,
) : MetadataValue

data class MetadataJson(
    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
    val value: JsonNode,
) : MetadataValue {
    override fun equals(other: Any?): Boolean = this === other || (other is MetadataJson && jsonNodesEqual(value, other.value))

    override fun hashCode(): Int = jsonNodeHashCode(value)

    override fun toString(): String = "MetadataJson(value=${jsonNodeToString(value)})"
}
