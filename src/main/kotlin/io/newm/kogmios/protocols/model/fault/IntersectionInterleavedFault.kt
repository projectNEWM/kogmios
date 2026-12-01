package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName

/**
 * Fault returned by Ogmios (code 1001) when `findIntersection` is interleaved with pending `nextBlock` requests.
 */
@JsonTypeName("1001")
data class IntersectionInterleavedFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    override val data: FaultData? = null,
) : Fault
