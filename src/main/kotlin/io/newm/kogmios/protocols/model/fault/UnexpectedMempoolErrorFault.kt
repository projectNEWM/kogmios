package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName

/**
 * A transaction was rejected due to custom rules that prevented it from entering the mempool.
 */
@JsonTypeName("3997")
data class UnexpectedMempoolErrorFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: UnexpectedMempoolErrorFaultData,
) : Fault

data class UnexpectedMempoolErrorFaultData(
    @param:JsonProperty(value = "error", required = true)
    @get:JsonProperty("error")
    val error: String,
) : FaultData
