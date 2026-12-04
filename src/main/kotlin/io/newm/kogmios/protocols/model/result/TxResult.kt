package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import com.fasterxml.jackson.databind.deser.std.StdDeserializer
import io.newm.kogmios.protocols.messages.MsgNextTransaction
import io.newm.kogmios.protocols.model.Transaction
import io.newm.kogmios.protocols.model.Tx
import io.newm.kogmios.serializers.GeneratedUnionSupport

@JsonTypeName(MsgNextTransaction.METHOD_NAME)
@JsonDeserialize(using = TxResultDeserializer::class)
@JsonSerialize(using = TxResultSerializer::class)
data class TxResult(
    val transaction: Tx? = null,
    val transactionId: String? = transaction?.id,
) : OgmiosResult

internal class TxResultDeserializer : StdDeserializer<TxResult>(TxResult::class.java) {
    private val allowedFields = setOf("transaction")

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): TxResult {
        val node = context.readTree(parser)
        GeneratedUnionSupport.requireObject(node, context, TxResult::class.java)
        GeneratedUnionSupport.assertOnlyKnownFields(node, context, TxResult::class.java, allowedFields)
        if (!node.has("transaction")) {
            return context.reportInputMismatch(
                TxResult::class.java,
                "Missing required property 'transaction' for TxResult",
            )
        }
        val txNode = node.get("transaction")
        if (txNode == null || txNode.isNull) {
            return TxResult(transaction = null, transactionId = null)
        }
        return if (txNode.isObject && txNode.size() == 1 && txNode.has("id") && !txNode.has("spends")) {
            val idOnly = context.readTreeAsValue(txNode, Transaction::class.java)
            TxResult(transaction = null, transactionId = idOnly.id)
        } else {
            val fullTx = context.readTreeAsValue(txNode, Tx::class.java)
            TxResult(transaction = fullTx, transactionId = fullTx.id)
        }
    }
}

internal class TxResultSerializer : JsonSerializer<TxResult>() {
    override fun serialize(
        value: TxResult,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        generator.writeStartObject()
        when {
            value.transaction != null -> {
                generator.writeObjectField("transaction", value.transaction)
            }

            value.transactionId != null -> {
                generator.writeObjectFieldStart("transaction")
                generator.writeStringField("id", value.transactionId)
                generator.writeEndObject()
            }

            else -> {
                generator.writeNullField("transaction")
            }
        }
        generator.writeEndObject()
    }
}
