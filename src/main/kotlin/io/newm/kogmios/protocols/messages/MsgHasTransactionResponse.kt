package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.BooleanResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

/**
 * Response that comes back from Ogmios after a hasTransaction mempool message is sent.
 */

@JsonTypeName(MsgHasTransaction.METHOD_NAME)
data class MsgHasTransactionResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: BooleanResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
