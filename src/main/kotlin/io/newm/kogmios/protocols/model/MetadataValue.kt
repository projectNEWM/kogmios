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

class MetadataMap(
    private val delegate: MutableMap<MetadataValue, MetadataValue> = mutableMapOf(),
) : MetadataValue,
    MutableMap<MetadataValue, MetadataValue> by delegate {
    override fun equals(other: Any?): Boolean = this === other || (other is MetadataMap && metadataValuesEqual(this, other))

    override fun hashCode(): Int = metadataValueHashCode(this)

    override fun toString(): String = formatMetadataValue(this)
}

class MetadataList(
    private val delegate: MutableList<MetadataValue> = mutableListOf(),
) : MetadataValue,
    MutableList<MetadataValue> by delegate {
    override fun equals(other: Any?): Boolean = this === other || (other is MetadataList && metadataValuesEqual(this, other))

    override fun hashCode(): Int = metadataValueHashCode(this)

    override fun toString(): String = formatMetadataValue(this)
}

private sealed interface MetadataHashFrame

private class ListHashFrame(
    val list: MetadataList,
    val iterator: Iterator<MetadataValue>,
    var hash: Int = 1,
) : MetadataHashFrame

private class MapHashFrame(
    val map: MetadataMap,
    val iterator: Iterator<Map.Entry<MetadataValue, MetadataValue>>,
    var hash: Int = 0,
    var pendingValue: MetadataValue? = null,
    var pendingKeyHash: Int = 0,
    var awaitingKey: Boolean = false,
    var awaitingValue: Boolean = false,
) : MetadataHashFrame

private fun metadataValueHashCode(root: MetadataValue): Int {
    val stack = ArrayDeque<MetadataHashFrame>()
    val ancestors = Collections.newSetFromMap(IdentityHashMap<MetadataValue, Boolean>())
    val initial = hashScalarOrPushContainer(root, stack, ancestors)
    if (initial != null) {
        return initial
    }
    var completedHash = 0
    var hasCompletedChild = false
    outer@ while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is ListHashFrame -> {
                if (hasCompletedChild) {
                    frame.hash = 31 * frame.hash + completedHash
                    hasCompletedChild = false
                }
                while (frame.iterator.hasNext()) {
                    val itemHash = hashScalarOrPushContainer(frame.iterator.next(), stack, ancestors)
                    if (itemHash == null) {
                        continue@outer
                    }
                    frame.hash = 31 * frame.hash + itemHash
                }
                ancestors.remove(frame.list)
                stack.removeLast()
                completedHash = frame.hash
                hasCompletedChild = true
            }

            is MapHashFrame -> {
                if (hasCompletedChild) {
                    hasCompletedChild = false
                    if (frame.awaitingKey) {
                        frame.awaitingKey = false
                        frame.pendingKeyHash = completedHash
                        val entryValue = frame.pendingValue!!
                        frame.pendingValue = null
                        val valueHash = hashScalarOrPushContainer(entryValue, stack, ancestors)
                        if (valueHash == null) {
                            frame.awaitingValue = true
                            continue@outer
                        }
                        frame.hash += frame.pendingKeyHash xor valueHash
                    } else if (frame.awaitingValue) {
                        frame.awaitingValue = false
                        frame.hash += frame.pendingKeyHash xor completedHash
                    }
                }
                while (frame.iterator.hasNext()) {
                    val (entryKey, entryValue) = frame.iterator.next()
                    val keyHash = hashScalarOrPushContainer(entryKey, stack, ancestors)
                    if (keyHash == null) {
                        frame.pendingValue = entryValue
                        frame.awaitingKey = true
                        continue@outer
                    }
                    val valueHash = hashScalarOrPushContainer(entryValue, stack, ancestors)
                    if (valueHash == null) {
                        frame.pendingKeyHash = keyHash
                        frame.awaitingValue = true
                        continue@outer
                    }
                    frame.hash += keyHash xor valueHash
                }
                ancestors.remove(frame.map)
                stack.removeLast()
                completedHash = frame.hash
                hasCompletedChild = true
            }
        }
    }
    return completedHash
}

