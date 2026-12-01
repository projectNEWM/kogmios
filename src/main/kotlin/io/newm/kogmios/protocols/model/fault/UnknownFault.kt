package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeInfo

/**
 * Fallback fault representation for generic JSON-RPC errors (-32700 to -32000) and unrecognized server fault codes.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NONE)
@JsonInclude(JsonInclude.Include.NON_NULL)
data class UnknownFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty("data")
    @get:JsonProperty("data")
    override val data: JsonFaultData? = null,
) : Fault
