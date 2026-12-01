package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonInclude
import java.util.UUID

/**
 * Request the Next transaction from the mempool snapshot
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class MsgNextTransaction(
    override val method: String = METHOD_NAME,
    val params: Fields? = Fields(),
    override val id: String = "$method: ${UUID.randomUUID()}",
) : JsonRpcRequest() {
    companion object {
        const val METHOD_NAME = "nextTransaction"
    }
}

@JsonInclude(JsonInclude.Include.NON_NULL)
data class Fields(
    val fields: String? = "all",
)
