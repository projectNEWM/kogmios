package io.newm.kogmios.serializers

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.StreamWriteConstraints
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import java.io.StringWriter

internal class DeepJsonNodeSerializer : JsonSerializer<JsonNode>() {
    override fun serialize(
        value: JsonNode,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        value.traverse(generator.codec).use { parser ->
            if (parser.nextToken() != null) {
                generator.copyCurrentStructure(parser)
            }
        }
    }
}

private val unboundedWriteFactory: JsonFactory =
    JsonFactory
        .builder()
        .streamWriteConstraints(StreamWriteConstraints.builder().maxNestingDepth(Int.MAX_VALUE).build())
        .build()

internal fun jsonNodeToString(root: JsonNode): String {
    val writer = StringWriter()
    unboundedWriteFactory.createGenerator(writer).use { generator ->
        root.traverse(OgmiosJson.mapper).use { parser ->
            if (parser.nextToken() != null) {
                generator.copyCurrentStructure(parser)
            }
        }
    }
    return writer.toString()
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

internal fun jsonNodesEqual(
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

internal fun jsonNodeHashCode(root: JsonNode): Int {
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
