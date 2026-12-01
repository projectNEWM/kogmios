package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.annotation.JsonTypeName

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ConstitutionalCommitteeMember(
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    val id: String,
    @param:JsonProperty(value = "from", required = true)
    @get:JsonProperty("from")
    val from: String,
    @param:JsonProperty(value = "status", required = true)
    @get:JsonProperty("status")
    val status: String,
    @param:JsonProperty(value = "delegate", required = true)
    @get:JsonProperty("delegate")
    val delegate: ConstitutionalCommitteeDelegate,
    val mandate: Mandate? = null,
    val next: ConstitutionalCommitteeMemberNext? = null,
)

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "change")
sealed interface ConstitutionalCommitteeMemberNext

@JsonTypeName("toBeEnacted")
data object ConstitutionalCommitteeMemberNextToBeEnacted : ConstitutionalCommitteeMemberNext

@JsonTypeName("toBeRemoved")
data object ConstitutionalCommitteeMemberNextToBeRemoved : ConstitutionalCommitteeMemberNext

@JsonTypeName("expiring")
data object ConstitutionalCommitteeMemberNextExpiring : ConstitutionalCommitteeMemberNext

@JsonTypeName("adjustingMandate")
data class ConstitutionalCommitteeMemberNextAdjustingMandate(
    @param:JsonProperty(value = "mandate", required = true)
    @get:JsonProperty("mandate")
    val mandate: Mandate,
) : ConstitutionalCommitteeMemberNext