private fun hashScalarOrPushContainer(
    value: MetadataValue,
    stack: ArrayDeque<MetadataHashFrame>,
    ancestors: MutableSet<MetadataValue>,
): Int? =
    when (value) {
        is MetadataList -> {
            if (!ancestors.add(value)) {
                0
            } else if (value.isEmpty()) {
                ancestors.remove(value)
                1
            } else {
                stack.addLast(ListHashFrame(value, value.iterator()))
                null
            }
        }

        is MetadataMap -> {
            if (!ancestors.add(value)) {
                0
            } else if (value.isEmpty()) {
                ancestors.remove(value)
                0
            } else {
                stack.addLast(MapHashFrame(value, value.entries.iterator()))
                null
            }
        }

        is MetadataJson -> {
            jsonNodeHashCode(value.value)
        }

        is MetadataString,
        is MetadataInteger,
        is MetadataBytes,
        -> {
            value.hashCode()
        }
    }

private fun metadataValuesEqual(
    leftRoot: MetadataValue,
    rightRoot: MetadataValue,
): Boolean {
    val stack = ArrayDeque<MetadataValue>()
    stack.addLast(leftRoot)
    stack.addLast(rightRoot)
    while (stack.isNotEmpty()) {
        val right = stack.removeLast()
        val left = stack.removeLast()
        if (left === right) {
            continue
        }
        when {
            left is MetadataList && right is MetadataList -> {
                if (left.size != right.size) {
                    return false
                }
                for (index in 0 until left.size) {
                    stack.addLast(left[index])
                    stack.addLast(right[index])
                }
            }

            left is MetadataMap && right is MetadataMap -> {
                if (left.size != right.size) {
                    return false
                }
                if (left.isEmpty()) {
                    continue
                }
                if (left.size == 1) {
                    val leftEntry = left.entries.first()
                    val rightEntry = right.entries.first()
                    stack.addLast(leftEntry.value)
                    stack.addLast(rightEntry.value)
                    stack.addLast(leftEntry.key)
                    stack.addLast(rightEntry.key)
                } else {
                    val leftContainerEntries = mutableListOf<Map.Entry<MetadataValue, MetadataValue>>()
                    for (entry in left.entries) {
                        val leftKey = entry.key
                        if (leftKey is MetadataMap || leftKey is MetadataList) {
                            leftContainerEntries.add(entry)
                        } else {
                            val rightValue = right[leftKey] ?: return false
                            stack.addLast(entry.value)
                            stack.addLast(rightValue)
                        }
                    }
                    if (leftContainerEntries.isNotEmpty()) {
                        val rightContainerEntries =
                            right.entries.filter { it.key is MetadataMap || it.key is MetadataList }
                        if (leftContainerEntries.size != rightContainerEntries.size) {
                            return false
                        }
                        val rightByHash =
                            mutableMapOf<Int, MutableList<Map.Entry<MetadataValue, MetadataValue>>>()
                        for (rightEntry in rightContainerEntries) {
                            rightByHash
                                .getOrPut(metadataValueHashCode(rightEntry.key)) { mutableListOf() }
                                .add(rightEntry)
                        }
                        for (leftEntry in leftContainerEntries) {
                            val bucket = rightByHash[metadataValueHashCode(leftEntry.key)] ?: return false
                            if (bucket.isEmpty()) {
                                return false
                            }
                            if (bucket.size == 1) {
                                val rightEntry = bucket.removeAt(0)
                                stack.addLast(leftEntry.value)
                                stack.addLast(rightEntry.value)
                                stack.addLast(leftEntry.key)
                                stack.addLast(rightEntry.key)
                            } else {
                                val matchIndex =
                                    bucket.indexOfFirst { metadataValuesEqual(leftEntry.key, it.key) }
                                if (matchIndex < 0) {
                                    return false
                                }
                                val rightEntry = bucket.removeAt(matchIndex)
                                stack.addLast(leftEntry.value)
                                stack.addLast(rightEntry.value)
                            }
                        }
                    }
                }
            }

            left is MetadataJson && right is MetadataJson -> {
                if (!jsonNodesEqual(left.value, right.value)) {
                    return false
                }
            }

            left is MetadataString && right is MetadataString -> {
                if (left.string != right.string) {
                    return false
                }
            }

            left is MetadataInteger && right is MetadataInteger -> {
                if (left.int != right.int) {
                    return false
                }
            }

            left is MetadataBytes && right is MetadataBytes -> {
                if (left.bytes != right.bytes) {
                    return false
                }
            }

            else -> {
                return false
            }
        }
    }
    return true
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
