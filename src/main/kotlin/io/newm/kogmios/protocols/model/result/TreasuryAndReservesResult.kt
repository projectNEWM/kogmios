package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonProperty
import io.newm.kogmios.protocols.model.Ada

data class TreasuryAndReservesResult(
    @param:JsonProperty(value = "treasury", required = true)
    @get:JsonProperty("treasury")
    val treasury: Ada,
    @param:JsonProperty(value = "reserves", required = true)
    @get:JsonProperty("reserves")
    val reserves: Ada,
) : OgmiosResult
