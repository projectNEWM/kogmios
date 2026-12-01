package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ParamsGovernanceProposals(
    val proposals: List<GovernanceProposalReference>? = null,
) : Params()
