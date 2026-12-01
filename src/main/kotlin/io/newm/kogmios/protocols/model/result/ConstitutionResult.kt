package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonProperty
import io.newm.kogmios.protocols.model.AnchorMetadata
import io.newm.kogmios.protocols.model.GuardrailsHash

data class ConstitutionResult(
    @param:JsonProperty(value = "guardrails", required = true)
    @get:JsonProperty("guardrails")
    val guardrails: GuardrailsHash?,
    @param:JsonProperty(value = "metadata", required = true)
    @get:JsonProperty("metadata")
    val metadata: AnchorMetadata,
) : OgmiosResult
