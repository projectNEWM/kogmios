package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import io.newm.kogmios.serializers.DeepJsonNodeSerializer
import io.newm.kogmios.serializers.jsonNodeHashCode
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
}

private sealed interface HashFrame

private class HashListFrame(
    val list: MetadataList,
    val iterator: Iterator<MetadataValue>,
    var hash: Int = 1,
    var awaitingElement: Boolean = false,
) : HashFrame

private class HashMapFrame(
    val map: MetadataMap,
    val iterator: Iterator<Map.Entry<MetadataValue, MetadataValue>>,
    var hash: Int = 0,
    var pendingKeyHash: Int = 0,
    var pendingValue: MetadataValue? = null,
    var awaitingKey: Boolean = false,
    var awaitingValue: Boolean = false,
) : HashFrame

private fun metadataValueHashCode(root: MetadataValue): Int {
    if (root !is MetadataList && root !is MetadataMap) {
        return root.hashCode()
    }
    val stack = ArrayDeque<HashFrame>()
    val ancestors = Collections.newSetFromMap(IdentityHashMap<MetadataValue, Boolean>())
    pushHashContainer(root, stack, ancestors)
    var completedHash = 0
    outer@ while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is HashListFrame -> {
                if (frame.awaitingElement) {
                    frame.hash = 31 * frame.hash + completedHash
                    frame.awaitingElement = false
                }
                while (frame.iterator.hasNext()) {
                    val element = frame.iterator.next()
                    if (element is MetadataList || element is MetadataMap) {
                        if (ancestors.contains(element)) {
                            frame.hash = 31 * frame.hash
                        } else {
                            frame.awaitingElement = true
                            pushHashContainer(element, stack, ancestors)
                            continue@outer
                        }
                    } else {
                        frame.hash = 31 * frame.hash + element.hashCode()
                    }
                }
                completedHash = frame.hash
                ancestors.remove(frame.list)
                stack.removeLast()
            }

            is HashMapFrame -> {
                if (frame.awaitingKey) {
                    frame.pendingKeyHash = completedHash
                    frame.awaitingKey = false
                    val value = frame.pendingValue!!
                    frame.pendingValue = null
                    if (value is MetadataList || value is MetadataMap) {
                        if (ancestors.contains(value)) {
                            frame.hash += frame.pendingKeyHash
                        } else {
                            frame.awaitingValue = true
                            pushHashContainer(value, stack, ancestors)
                            continue@outer
                        }
                    } else {
                        frame.hash += frame.pendingKeyHash xor value.hashCode()
                    }
                } else if (frame.awaitingValue) {
                    frame.hash += frame.pendingKeyHash xor completedHash
                    frame.awaitingValue = false
                }
                while (frame.iterator.hasNext()) {
                    val (entryKey, entryValue) = frame.iterator.next()
                    if (entryKey is MetadataList || entryKey is MetadataMap) {
                        if (ancestors.contains(entryKey)) {
                            frame.pendingKeyHash = 0
                            if (entryValue is MetadataList || entryValue is MetadataMap) {
                                if (!ancestors.contains(entryValue)) {
                                    frame.awaitingValue = true
                                    pushHashContainer(entryValue, stack, ancestors)
                                    continue@outer
                                }
                            } else {
                                frame.hash += entryValue.hashCode()
                            }
                        } else {
                            frame.pendingValue = entryValue
                            frame.awaitingKey = true
                            pushHashContainer(entryKey, stack, ancestors)
                            continue@outer
                        }
                    } else {
                        val keyHash = entryKey.hashCode()
                        if (entryValue is MetadataList || entryValue is MetadataMap) {
                            if (ancestors.contains(entryValue)) {
                                frame.hash += keyHash
                            } else {
                                frame.pendingKeyHash = keyHash
                                frame.awaitingValue = true
                                pushHashContainer(entryValue, stack, ancestors)
                                continue@outer
                            }
                        } else {
                            frame.hash += keyHash xor entryValue.hashCode()
                        }
                    }
                }
                completedHash = frame.hash
                ancestors.remove(frame.map)
                stack.removeLast()
            }
        }
    }
    return completedHash
}

private fun pushHashContainer(
    container: MetadataValue,
    stack: ArrayDeque<HashFrame>,
    ancestors: MutableSet<MetadataValue>,
) {
    ancestors.add(container)
    when (container) {
        is MetadataList -> stack.addLast(HashListFrame(container, container.iterator()))
        is MetadataMap -> stack.addLast(HashMapFrame(container, container.entries.iterator()))
        else -> error("Expected container metadata value")
    }
}

