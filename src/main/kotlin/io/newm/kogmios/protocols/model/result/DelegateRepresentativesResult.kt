package io.newm.kogmios.protocols.model.result

import io.newm.kogmios.protocols.model.DelegateRepresentativeSummary

class DelegateRepresentativesResult :
    ArrayList<DelegateRepresentativeSummary>(),
    OgmiosResult {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DelegateRepresentativesResult) return false
        return super.equals(other)
    }

    override fun hashCode(): Int = super.hashCode()
}
