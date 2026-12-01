package io.newm.kogmios.protocols.model.serializers

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import io.newm.kogmios.protocols.model.result.TxResult

internal class TxResultSerializer : JsonSerializer<TxResult>() {
    override fun serialize(
        value: TxResult,
        generator: JsonGenerator,
        serializers: SerializerProvider,
    ) {
        generator.writeStartObject()
        when {
            value.transaction != null -> serializers.defaultSerializeField("transaction", value.transaction, generator)
            value.transactionId != null -> serializers.defaultSerializeField("transaction", value.transactionId, generator)
            else -> generator.writeNullField("transaction")
        }
        generator.writeEndObject()
    }
}
