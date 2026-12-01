package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ParamsDelegateRepresentatives(
    val keys: List<String>? = null,
    val scripts: List<String>? = null,
) : Params()