private fun metadataValuesEqual(
    leftRoot: MetadataValue,
    rightRoot: MetadataValue,
): Boolean {
    if (leftRoot === rightRoot) return true
    if (leftRoot !is MetadataList && leftRoot !is MetadataMap) {
        return leftRoot == rightRoot
    }
    val stack = ArrayDeque<MetadataValue>()
    stack.addLast(leftRoot)
    stack.addLast(rightRoot)
    while (stack.isNotEmpty()) {
        val right = stack.removeLast()
        val left = stack.removeLast()
        if (left === right) continue
        when (left) {
            is MetadataList -> {
                if (right !is MetadataList || left.size != right.size) return false
                for (index in 0 until left.size) {
                    val leftItem = left[index]
                    val rightItem = right[index]
                    if (leftItem === rightItem) continue
                    if (leftItem is MetadataList || leftItem is MetadataMap) {
                        stack.addLast(leftItem)
                        stack.addLast(rightItem)
                    } else if (leftItem != rightItem) {
                        return false
                    }
                }
            }

            is MetadataMap -> {
                if (right !is MetadataMap || left.size != right.size) return false
                if (left.isEmpty()) continue
                if (left.size == 1) {
                    val leftEntry = left.entries.first()
                    val rightEntry = right.entries.first()
                    if (leftEntry.value !== rightEntry.value) {
                        if (leftEntry.value is MetadataList || leftEntry.value is MetadataMap) {
                            stack.addLast(leftEntry.value)
                            stack.addLast(rightEntry.value)
                        } else if (leftEntry.value != rightEntry.value) {
                            return false
                        }
                    }
                    if (leftEntry.key !== rightEntry.key) {
                        if (leftEntry.key is MetadataList || leftEntry.key is MetadataMap) {
                            stack.addLast(leftEntry.key)
                            stack.addLast(rightEntry.key)
                        } else if (leftEntry.key != rightEntry.key) {
                            return false
                        }
                    }
                    continue
                }
                var rightContainerBuckets: MutableMap<Int, MutableList<Map.Entry<MetadataValue, MetadataValue>>>? = null
                for ((leftKey, leftValue) in left.entries) {
                    if (leftKey is MetadataList || leftKey is MetadataMap) {
                        val buckets =
                            rightContainerBuckets
                                ?: buildMap<Int, MutableList<Map.Entry<MetadataValue, MetadataValue>>> {
                                    for (rightEntry in right.entries) {
                                        if (rightEntry.key is MetadataList || rightEntry.key is MetadataMap) {
                                            getOrPut(metadataValueHashCode(rightEntry.key)) { mutableListOf() }
                                                .add(rightEntry)
                                        }
                                    }
                                }.toMutableMap().also { rightContainerBuckets = it }
                        val candidates = buckets[metadataValueHashCode(leftKey)] ?: return false
                        if (candidates.size == 1) {
                            val matched = candidates.removeAt(0)
                            stack.addLast(leftKey)
                            stack.addLast(matched.key)
                            if (leftValue !== matched.value) {
                                if (leftValue is MetadataList || leftValue is MetadataMap) {
                                    stack.addLast(leftValue)
                                    stack.addLast(matched.value)
                                } else if (leftValue != matched.value) {
                                    return false
                                }
                            }
                        } else {
                            val matchIndex =
                                candidates.indexOfFirst { metadataValuesEqual(leftKey, it.key) }
                            if (matchIndex < 0) return false
                            val matched = candidates.removeAt(matchIndex)
                            if (leftValue !== matched.value) {
                                if (leftValue is MetadataList || leftValue is MetadataMap) {
                                    stack.addLast(leftValue)
                                    stack.addLast(matched.value)
                                } else if (leftValue != matched.value) {
                                    return false
                                }
                            }
                        }
                    } else {
                        if (!right.containsKey(leftKey)) return false
                        val rightValue = right[leftKey] ?: return false
                        if (leftValue === rightValue) continue
                        if (leftValue is MetadataList || leftValue is MetadataMap) {
                            stack.addLast(leftValue)
                            stack.addLast(rightValue)
                        } else if (leftValue != rightValue) {
                            return false
                        }
                    }
                }
            }

            else -> {
                if (left != right) return false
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
            } else {
                builder.append("MetadataList([")
                if (value.isEmpty()) {
                    builder.append("])")
                    ancestors.remove(value)
                    false
                } else {
                    stack.addLast(FormatListFrame(value, value.iterator()))
                    true
                }
            }
        }

        is MetadataMap -> {
            if (!ancestors.add(value)) {
                builder.append("MetadataMap({...})")
                false
            } else {
                builder.append("MetadataMap(")
                if (value.isEmpty()) {
                    builder.append(")")
                    ancestors.remove(value)
                    false
                } else {
                    stack.addLast(FormatMapFrame(value, value.entries.iterator()))
                    true
                }
            }
        }

        is MetadataInteger,
        is MetadataString,
        is MetadataBytes,
        is MetadataJson,
        -> {
            builder.append(value.toString())
            false
        }
    }
