package io.newm.kogmios.protocols.model.serializers

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.deser.std.StdDeserializer
import io.newm.kogmios.protocols.Const
import io.newm.kogmios.protocols.model.result.LedgerTipOrigin
import io.newm.kogmios.protocols.model.result.LedgerTipPoint
import io.newm.kogmios.protocols.model.result.LedgerTipResult

internal class LedgerTipResultDeserializer : StdDeserializer<LedgerTipResult>(LedgerTipResult::class.java) {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext,
    ): LedgerTipResult {
        val node: JsonNode = context.readTree(parser)
        return when {
            node.isObject -> {
                context.readTreeAsValue(node, LedgerTipPoint::class.java)
            }

            node.isTextual && node.textValue() == Const.ORIGIN -> {
                LedgerTipOrigin(node.textValue())
            }

            else -> {
                context.reportInputMismatch(
                    LedgerTipResult::class.java,
                    "Expected point object or '${Const.ORIGIN}' for LedgerTipResult",
                )
            }
        }
    }
}
