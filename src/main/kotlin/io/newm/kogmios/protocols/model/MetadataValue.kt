package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import io.newm.kogmios.serializers.DeepJsonNodeSerializer
import java.math.BigInteger

sealed interface MetadataValue

class MetadataMap(
    private val delegate: MutableMap<MetadataValue, MetadataValue> = mutableMapOf(),
) : MetadataValue,
    MutableMap<MetadataValue, MetadataValue> by delegate {
    override fun equals(other: Any?): Boolean = this === other || (other is MetadataMap && delegate == other.delegate)

    override fun hashCode(): Int = delegate.hashCode()

    override fun toString(): String = "MetadataMap(${entries.joinToString { "{${it.key}:${it.value}}" }})"
}

class MetadataList(
    private val delegate: MutableList<MetadataValue> = mutableListOf(),
) : MetadataValue,
    MutableList<MetadataValue> by delegate {
    override fun equals(other: Any?): Boolean = this === other || (other is MetadataList && delegate == other.delegate)

    override fun hashCode(): Int = delegate.hashCode()

    override fun toString(): String = "MetadataList([${joinToString()}])"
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
) : MetadataValue
