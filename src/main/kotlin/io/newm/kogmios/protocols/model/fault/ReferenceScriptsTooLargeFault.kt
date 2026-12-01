package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.BytesSize

/**
 * The compound size of all reference scripts exceeds the maximum size allowed by the protocol.
 */
@JsonTypeName("3166")
data class ReferenceScriptsTooLargeFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: ReferenceScriptsTooLargeFaultData,
) : Fault

data class ReferenceScriptsTooLargeFaultData(
    @param:JsonProperty(value = "measuredReferenceScriptsSize", required = true)
    @get:JsonProperty("measuredReferenceScriptsSize")
    val measuredReferenceScriptsSize: BytesSize,
    @param:JsonProperty(value = "maximumReferenceScriptsSize", required = true)
    @get:JsonProperty("maximumReferenceScriptsSize")
    val maximumReferenceScriptsSize: BytesSize,
) : FaultData
