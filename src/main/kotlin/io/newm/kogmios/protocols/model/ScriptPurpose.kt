package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.annotation.JsonTypeName

@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "purpose",
    visible = true,
)
@JsonSubTypes(
    JsonSubTypes.Type(value = ScriptPurposeSpend::class, name = "spend"),
    JsonSubTypes.Type(value = ScriptPurposeMint::class, name = "mint"),
    JsonSubTypes.Type(value = ScriptPurposePublish::class, name = "publish"),
    JsonSubTypes.Type(value = ScriptPurposeWithdraw::class, name = "withdraw"),
    JsonSubTypes.Type(value = ScriptPurposePropose::class, name = "propose"),
    JsonSubTypes.Type(value = ScriptPurposeVote::class, name = "vote"),
    JsonSubTypes.Type(value = ScriptPurposeGuard::class, name = "guard"),
)
sealed interface ScriptPurpose

@JsonTypeName("spend")
data class ScriptPurposeSpend(
    @param:JsonProperty(value = "purpose", required = true)
    @get:JsonProperty("purpose")
    val purpose: String,
    @param:JsonProperty(value = "outputReference", required = true)
    @get:JsonProperty("outputReference")
    val outputReference: UtxoOutputReference,
) : ScriptPurpose

@JsonTypeName("mint")
data class ScriptPurposeMint(
    @param:JsonProperty(value = "purpose", required = true)
    @get:JsonProperty("purpose")
    val purpose: String,
    @param:JsonProperty(value = "policy", required = true)
    @get:JsonProperty("policy")
    val policy: String,
) : ScriptPurpose

@JsonTypeName("publish")
data class ScriptPurposePublish(
    @param:JsonProperty(value = "purpose", required = true)
    @get:JsonProperty("purpose")
    val purpose: String,
    @param:JsonProperty(value = "certificate", required = true)
    @get:JsonProperty("certificate")
    val certificate: Certificate,
) : ScriptPurpose

@JsonTypeName("withdraw")
data class ScriptPurposeWithdraw(
    @param:JsonProperty(value = "purpose", required = true)
    @get:JsonProperty("purpose")
    val purpose: String,
    @param:JsonProperty(value = "rewardAccount", required = true)
    @get:JsonProperty("rewardAccount")
    val rewardAccount: String,
) : ScriptPurpose

@JsonTypeName("propose")
data class ScriptPurposePropose(
    @param:JsonProperty(value = "purpose", required = true)
    @get:JsonProperty("purpose")
    val purpose: String,
    @param:JsonProperty(value = "proposal", required = true)
    @get:JsonProperty("proposal")
    val proposal: GovernanceProposal,
) : ScriptPurpose

@JsonTypeName("vote")
data class ScriptPurposeVote(
    @param:JsonProperty(value = "purpose", required = true)
    @get:JsonProperty("purpose")
    val purpose: String,
    @param:JsonProperty(value = "issuer", required = true)
    @get:JsonProperty("issuer")
    val issuer: GovernanceVoter,
) : ScriptPurpose

@JsonTypeName("guard")
data class ScriptPurposeGuard(
    @param:JsonProperty(value = "purpose", required = true)
    @get:JsonProperty("purpose")
    val purpose: String,
    @param:JsonProperty(value = "script", required = true)
    @get:JsonProperty("script")
    val script: String,
) : ScriptPurpose
