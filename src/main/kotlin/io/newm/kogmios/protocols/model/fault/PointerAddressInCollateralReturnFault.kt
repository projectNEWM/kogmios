package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.UtxoOutput

/**
 * The collateral return output contains a pointer address, which is not permitted in the Dijkstra era.
 */
@JsonTypeName("3169")
data class PointerAddressInCollateralReturnFault(
    @param:JsonProperty(value = "code", required = true)
    @get:JsonProperty("code")
    override val code: Long,
    @param:JsonProperty(value = "message", required = true)
    @get:JsonProperty("message")
    override val message: String,
    @param:JsonProperty(value = "data", required = true)
    @get:JsonProperty("data")
    override val data: PointerAddressInCollateralReturnFaultData,
) : Fault

data class PointerAddressInCollateralReturnFaultData(
    @param:JsonProperty(value = "output", required = true)
    @get:JsonProperty("output")
    val output: UtxoOutput,
) : FaultData
