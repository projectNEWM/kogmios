package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ParamsProjectedRewards(
    val stake: List<AdaRewardsInput>? = null,
    val scripts: List<String>? = null,
    val keys: List<String>? = null,
) : Params()
