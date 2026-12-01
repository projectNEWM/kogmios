package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName

/**
 * The provided constitution guardrails hash doesn't match the expected one defined in the constitution.
 */
@JsonTypeName("3163")
data class ConstitutionGuardrailsHashMismatchFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: ConstitutionGuardrailsHashMismatchFaultData,
) : Fault

data class ConstitutionGuardrailsHashMismatchFaultData(
    @param:JsonProperty(value = "providedHash", required = true)
    @get:JsonProperty("providedHash")
    val providedHash: String?,
    @param:JsonProperty(value = "expectedHash", required = true)
    @get:JsonProperty("expectedHash")
    val expectedHash: String?,
) : FaultData
