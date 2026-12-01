package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonProperty

import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import io.newm.kogmios.serializers.DeepJsonNodeSerializer

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "language")
sealed interface Script

@JsonTypeName("native")
data class ScriptNative(
    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
    val json: JsonNode,
    val cbor: String? = null,
) : Script {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScriptNative) return false
        if (cbor != other.cbor) return false
        return jsonNodesEqual(json, other.json)
    }

    override fun hashCode(): Int = 31 * jsonNodeHashCode(json) + (cbor?.hashCode() ?: 0)

    override fun toString(): String = "ScriptNative(json=<omitted>, cbor=$cbor)"
}

private sealed interface JsonHashFrame

private class ObjectHashFrame(
    val iterator: Iterator<Map.Entry<String, JsonNode>>,
    var hash: Int = 0,
    var pendingKeyHash: Int = 0,
    var awaitingValue: Boolean = false,
) : JsonHashFrame

private class ArrayHashFrame(
    val node: ArrayNode,
    var index: Int = 0,
    var hash: Int = 1,
    var awaitingElement: Boolean = false,
) : JsonHashFrame

private fun jsonNodesEqual(
    leftRoot: JsonNode,
    rightRoot: JsonNode,
): Boolean {
    if (leftRoot === rightRoot) return true
    if (leftRoot !is ObjectNode && leftRoot !is ArrayNode) {
        return leftRoot == rightRoot
    }
    val stack = ArrayDeque<JsonNode>()
    stack.addLast(leftRoot)
    stack.addLast(rightRoot)
    while (stack.isNotEmpty()) {
        val right = stack.removeLast()
        val left = stack.removeLast()
        if (left === right) continue
        when (left) {
            is ObjectNode -> {
                if (right !is ObjectNode || left.size() != right.size()) return false
                for ((key, leftValue) in left.properties()) {
                    val rightValue = right.get(key) ?: return false
                    if (leftValue === rightValue) continue
                    if (leftValue is ObjectNode || leftValue is ArrayNode) {
                        stack.addLast(leftValue)
                        stack.addLast(rightValue)
                    } else if (leftValue != rightValue) {
                        return false
                    }
                }
            }

            is ArrayNode -> {
                if (right !is ArrayNode || left.size() != right.size()) return false
                for (index in 0 until left.size()) {
                    val leftValue = left.get(index)
                    val rightValue = right.get(index)
                    if (leftValue === rightValue) continue
                    if (leftValue is ObjectNode || leftValue is ArrayNode) {
                        stack.addLast(leftValue)
                        stack.addLast(rightValue)
                    } else if (leftValue != rightValue) {
                        return false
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

private fun jsonNodeHashCode(root: JsonNode): Int {
    if (root !is ObjectNode && root !is ArrayNode) {
        return root.hashCode()
    }
    val stack = ArrayDeque<JsonHashFrame>()
    when (root) {
        is ObjectNode -> stack.addLast(ObjectHashFrame(root.properties().iterator()))
        is ArrayNode -> stack.addLast(ArrayHashFrame(root))
    }
    var completedChildHash = 0
    outer@ while (stack.isNotEmpty()) {
        when (val frame = stack.last()) {
            is ObjectHashFrame -> {
                if (frame.awaitingValue) {
                    frame.hash += frame.pendingKeyHash xor completedChildHash
                    frame.awaitingValue = false
                }
                while (frame.iterator.hasNext()) {
                    val (key, value) = frame.iterator.next()
                    val keyHash = key.hashCode()
                    when (value) {
                        is ObjectNode -> {
                            frame.pendingKeyHash = keyHash
                            frame.awaitingValue = true
                            stack.addLast(ObjectHashFrame(value.properties().iterator()))
                            continue@outer
                        }

                        is ArrayNode -> {
                            frame.pendingKeyHash = keyHash
                            frame.awaitingValue = true
                            stack.addLast(ArrayHashFrame(value))
                            continue@outer
                        }

                        else -> {
                            frame.hash += keyHash xor value.hashCode()
                        }
                    }
                }
                completedChildHash = frame.hash
                stack.removeLast()
            }

            is ArrayHashFrame -> {
                if (frame.awaitingElement) {
                    frame.hash = 31 * frame.hash + completedChildHash
                    frame.awaitingElement = false
                }
                while (frame.index < frame.node.size()) {
                    val element = frame.node.get(frame.index++)
                    when (element) {
                        is ObjectNode -> {
                            frame.awaitingElement = true
                            stack.addLast(ObjectHashFrame(element.properties().iterator()))
                            continue@outer
                        }

                        is ArrayNode -> {
                            frame.awaitingElement = true
                            stack.addLast(ArrayHashFrame(element))
                            continue@outer
                        }

                        else -> {
                            frame.hash = 31 * frame.hash + element.hashCode()
                        }
                    }
                }
                completedChildHash = frame.hash
                stack.removeLast()
            }
        }
    }
    return completedChildHash
}

@JsonTypeName("plutus:v1")
data class ScriptPlutusV1(
    @param:JsonProperty(value = "cbor", required = true)
    @get:JsonProperty("cbor")
    val cbor: String,
) : Script

@JsonTypeName("plutus:v2")
data class ScriptPlutusV2(
    @param:JsonProperty(value = "cbor", required = true)
    @get:JsonProperty("cbor")
    val cbor: String,
) : Script

@JsonTypeName("plutus:v3")
data class ScriptPlutusV3(
    @param:JsonProperty(value = "cbor", required = true)
    @get:JsonProperty("cbor")
    val cbor: String,
) : Script
