package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName

@JsonTypeName("-32602")
data class EvaluateTransactionDeserializationErrorFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: EvaluateTransactionDeserializationError,
) : Fault

@JsonInclude(JsonInclude.Include.NON_NULL)
data class EvaluateTransactionDeserializationError(
    @param:JsonProperty("shelley")
    @get:JsonProperty("shelley")
    val shelley: String? = null,
    @param:JsonProperty("allegra")
    @get:JsonProperty("allegra")
    val allegra: String? = null,
    @param:JsonProperty("mary")
    @get:JsonProperty("mary")
    val mary: String? = null,
    @param:JsonProperty("alonzo")
    @get:JsonProperty("alonzo")
    val alonzo: String? = null,
    @param:JsonProperty("babbage")
    @get:JsonProperty("babbage")
    val babbage: String? = null,
    @param:JsonProperty("conway")
    @get:JsonProperty("conway")
    val conway: String? = null,
    @param:JsonProperty("dijkstra")
    @get:JsonProperty("dijkstra")
    val dijkstra: String? = null,
) : FaultData
