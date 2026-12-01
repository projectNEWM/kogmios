package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonProperty

data class NoncesResult(
    @param:JsonProperty(value = "epochNonce", required = true)
    @get:JsonProperty("epochNonce")
    val epochNonce: String,
    @param:JsonProperty(value = "candidateNonce", required = true)
    @get:JsonProperty("candidateNonce")
    val candidateNonce: String,
    @param:JsonProperty(value = "evolvingNonce", required = true)
    @get:JsonProperty("evolvingNonce")
    val evolvingNonce: String,
    @param:JsonProperty(value = "lastEpochLastAncestor", required = true)
    @get:JsonProperty("lastEpochLastAncestor")
    val lastEpochLastAncestor: String,
) : OgmiosResult
