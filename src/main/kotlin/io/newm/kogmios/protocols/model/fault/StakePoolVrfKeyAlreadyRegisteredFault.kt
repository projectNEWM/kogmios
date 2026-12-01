package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName

/**
 * Stake pool can (no longer) re-use an already used VRF key.
 */
@JsonTypeName("3170")
data class StakePoolVrfKeyAlreadyRegisteredFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: StakePoolVrfKeyAlreadyRegisteredFaultData,
) : Fault

data class StakePoolVrfKeyAlreadyRegisteredFaultData(
    @param:JsonProperty(value = "poolId", required = true)
    @get:JsonProperty("poolId")
    val poolId: String,
    @param:JsonProperty(value = "alreadyRegisteredVrfKey", required = true)
    @get:JsonProperty("alreadyRegisteredVrfKey")
    val alreadyRegisteredVrfKey: String,
) : FaultData
