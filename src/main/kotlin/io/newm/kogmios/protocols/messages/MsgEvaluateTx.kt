package io.newm.kogmios.protocols.messages

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import io.newm.kogmios.protocols.model.result.UtxoResultItem
import java.util.UUID

/**
 * Evaluate the costs for a transaction
 */
data class MsgEvaluateTx(
    override val method: String = METHOD_EVALUATE_TX,
    @param:JsonProperty(value = "params", required = true)
    @get:JsonProperty("params")
    val params: EvaluateTxParams,
    override val id: String = "$method: ${UUID.randomUUID()}",
) : JsonRpcRequest() {
    constructor(
        method: String = METHOD_EVALUATE_TX,
        params: SubmitOrEvalTx,
        id: String = "$method: ${UUID.randomUUID()}",
    ) : this(
        method = method,
        params = EvaluateTxParams(transaction = params.transaction),
        id = id,
    )

    companion object {
        const val METHOD_EVALUATE_TX = "evaluateTransaction"
    }
}

@JsonInclude(JsonInclude.Include.NON_NULL)
data class EvaluateTxParams(
    @param:JsonProperty(value = "transaction", required = true)
    @get:JsonProperty("transaction")
    val transaction: Cbor,
    val additionalUtxo: List<UtxoResultItem>? = null,
)
