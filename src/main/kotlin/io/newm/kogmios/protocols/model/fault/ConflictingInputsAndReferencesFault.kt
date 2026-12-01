package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.UtxoOutputReference

/**
 * Identical UTxO references were found in both the transaction inputs and references.
 */
@JsonTypeName("3164")
data class ConflictingInputsAndReferencesFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: ConflictingInputsAndReferencesFaultData,
) : Fault

data class ConflictingInputsAndReferencesFaultData(
    @param:JsonProperty(value = "conflictingReferences", required = true)
    @get:JsonProperty("conflictingReferences")
    val conflictingReferences: List<UtxoOutputReference>,
) : FaultData
