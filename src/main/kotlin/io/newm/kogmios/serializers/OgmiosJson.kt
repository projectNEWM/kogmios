package io.newm.kogmios.serializers

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonToken
import com.fasterxml.jackson.core.StreamReadConstraints
import com.fasterxml.jackson.core.StreamWriteConstraints
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import com.fasterxml.jackson.databind.deser.std.StdDeserializer
import com.fasterxml.jackson.databind.exc.MismatchedInputException
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.databind.module.SimpleModule
import com.fasterxml.jackson.databind.node.NullNode
import com.fasterxml.jackson.module.kotlin.KotlinFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import io.newm.kogmios.protocols.messages.JsonRpcEnvelope
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.JsonRpcResponse
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.model.MetadataJson
import io.newm.kogmios.protocols.model.MetadataList
import io.newm.kogmios.protocols.model.MetadataMap
import io.newm.kogmios.protocols.model.MetadataValue
import io.newm.kogmios.protocols.model.PointDetailOrOrigin
import io.newm.kogmios.protocols.model.PointOrOrigin
import io.newm.kogmios.protocols.model.UtxoOutputValue
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.protocols.model.result.LedgerTipResult
import io.newm.kogmios.protocols.model.result.LongResult
import io.newm.kogmios.protocols.model.serializers.LedgerTipResultDeserializer
import io.newm.kogmios.protocols.model.serializers.MetadataJsonSerializer
import io.newm.kogmios.protocols.model.serializers.MetadataListDeserializer
import io.newm.kogmios.protocols.model.serializers.MetadataListSerializer
import io.newm.kogmios.protocols.model.serializers.MetadataMapDeserializer
import io.newm.kogmios.protocols.model.serializers.MetadataMapSerializer
import io.newm.kogmios.protocols.model.serializers.MetadataValueDeserializer
import io.newm.kogmios.protocols.model.serializers.PointDetailOrOriginDeserializer
import io.newm.kogmios.protocols.model.serializers.PointOrOriginDeserializer
import io.newm.kogmios.protocols.model.serializers.UtxoOutputValueDeserializer
import io.newm.kogmios.protocols.model.serializers.UtxoOutputValueSerializer
import java.io.StringWriter
import kotlin.time.Instant
import org.apache.commons.numbers.fraction.BigFraction

internal object OgmiosJson {
    private val deepJsonNodeSerializer = DeepJsonNodeSerializer()

    private val module =
        SimpleModule().apply {
            addSerializer(BigFraction::class.java, BigFractionSerializer)
            addDeserializer(BigFraction::class.java, BigFractionDeserializer)
            addSerializer(Instant::class.java, InstantSerializer)
            addDeserializer(Instant::class.java, InstantDeserializer)
            addDeserializer(LongResult::class.java, LongResultDeserializer)
            addDeserializer(JsonRpcEnvelope::class.java, JsonRpcEnvelopeDeserializer)
            addDeserializer(JsonRpcResponse::class.java, JsonRpcResponseDeserializer())
            addDeserializer(PointDetailOrOrigin::class.java, PointDetailOrOriginDeserializer())
            addDeserializer(PointOrOrigin::class.java, PointOrOriginDeserializer())
            addDeserializer(LedgerTipResult::class.java, LedgerTipResultDeserializer())
            addSerializer(UtxoOutputValue::class.java, UtxoOutputValueSerializer())
            addDeserializer(UtxoOutputValue::class.java, UtxoOutputValueDeserializer())
            addDeserializer(MetadataValue::class.java, MetadataValueDeserializer())
            addSerializer(MetadataJson::class.java, MetadataJsonSerializer())
            addSerializer(MetadataMap::class.java, MetadataMapSerializer())
            addDeserializer(MetadataMap::class.java, MetadataMapDeserializer())
            addSerializer(MetadataList::class.java, MetadataListSerializer())
            addDeserializer(MetadataList::class.java, MetadataListDeserializer())
            registerGeneratedOgmiosCodecs()
        }

