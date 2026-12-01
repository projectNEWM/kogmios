package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ParamsPoolParameters(
    val stakePools: List<StakePool>? = null,
    val includeStake: Boolean? = null,
) : Params()
