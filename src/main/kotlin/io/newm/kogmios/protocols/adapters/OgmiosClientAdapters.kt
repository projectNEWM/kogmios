package io.newm.kogmios.protocols.adapters

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import io.newm.kogmios.StateQueryClient
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.JsonRpcResponse
import io.newm.kogmios.protocols.messages.MsgEvaluateTxResponse
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.messages.MsgNextTransactionResponse
import io.newm.kogmios.protocols.messages.MsgQueryGenesisConfigResponse
import io.newm.kogmios.protocols.messages.MsgQueryProtocolParametersResponse
import io.newm.kogmios.protocols.messages.MsgSubmitTxResponse
import io.newm.kogmios.protocols.messages.OgmiosWireEnvelope
import io.newm.kogmios.protocols.model.Block
import io.newm.kogmios.protocols.model.BlockBFT
import io.newm.kogmios.protocols.model.BlockEBB
import io.newm.kogmios.protocols.model.BlockPraos
import io.newm.kogmios.protocols.model.BytesSize
import io.newm.kogmios.protocols.model.CardanoEra
import io.newm.kogmios.protocols.model.CardanoNetwork
import io.newm.kogmios.protocols.model.CredentialOrigin
import io.newm.kogmios.protocols.model.DelegateRepresentativeRegistered
import io.newm.kogmios.protocols.model.GenesisEra
import io.newm.kogmios.protocols.model.InputSource
import io.newm.kogmios.protocols.model.PlutusLanguage
import io.newm.kogmios.protocols.model.RedeemerPurpose
import io.newm.kogmios.protocols.model.RewardAccountSummary
import io.newm.kogmios.protocols.model.Script
import io.newm.kogmios.protocols.model.ScriptNative
import io.newm.kogmios.protocols.model.ScriptPlutusV1
import io.newm.kogmios.protocols.model.ScriptPlutusV2
import io.newm.kogmios.protocols.model.ScriptPlutusV3
import io.newm.kogmios.protocols.model.ScriptPlutusV4
import io.newm.kogmios.protocols.model.ScriptUnknown
import io.newm.kogmios.protocols.model.SubTransaction
import io.newm.kogmios.protocols.model.TopLevelGuard
import io.newm.kogmios.protocols.model.Tx
import io.newm.kogmios.protocols.model.Validator
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.protocols.model.result.AlonzoGenesisConfigResult
import io.newm.kogmios.protocols.model.result.ByronGenesisConfigResult
import io.newm.kogmios.protocols.model.result.ConwayGenesisConfigResult
import io.newm.kogmios.protocols.model.result.DijkstraGenesisConfigResult
import io.newm.kogmios.protocols.model.result.EvaluateTxResult
import io.newm.kogmios.protocols.model.result.GenesisConfigResult
import io.newm.kogmios.protocols.model.result.NextBlockResult
import io.newm.kogmios.protocols.model.result.ProtocolParametersResult
import io.newm.kogmios.protocols.model.result.ShelleyGenesisConfigResult
import io.newm.kogmios.protocols.model.result.SubmitTxResult
import io.newm.kogmios.protocols.model.result.TxResult
import io.newm.kogmios.serializers.OgmiosJson
import java.math.BigInteger

/**
 * Idiomatic client adapters bridging generated Ogmios v7.0.0 wire structures and Kogmios domain responses
 * across state query, chain-sync, transaction submission/evaluation, and mempool APIs.
 */
object OgmiosClientAdapters {
    private val envelopeFields = setOf("jsonrpc", "method", "result", "error", "id")

    fun decodeWireEnvelope(
        json: String,
        strict: Boolean = false
    ): OgmiosWireEnvelope {
        val activeMapper = selectMapper(strict)
        val root = activeMapper.readTree(json)
        if (strict && root.isObject) {
            validateEnvelopeFields(activeMapper, root as ObjectNode)
        }
        return activeMapper.treeToValue(root, OgmiosWireEnvelope::class.java)
    }

    fun decodeNextBlockResponse(
        json: String,
        strict: Boolean = false
    ): JsonRpcResponse =
        decodeTypedRpcResponse(
            json = json,
            strict = strict,
            resultClass = NextBlockResult::class.java,
        ) { result, id -> MsgNextBlockResponse(result = result, id = id) }

    fun decodeProtocolParametersResponse(
        json: String,
        strict: Boolean = false
    ): JsonRpcResponse =
        decodeTypedRpcResponse(
            json = json,
            strict = strict,
            resultClass = ProtocolParametersResult::class.java,
        ) { result, id -> MsgQueryProtocolParametersResponse(result = result, id = id) }

    fun decodeGenesisConfigResponse(
        json: String,
        strict: Boolean = false
    ): JsonRpcResponse =
        decodeTypedRpcResponse(
            json = json,
            strict = strict,
            resultClass = GenesisConfigResult::class.java,
        ) { result, id -> MsgQueryGenesisConfigResponse(result = result, id = id) }

    fun decodeNextTransactionResponse(
        json: String,
        strict: Boolean = false
    ): JsonRpcResponse =
        decodeTypedRpcResponse(
            json = json,
            strict = strict,
            resultClass = TxResult::class.java,
        ) { result, id -> MsgNextTransactionResponse(result = result, id = id) }

    fun decodeEvaluateTransactionResponse(
        json: String,
        strict: Boolean = false
    ): JsonRpcResponse =
        decodeTypedRpcResponse(
            json = json,
            strict = strict,
            resultClass = EvaluateTxResult::class.java,
        ) { result, id -> MsgEvaluateTxResponse(result = result, id = id) }

