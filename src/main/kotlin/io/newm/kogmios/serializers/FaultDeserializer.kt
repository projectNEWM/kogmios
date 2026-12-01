package io.newm.kogmios.serializers

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.deser.std.StdDeserializer
import com.fasterxml.jackson.databind.exc.MismatchedInputException
import com.fasterxml.jackson.databind.jsontype.TypeDeserializer
import io.newm.kogmios.protocols.model.fault.EvaluateTransactionDeserializationErrorFault
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.protocols.model.fault.UnknownFault

internal class FaultDeserializer : StdDeserializer<Fault>(Fault::class.java) {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): Fault {
        val node = context.readTree(parser)
        if (!node.isObject) {
            throw MismatchedInputException.from(
                parser,
                Fault::class.java,
                "Expected JSON object for Fault, got ${node.nodeType}",
            )
        }
        val codeNode =
            node.get("code")
                ?: throw MismatchedInputException.from(
                    parser,
                    Fault::class.java,
                    "Missing required 'code' property on Fault",
                )
        val code =
            when {
                codeNode.isIntegralNumber -> {
                    codeNode.longValue()
                }

                codeNode.isTextual -> {
                    codeNode.asText().toLongOrNull()
                        ?: throw MismatchedInputException.from(
                            parser,
                            Fault::class.java,
                            "Invalid Fault 'code' value: ${codeNode.asText()}",
                        )
                }

                else -> {
                    throw MismatchedInputException.from(
                        parser,
                        Fault::class.java,
                        "Expected integer for Fault 'code', got ${codeNode.nodeType}",
                    )
                }
            }

        val targetClass: Class<out Fault> =
            when {
                code == Fault.CODE_INVALID_PARAMS_OR_DESERIALIZATION -> {
                    if (isTransactionDeserializationMap(node.get("data"))) {
                        EvaluateTransactionDeserializationErrorFault::class.java
                    } else {
                        UnknownFault::class.java
                    }
                }

                else -> {
                    Fault.faultClassForCode(code) ?: UnknownFault::class.java
                }
            }

        return context.readTreeAsValue(node, targetClass)
    }

    override fun deserializeWithType(
        parser: JsonParser,
        context: DeserializationContext,
        typeDeserializer: TypeDeserializer
    ): Fault = deserialize(parser, context)

    companion object {
        private val DESERIALIZATION_ERA_KEYS =
            setOf(
                "shelley",
                "allegra",
                "mary",
                "alonzo",
                "babbage",
                "conway",
                "dijkstra",
            )

        internal fun isTransactionDeserializationMap(dataNode: JsonNode?): Boolean {
            if (dataNode == null || !dataNode.isObject || dataNode.isEmpty) {
                return false
            }
            for (property in dataNode.properties()) {
                if (property.key !in DESERIALIZATION_ERA_KEYS || !property.value.isTextual) {
                    return false
                }
            }
            return true
        }
    }
}
