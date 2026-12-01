package io.newm.kogmios.protocols.model.result

import io.newm.kogmios.protocols.model.GovernanceProposalState

class GovernanceProposalsResult :
    ArrayList<GovernanceProposalState>(),
    OgmiosResult {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GovernanceProposalsResult) return false
        return super.equals(other)
    }

    override fun hashCode(): Int = super.hashCode()
}