    val mapper =
        JsonMapper
            .builder(
                JsonFactory
                    .builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(16_384).build())
                    .streamWriteConstraints(StreamWriteConstraints.builder().maxNestingDepth(16_384).build())
                    .build(),
            ).addModule(module)
            .addModule(
                KotlinModule
                    .Builder()
                    .enable(KotlinFeature.StrictNullChecks)
                    .enable(KotlinFeature.SingletonSupport)
                    .enable(KotlinFeature.KotlinPropertyNameAsImplicitName)
                    .build(),
            ).disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build()

    val strictMapper: JsonMapper =
        mapper
            .rebuild()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()

    fun writeJsonNodeAsString(node: JsonNode): String =
        StringWriter().use { writer ->
            mapper.factory.createGenerator(writer).use { generator ->
                generator.codec = mapper
                deepJsonNodeSerializer.serialize(node, generator, mapper.serializerProviderInstance)
            }
            writer.toString()
        }

    /**
     * Stage 1: Decodes the outer JSON-RPC envelope (including optional/null/scalar/object `id`) without validating inner payloads.
     */
    fun decodeEnvelope(jsonString: String): JsonRpcEnvelope = mapper.readValue(jsonString, JsonRpcEnvelope::class.java)

    /**
     * Stage 2: Binds a decoded [JsonRpcEnvelope] to a typed [JsonRpcResponse], optionally supplying `expectedMethod`
     * from the client's pending request registry when the server omits `method` (strict RPC mode).
     */
    fun decodeResponse(
        envelope: JsonRpcEnvelope,
        expectedMethod: String? = null
    ): JsonRpcResponse {
        if (envelope.hasError) {
            val fault = mapper.treeToValue(envelope.error ?: NullNode.instance, Fault::class.java)
            return JsonRpcErrorResponse(
                error = fault,
                id = envelope.correlationId,
            )
        }
        if (envelope.hasResult) {
            val effectiveMethod = envelope.method ?: expectedMethod
            val objectNode =
                mapper.createObjectNode().apply {
                    envelope.jsonrpc?.let { put("jsonrpc", it) }
                    effectiveMethod?.let { put("method", it) }
                    replace("result", envelope.result ?: NullNode.instance)
                    if (envelope.hasId) {
                        replace("id", envelope.id ?: NullNode.instance)
                    }
                }
            return mapper.treeToValue(objectNode, JsonRpcSuccessResponse::class.java)
        }
        throw MismatchedInputException.from(
            null as JsonParser?,
            JsonRpcResponse::class.java,
            "JSON-RPC response envelope must contain either 'result' or 'error'",
        )
    }
}

private object JsonRpcEnvelopeDeserializer : StdDeserializer<JsonRpcEnvelope>(JsonRpcEnvelope::class.java) {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): JsonRpcEnvelope {
        val node = context.readTree(parser)
        if (!node.isObject) {
            throw MismatchedInputException.from(
                parser,
                JsonRpcEnvelope::class.java,
                "Expected JSON object for JSON-RPC envelope, got ${node.nodeType}",
            )
        }
        val jsonrpcNode = node.get("jsonrpc")
        if (jsonrpcNode != null && !jsonrpcNode.isNull && !jsonrpcNode.isTextual) {
            throw MismatchedInputException.from(
                parser,
                JsonRpcEnvelope::class.java,
                "Expected string for 'jsonrpc', got ${jsonrpcNode.nodeType}",
            )
        }
        val methodNode = node.get("method")
        if (methodNode != null && !methodNode.isNull && !methodNode.isTextual) {
            throw MismatchedInputException.from(
                parser,
                JsonRpcEnvelope::class.java,
                "Expected string for 'method', got ${methodNode.nodeType}",
            )
        }
        return JsonRpcEnvelope(
            jsonrpc = jsonrpcNode?.takeIf { it.isTextual }?.textValue(),
            method = methodNode?.takeIf { it.isTextual }?.textValue(),
            result = node.get("result"),
            error = node.get("error"),
            id = node.get("id"),
            hasResult = node.has("result"),
            hasError = node.has("error"),
            hasId = node.has("id"),
        )
    }
}

private object InstantSerializer : JsonSerializer<Instant>() {
    override fun serialize(
        value: Instant,
        generator: JsonGenerator,
        serializers: SerializerProvider
    ) {
        generator.writeString(value.toString())
    }
}

private object InstantDeserializer : StdDeserializer<Instant>(Instant::class.java) {
    private val fractionalDigitsBeyondNanos =
        Regex("""([Tt][0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{9})[0-9]+(?=[Zz+-])""")

    override fun getNullValue(context: DeserializationContext): Instant = context.reportInputMismatch(Instant::class.java, "Instant cannot be null")

    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): Instant {
        if (parser.currentToken != JsonToken.VALUE_STRING) {
            return context.reportInputMismatch(Instant::class.java, "Expected string timestamp")
        }
        val raw = parser.text
        val normalized = fractionalDigitsBeyondNanos.replaceFirst(raw, "$1")
        return try {
            Instant.parse(normalized)
        } catch (exception: IllegalArgumentException) {
            throw context.weirdStringException(raw, Instant::class.java, exception.message)
        }
    }
}

private object LongResultDeserializer : StdDeserializer<LongResult>(LongResult::class.java) {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext
    ): LongResult = LongResult(parser.longValue)
}
