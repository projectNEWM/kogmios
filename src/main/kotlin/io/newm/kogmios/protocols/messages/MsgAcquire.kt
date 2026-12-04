package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty

import io.newm.kogmios.protocols.model.PointOrOrigin

import java.util.UUID

/**
 * Acquire an explicit ledger state point (or origin) for the Local State Query miniprotocol.
 */

data class MsgAcquire(
    override val method: String = METHOD_NAME,
    @param:JsonProperty(value = "params", required = true)
    @get:JsonProperty("params")
    val params: PointOrOrigin,
    override val id: String = "$METHOD_NAME: ${UUID.randomUUID()}",
) : JsonRpcRequest() {
    companion object {
        const val METHOD_NAME = "acquireLedgerState"
    }
}
