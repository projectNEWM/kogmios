package io.newm.kogmios.protocols.model.serializers

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.deser.std.StdDeserializer
import io.newm.kogmios.protocols.model.Transaction
import io.newm.kogmios.protocols.model.Tx
import io.newm.kogmios.protocols.model.result.TxResult

internal class TxResultDeserializer : StdDeserializer<TxResult>(TxResult::class.java) {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext,
    ): TxResult {
        val node: JsonNode = context.readTree(parser)
        if (!node.isObject || !node.has("transaction")) {
            return context.reportInputMismatch(
                TxResult::class.java,
                "Expected object with 'transaction' property for TxResult",
            )
        }
        val txNode = node.get("transaction")
        return when {
            txNode.isNull -> {
                TxResult(transaction = null, transactionId = null)
            }

            txNode.isObject && txNode.size() == 1 && txNode.has("id") -> {
                val txId = context.readTreeAsValue(txNode, Transaction::class.java)
                TxResult(transaction = null, transactionId = txId)
            }

            else -> {
                val tx = context.readTreeAsValue(txNode, Tx::class.java)
                TxResult(transaction = tx, transactionId = Transaction(tx.id))
            }
        }
    }
}
