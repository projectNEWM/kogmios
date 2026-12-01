package io.newm.kogmios.protocols.model

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.annotation.JsonTypeName

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
sealed interface DelegateRepresentativeSummary {
    val stake: Ada
    val delegators: List<CredentialDelegator>
}

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonTypeName("registered")
data class RegisteredDelegateRepresentativeSummary(
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    val id: String,
    @param:JsonProperty(value = "from", required = true)
    @get:JsonProperty("from")
    val from: String,
    @param:JsonProperty(value = "mandate", required = true)
    @get:JsonProperty("mandate")
    val mandate: Mandate,
    val metadata: AnchorMetadata? = null,
    @param:JsonProperty(value = "deposit", required = true)
    @get:JsonProperty("deposit")
    val deposit: Ada,
    @param:JsonProperty(value = "stake", required = true)
    @get:JsonProperty("stake")
    override val stake: Ada,
    @param:JsonProperty(value = "delegators", required = true)
    @get:JsonProperty("delegators")
    override val delegators: List<CredentialDelegator>,
) : DelegateRepresentativeSummary

@JsonTypeName("noConfidence")
data class NoConfidenceDelegateRepresentativeSummary(
    @param:JsonProperty(value = "stake", required = true)
    @get:JsonProperty("stake")
    override val stake: Ada,
    @param:JsonProperty(value = "delegators", required = true)
    @get:JsonProperty("delegators")
    override val delegators: List<CredentialDelegator>,
) : DelegateRepresentativeSummary

@JsonTypeName("abstain")
data class AbstainDelegateRepresentativeSummary(
    @param:JsonProperty(value = "stake", required = true)
    @get:JsonProperty("stake")
    override val stake: Ada,
    @param:JsonProperty(value = "delegators", required = true)
    @get:JsonProperty("delegators")
    override val delegators: List<CredentialDelegator>,
) : DelegateRepresentativeSummary

data class CredentialDelegator(
    @param:JsonProperty(value = "credential", required = true)
    @get:JsonProperty("credential")
    val credential: String,
    @param:JsonProperty(value = "from", required = true)
    @get:JsonProperty("from")
    val from: String,
)