    fun decodeSubmitTransactionResponse(
        json: String,
        strict: Boolean = false
    ): JsonRpcResponse =
        decodeTypedRpcResponse(
            json = json,
            strict = strict,
            resultClass = SubmitTxResult::class.java,
        ) { result, id -> MsgSubmitTxResponse(result = result, id = id) }

    private fun <R> decodeTypedRpcResponse(
        json: String,
        strict: Boolean,
        resultClass: Class<R>,
        wrap: (R, String) -> JsonRpcResponse
    ): JsonRpcResponse {
        val activeMapper = selectMapper(strict)
        val root = activeMapper.readTree(json)
        if (!root.isObject) {
            throw IllegalArgumentException("Expected JSON-RPC response object")
        }
        val objectNode = root as ObjectNode
        if (strict) {
            validateEnvelopeFields(activeMapper, objectNode)
        }
        val id = normalizeEnvelopeId(objectNode.get("id"))
        return if (objectNode.has("error") && !objectNode.get("error").isNull) {
            val fault = activeMapper.treeToValue(objectNode.get("error"), Fault::class.java)
            JsonRpcErrorResponse(error = fault, id = id)
        } else {
            val resultNode =
                objectNode.get("result")
                    ?: throw IllegalArgumentException("Missing 'result' field on JSON-RPC success response")
            val result = activeMapper.treeToValue(resultNode, resultClass)
            wrap(result, id)
        }
    }

    private fun selectMapper(strict: Boolean): JsonMapper =
        if (strict) {
            OgmiosJson.strictMapper
        } else {
            OgmiosJson.mapper
        }

    private fun validateEnvelopeFields(
        mapper: JsonMapper,
        node: ObjectNode
    ) {
        val names = node.fieldNames()
        while (names.hasNext()) {
            val field = names.next()
            if (field !in envelopeFields) {
                throw UnrecognizedPropertyException.from(
                    mapper.treeAsTokens(node),
                    OgmiosWireEnvelope::class.java,
                    field,
                    envelopeFields,
                )
            }
        }
    }

    internal fun normalizeEnvelopeId(idNode: JsonNode?): String =
        when {
            idNode == null || idNode.isNull -> ""
            idNode.isTextual -> idNode.textValue()
            else -> idNode.toString()
        }
}

val Block.cardanoEra: CardanoEra
    get() = CardanoEra.fromWireValue(era)

val Block.transactionsOrEmpty: List<Tx>
    get() =
        when (this) {
            is BlockPraos -> transactions
            is BlockBFT -> transactions
            is BlockEBB -> emptyList()
            else -> emptyList()
        }

val GenesisConfigResult.genesisEra: GenesisEra
    get() = GenesisEra.fromWireValue(era)

fun GenesisConfigResult.asByronOrNull(): ByronGenesisConfigResult? = this as? ByronGenesisConfigResult

fun GenesisConfigResult.asShelleyOrNull(): ShelleyGenesisConfigResult? = this as? ShelleyGenesisConfigResult

fun GenesisConfigResult.asAlonzoOrNull(): AlonzoGenesisConfigResult? = this as? AlonzoGenesisConfigResult

fun GenesisConfigResult.asConwayOrNull(): ConwayGenesisConfigResult? = this as? ConwayGenesisConfigResult

fun GenesisConfigResult.asDijkstraOrNull(): DijkstraGenesisConfigResult? = this as? DijkstraGenesisConfigResult

suspend fun StateQueryClient.dijkstraGenesisConfig(
    timeoutMs: Long = io.newm.kogmios.Client.DEFAULT_REQUEST_TIMEOUT_MS
): DijkstraGenesisConfigResult = genesisConfig(GenesisEra.DIJKSTRA, timeoutMs).result as DijkstraGenesisConfigResult

suspend fun StateQueryClient.conwayGenesisConfig(
    timeoutMs: Long = io.newm.kogmios.Client.DEFAULT_REQUEST_TIMEOUT_MS
): ConwayGenesisConfigResult = genesisConfig(GenesisEra.CONWAY, timeoutMs).result as ConwayGenesisConfigResult

val ProtocolParametersResult.plutusV4CostModel: List<BigInteger>?
    get() = plutusCostModels?.plutusV4

val ProtocolParametersResult.referenceScriptLimits: Pair<BytesSize?, BytesSize?>
    get() = maxReferenceScriptsSizePerTransaction to maxReferenceScriptsSizePerBlock

val Tx.nestedSubTransactions: List<SubTransaction>
    get() = subTransactions ?: emptyList()

val Script.languageName: String?
    get() =
        when (this) {
            is ScriptNative -> language
            is ScriptPlutusV1 -> language
            is ScriptPlutusV2 -> language
            is ScriptPlutusV3 -> language
            is ScriptPlutusV4 -> language
            is ScriptUnknown -> language
        }

val Script.plutusLanguage: PlutusLanguage?
    get() =
        languageName
            ?.takeIf { it != "native" }
            ?.let(PlutusLanguage::fromWireValue)

val Tx.inputSource: InputSource
    get() = InputSource.fromWireValue(spends)

val Tx.cardanoNetwork: CardanoNetwork?
    get() = network?.let(CardanoNetwork::fromWireValue)

val SubTransaction.cardanoNetwork: CardanoNetwork?
    get() = network?.let(CardanoNetwork::fromWireValue)

val TopLevelGuard.credentialOrigin: CredentialOrigin
    get() = CredentialOrigin.fromWireValue(from)

val DelegateRepresentativeRegistered.credentialOrigin: CredentialOrigin
    get() = CredentialOrigin.fromWireValue(from)

val RewardAccountSummary.credentialOrigin: CredentialOrigin
    get() = CredentialOrigin.fromWireValue(from)

val Validator.redeemerPurpose: RedeemerPurpose
    get() = RedeemerPurpose.fromWireValue(purpose)
