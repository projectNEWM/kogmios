package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import io.newm.kogmios.serializers.UInt64LongDeserializer
import io.newm.kogmios.serializers.UInt64LongSerializer

data class Tip(
    @param:JsonProperty(value = "slot", required = true)
    @param:JsonDeserialize(using = UInt64LongDeserializer::class)
    @get:JsonProperty("slot")
    @get:JsonSerialize(using = UInt64LongSerializer::class)
    val slot: Long,
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    val id: String,
    @param:JsonProperty(value = "height", required = true)
    @param:JsonDeserialize(using = UInt64LongDeserializer::class)
    @get:JsonProperty("height")
    @get:JsonSerialize(using = UInt64LongSerializer::class)
    val height: Long,
)
