package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ParamsRewardAccountSummaries(
    val keys: List<String>? = null,
    val scripts: List<String>? = null,
) : Params()
