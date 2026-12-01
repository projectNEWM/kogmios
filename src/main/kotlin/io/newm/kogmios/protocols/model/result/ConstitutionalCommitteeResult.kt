package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonProperty
import io.newm.kogmios.protocols.model.ConstitutionalCommitteeMember
import org.apache.commons.numbers.fraction.BigFraction

data class ConstitutionalCommitteeResult(
    @param:JsonProperty(value = "members", required = true)
    @get:JsonProperty("members")
    val members: List<ConstitutionalCommitteeMember>,
    @param:JsonProperty(value = "quorum", required = true)
    @get:JsonProperty("quorum")
    val quorum: BigFraction?,
) : OgmiosResult
