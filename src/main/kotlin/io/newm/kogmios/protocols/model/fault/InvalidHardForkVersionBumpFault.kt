package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.Version

/**
 * The new proposed version for a hard-fork isn't a valid version bump.
 */
@JsonTypeName("3162")
data class InvalidHardForkVersionBumpFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: InvalidHardForkVersionBumpFaultData,
) : Fault

data class InvalidHardForkVersionBumpFaultData(
    @param:JsonProperty(value = "proposedVersion", required = true)
    @get:JsonProperty("proposedVersion")
    val proposedVersion: Version,
    @param:JsonProperty(value = "currentVersion", required = true)
    @get:JsonProperty("currentVersion")
    val currentVersion: Version,
) : FaultData
