package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import io.newm.kogmios.protocols.model.result.OperationalCertificatesResult
import io.newm.kogmios.serializers.JsonRpcIdDeserializer

@JsonTypeName(MsgQuery.METHOD_QUERY_LEDGER_STATE_OPERATIONAL_CERTIFICATES)
data class MsgQueryOperationalCertificatesResponse(
    @param:JsonProperty(value = "result", required = true)
    @get:JsonProperty("result")
    override val result: OperationalCertificatesResult,
    @param:JsonProperty("id")
    @param:JsonDeserialize(using = JsonRpcIdDeserializer::class)
    @get:JsonProperty("id")
    override val id: String? = null,
) : JsonRpcSuccessResponse()
