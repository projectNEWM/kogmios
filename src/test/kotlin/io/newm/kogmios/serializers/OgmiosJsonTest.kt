package io.newm.kogmios.serializers

import com.fasterxml.jackson.core.exc.StreamConstraintsException
import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.google.common.truth.Truth.assertThat
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.StateQueryClient
import io.newm.kogmios.TxMonitorClient
import io.newm.kogmios.TxSubmitClient
import io.newm.kogmios.createStateQueryClient
import io.newm.kogmios.createTxMonitorClient
import io.newm.kogmios.createTxSubmitClient
import io.newm.kogmios.protocols.messages.Cbor
import io.newm.kogmios.protocols.messages.EvaluateTxParams
import io.newm.kogmios.protocols.messages.Fields
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.JsonRpcResponse
import io.newm.kogmios.protocols.messages.JsonRpcSuccessResponse
import io.newm.kogmios.protocols.messages.MsgAcquire
import io.newm.kogmios.protocols.messages.MsgAcquireMempool
import io.newm.kogmios.protocols.messages.MsgEvaluateTx
import io.newm.kogmios.protocols.messages.MsgFindIntersect
import io.newm.kogmios.protocols.messages.MsgHasTransaction
import io.newm.kogmios.protocols.messages.MsgNextBlock
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.messages.MsgNextTransaction
import io.newm.kogmios.protocols.messages.MsgNextTransactionResponse
import io.newm.kogmios.protocols.messages.MsgQuery
import io.newm.kogmios.protocols.messages.MsgQueryBlockHeightResponse
import io.newm.kogmios.protocols.messages.MsgQueryConstitutionResponse
import io.newm.kogmios.protocols.messages.MsgQueryConstitutionalCommitteeResponse
import io.newm.kogmios.protocols.messages.MsgQueryDelegateRepresentativesResponse
import io.newm.kogmios.protocols.messages.MsgQueryGovernanceProposalsResponse
import io.newm.kogmios.protocols.messages.MsgQueryLedgerTipResponse
import io.newm.kogmios.protocols.messages.MsgQueryNoncesResponse
import io.newm.kogmios.protocols.messages.MsgQueryOperationalCertificatesResponse
import io.newm.kogmios.protocols.messages.MsgQueryProjectedRewardsResponse
import io.newm.kogmios.protocols.messages.MsgQueryRewardAccountSummariesResponse
import io.newm.kogmios.protocols.messages.MsgQueryRewardsProvenanceResponse
import io.newm.kogmios.protocols.messages.MsgQueryStakePoolsPerformancesResponse
import io.newm.kogmios.protocols.messages.MsgQueryStakePoolsResponse
import io.newm.kogmios.protocols.messages.MsgQueryTreasuryAndReservesResponse
import io.newm.kogmios.protocols.messages.MsgQueryUtxoResponse
import io.newm.kogmios.protocols.messages.MsgRelease
import io.newm.kogmios.protocols.messages.MsgReleaseMempool
import io.newm.kogmios.protocols.messages.MsgSizeOfMempool
import io.newm.kogmios.protocols.messages.MsgSubmitTx
import io.newm.kogmios.protocols.messages.SubmitOrEvalTx
import io.newm.kogmios.protocols.model.Ada
import io.newm.kogmios.protocols.model.AdaRewardsInput
import io.newm.kogmios.protocols.model.Asset
import io.newm.kogmios.protocols.model.Certificate
import io.newm.kogmios.protocols.model.DelegateRepresentative
import io.newm.kogmios.protocols.model.DelegateRepresentativeAbstain
import io.newm.kogmios.protocols.model.DelegateRepresentativeRegistered
import io.newm.kogmios.protocols.model.ExecutionPrices
import io.newm.kogmios.protocols.model.GovernanceAction
import io.newm.kogmios.protocols.model.GovernanceProposalReference
import io.newm.kogmios.protocols.model.GovernanceVoter
import io.newm.kogmios.protocols.model.GovernanceVoterGenesisDelegate
import io.newm.kogmios.protocols.model.InformationGovernanceAction
import io.newm.kogmios.protocols.model.Lovelace
import io.newm.kogmios.protocols.model.MetadataBytes
import io.newm.kogmios.protocols.model.MetadataInteger
import io.newm.kogmios.protocols.model.MetadataList
import io.newm.kogmios.protocols.model.MetadataMap
import io.newm.kogmios.protocols.model.MetadataString
import io.newm.kogmios.protocols.model.Origin
import io.newm.kogmios.protocols.model.OriginString
import io.newm.kogmios.protocols.model.ParamsDelegateRepresentatives
import io.newm.kogmios.protocols.model.ParamsGovernanceProposals
import io.newm.kogmios.protocols.model.ParamsPoolParameters
import io.newm.kogmios.protocols.model.ParamsProjectedRewards
import io.newm.kogmios.protocols.model.ParamsRewardAccountSummaries
import io.newm.kogmios.protocols.model.ParamsUtxoByAddresses
import io.newm.kogmios.protocols.model.ParamsWholeUtxo
import io.newm.kogmios.protocols.model.ProtocolParametersUpdateGovernanceAction
import io.newm.kogmios.protocols.model.Script
import io.newm.kogmios.protocols.model.ScriptNative
import io.newm.kogmios.protocols.model.ScriptPlutusV1
import io.newm.kogmios.protocols.model.ScriptPlutusV2
import io.newm.kogmios.protocols.model.ScriptPlutusV3
import io.newm.kogmios.protocols.model.ScriptPurpose
import io.newm.kogmios.protocols.model.ScriptPurposeSpend
import io.newm.kogmios.protocols.model.StakeDelegationCertificate
import io.newm.kogmios.protocols.model.StakePool
import io.newm.kogmios.protocols.model.Transaction
import io.newm.kogmios.protocols.model.TransactionMetadata
import io.newm.kogmios.protocols.model.TxShelleyBootstrap
import io.newm.kogmios.protocols.model.UtxoOutputValue
import io.newm.kogmios.protocols.model.Voter
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.protocols.model.fault.InternalErrorFault
import io.newm.kogmios.protocols.model.fault.ScriptExecutionFailureFault
import io.newm.kogmios.protocols.model.result.AlonzoGenesisConfigResult
import io.newm.kogmios.protocols.model.result.GenesisConfigResult
import io.newm.kogmios.protocols.model.result.HealthResult
import io.newm.kogmios.protocols.model.result.InstantResult
import io.newm.kogmios.protocols.model.result.LedgerTipOrigin
import io.newm.kogmios.protocols.model.result.LedgerTipPoint
import io.newm.kogmios.protocols.model.result.RollForward
import io.newm.kogmios.protocols.model.result.UtxoResultItem
import java.io.DataInputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.reflect.full.findAnnotation
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.apache.commons.numbers.fraction.BigFraction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class OgmiosJsonTest {
    private val mapper = OgmiosJson.mapper

    @Test
    fun `deep native scripts survive response decoding logging and encoding`() {
        val depth = 5_383
        val nativeScript = deepNativeScript(depth)
        val json =
            buildString {
                append("""{"jsonrpc":"2.0","result":{"tip":{"slot":133883340,"id":"tip","height":5183974},"block":{"era":"conway","id":"block","ancestor":"parent","height":5183974,"slot":133883340,"size":{"bytes":1},"transactions":[{"id":"tx","spends":"inputs","inputs":[],"outputs":[{"address":"addr","value":{"ada":{"lovelace":0}},"script":{"language":"native","json":""")
                append(nativeScript)
                append("""}}],"fee":{"ada":{"lovelace":0}},"signatories":[],"scripts":{"script":{"language":"native","json":""")
                append(nativeScript)
                append("""}}}],"protocol":{"version":{"major":8,"minor":0}},"issuer":{"verificationKey":"vk","vrfVerificationKey":"vrf","operationalCertificate":{"count":1,"kes":{"period":1,"verificationKey":"kes"}},"leaderValue":{"output":"out","proof":"proof"}},"type":"praos"},"direction":"forward"},"method":"nextBlock","id":"id"}""")
            }

        val response = mapper.readValue(json, JsonRpcResponse::class.java) as MsgNextBlockResponse
        val result = response.result as RollForward
        val transaction = result.block
            .let { it as io.newm.kogmios.protocols.model.BlockPraos }
            .transactions
            .single()
        val witness = transaction.scripts!!.getValue("script") as ScriptNative
        val output = transaction.outputs.single().script as ScriptNative

        assertDeepSignature(witness.json, depth)
        assertDeepSignature(output.json, depth)
        response.toString()

        val roundTrip = mapper.readValue(mapper.writeValueAsString(response), JsonRpcResponse::class.java) as MsgNextBlockResponse
        val roundTripScript =
            ((roundTrip.result as RollForward).block as io.newm.kogmios.protocols.model.BlockPraos)
                .transactions
                .single()
                .scripts!!
                .getValue("script") as ScriptNative
        assertDeepSignature(roundTripScript.json, depth)
    }

    @Test
    fun `parsing beyond configured depth fails without overflowing the stack`() {
        val input = "[".repeat(16_385) + "0" + "]".repeat(16_385)

        val exception = assertThrows<StreamConstraintsException> { mapper.readTree(input) }

        assertThat(exception).hasMessageThat().contains("16384")
    }

    @Test
    fun `requests preserve their JSON wire contracts`() {
        val requests =
            listOf(
                MsgFindIntersect(
                    params = io.newm.kogmios.protocols.model
                        .FindIntersect(listOf(OriginString())),
                    id = "find"
                ),
                MsgAcquire(params = Origin(), id = "acquire"),
                MsgQuery(method = MsgQuery.METHOD_QUERY_NETWORK_TIP, params = null, id = "query"),
                MsgNextTransaction(id = "next"),
                MsgSubmitTx(params = SubmitOrEvalTx(Cbor("deadbeef")), id = "submit"),
            ).associateBy { it.id }.mapValues { mapper.valueToTree<JsonNode>(it.value) }

        assertThat(
            requests
                .getValue("find")
                .path("params")
                .path("points")[0]
                .textValue()
        ).isEqualTo("origin")
        assertThat(
            requests
                .getValue("acquire")
                .path("params")
                .path("point")
                .textValue()
        ).isEqualTo("origin")
        assertThat(requests.getValue("query").has("params")).isTrue()
        assertThat(requests.getValue("query").path("params").isNull).isTrue()
        assertThat(
            requests
                .getValue("next")
                .path("params")
                .path("fields")
                .textValue()
        ).isEqualTo("all")
        assertThat(
            requests
                .getValue("submit")
                .path("params")
                .path("transaction")
                .path("cbor")
                .textValue()
        ).isEqualTo("deadbeef")
        requests.values.forEach {
            assertThat(it.has("type")).isFalse()
            assertThat(it.has("completableDeferred")).isFalse()
            assertThat(it.has("cause")).isFalse()
            assertThat(it.path("jsonrpc").textValue()).isEqualTo("2.0")
        }
    }

    @Test
    fun `responses and discriminated models dispatch by visible and virtual tags`() {
        val success =
            mapper.readValue(
                """{"jsonrpc":"2.0","result":42,"id":"ok","method":"queryNetwork/blockHeight"}""",
                JsonRpcResponse::class.java,
            )
        assertThat(success).isInstanceOf(MsgQueryBlockHeightResponse::class.java)
        assertThat((success as MsgQueryBlockHeightResponse).result.value).isEqualTo(42)

        val error =
            mapper.readValue(
                """{"jsonrpc":"2.0","result":42,"error":{"message":"bad","data":"raw","code":-1},"id":"error","method":"queryNetwork/blockHeight"}""",
                JsonRpcResponse::class.java,
            )
        assertThat(error).isInstanceOf(JsonRpcErrorResponse::class.java)
        assertThat((error as JsonRpcErrorResponse).error).isInstanceOf(InternalErrorFault::class.java)

        val nestedFault =
            mapper.readValue(
                """{"message":"failed","data":[{"validator":{"index":0,"purpose":"spend"},"error":{"message":"inner","data":"raw","code":-1}}],"code":3010}""",
                Fault::class.java,
            )
        assertThat(nestedFault).isInstanceOf(ScriptExecutionFailureFault::class.java)
        assertThat((nestedFault as ScriptExecutionFailureFault).data.single().error).isInstanceOf(InternalErrorFault::class.java)

        assertThrows<JsonMappingException> {
            mapper.readValue("""{"result":1,"method":"unknown","id":"x"}""", JsonRpcResponse::class.java)
        }
        val unknownBlock =
            mapper.readValue("""{"type":"unknown","era":"leios","id":"b1","ancestor":"b0","height":99}""", io.newm.kogmios.protocols.model.Block::class.java)
        assertThat(unknownBlock).isInstanceOf(io.newm.kogmios.protocols.model.BlockUnknown::class.java)
        assertThat((unknownBlock as io.newm.kogmios.protocols.model.BlockUnknown).type).isEqualTo("unknown")
        assertThat(unknownBlock.raw.path("era").textValue()).isEqualTo("leios")

        val voter = mapper.readValue("""{"id":"voter","role":"genesisDelegate"}""", GovernanceVoter::class.java)
        assertThat(voter).isInstanceOf(GovernanceVoterGenesisDelegate::class.java)
        assertThat((voter as GovernanceVoterGenesisDelegate).role).isEqualTo("genesisDelegate")
        val voterJson = mapper.valueToTree<JsonNode>(voter)
        assertThat(voterJson.fieldNames().asSequence().count { it == "role" }).isEqualTo(1)

        val virtualVoter = mapper.readValue("""{"id":"voter","role":"stakePoolOperator"}""", Voter::class.java)
        assertThat(
            mapper
                .valueToTree<JsonNode>(virtualVoter)
                .fieldNames()
                .asSequence()
                .count { it == "role" }
        ).isEqualTo(1)

        val purpose =
            mapper.readValue(
                """{"outputReference":{"transaction":{"id":"tx"},"index":0},"purpose":"spend"}""",
                ScriptPurpose::class.java,
            )
        assertThat(purpose).isInstanceOf(ScriptPurposeSpend::class.java)
        assertThat((purpose as ScriptPurposeSpend).purpose).isEqualTo("spend")

        val genesis =
            mapper.readValue(
                """{"updatableParameters":{"minUtxoDepositCoefficient":1,"collateralPercentage":2,"plutusCostModels":{},"maxCollateralInputs":3,"maxExecutionUnitsPerBlock":{"memory":4,"cpu":5},"maxExecutionUnitsPerTransaction":{"memory":6,"cpu":7},"maxValueSize":{"bytes":8},"scriptExecutionPrices":{"memory":"1/2","cpu":"0.25"}},"era":"alonzo"}""",
                GenesisConfigResult::class.java,
            )
        assertThat(genesis).isInstanceOf(AlonzoGenesisConfigResult::class.java)
        assertThat((genesis as AlonzoGenesisConfigResult).era).isEqualTo("alonzo")

        assertThat(mapper.readValue("""{"type":"information"}""", GovernanceAction::class.java))
            .isSameInstanceAs(InformationGovernanceAction)
        val protocolParametersUpdate =
            mapper.readValue(
                """{"type":"protocolParametersUpdate","parameters":{"minFeeCoefficient":44}}""",
                GovernanceAction::class.java,
            ) as ProtocolParametersUpdateGovernanceAction
        assertThat(protocolParametersUpdate.parameters.minFeeCoefficient).isEqualTo(BigInteger.valueOf(44))
        assertThat(mapper.readValue("""{"from":"stake","credential":"cred","type":"stakeDelegation"}""", Certificate::class.java))
            .isInstanceOf(StakeDelegationCertificate::class.java)
        assertThat(mapper.readValue("""{"type":"abstain"}""", DelegateRepresentative::class.java))
            .isSameInstanceAs(DelegateRepresentativeAbstain)

        val scripts =
            listOf(
                """{"language":"native","json":{"clause":"signature","from":"key"}}""" to ScriptNative::class.java,
                """{"cbor":"01","language":"plutus:v1"}""" to ScriptPlutusV1::class.java,
                """{"language":"plutus:v2","cbor":"02"}""" to ScriptPlutusV2::class.java,
                """{"cbor":"03","language":"plutus:v3"}""" to ScriptPlutusV3::class.java,
            )
        scripts.forEach { (json, type) -> assertThat(mapper.readValue(json, Script::class.java)).isInstanceOf(type) }
    }

    @Test
    fun `Ogmios 6 14 reward summaries preserve identity delegation and exact values`() {
        val credential = "3a8c70eba78fb47c5a017e38b04254b4e9545b4619cce2aa6b7143b3"
        val huge = BigInteger("922337203685477580812345")
        val response =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/rewardAccountSummaries","result":[{"from":"verificationKey","credential":"$credential","stakePool":{"id":"pool1lgd9u8nshsh60asqszepfaalt2c5c5w6fvc85xne9st3g3fwtvm"},"rewards":{"ada":{"lovelace":0}},"deposit":{"ada":{"lovelace":2000000}}},{"from":"script","credential":"$credential","delegateRepresentative":{"type":"registered","id":"11111111111111111111111111111111111111111111111111111111","from":"script"},"rewards":{"ada":{"lovelace":$huge}},"deposit":{"ada":{"lovelace":1}}},{"from":"verificationKey","credential":"both","stakePool":{"id":"pool-both"},"delegateRepresentative":{"type":"abstain"},"rewards":{"ada":{"lovelace":2}},"deposit":{"ada":{"lovelace":3}}},{"from":"verificationKey","credential":"no-confidence","delegateRepresentative":{"type":"noConfidence"},"rewards":{"ada":{"lovelace":4}},"deposit":{"ada":{"lovelace":5}}},{"from":"verificationKey","credential":"neither","rewards":{"ada":{"lovelace":6}},"deposit":{"ada":{"lovelace":7}}}],"id":"compat-reward"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryRewardAccountSummariesResponse

        assertThat(response.result.map { it.from to it.credential })
            .containsExactly(
                "verificationKey" to credential,
                "script" to credential,
                "verificationKey" to "both",
                "verificationKey" to "no-confidence",
                "verificationKey" to "neither",
            ).inOrder()
        val captured = response.result[0]
        assertThat(captured.stakePool!!.id).isEqualTo("pool1lgd9u8nshsh60asqszepfaalt2c5c5w6fvc85xne9st3g3fwtvm")
        assertThat(captured.rewards.ada.lovelace).isEqualTo(BigInteger.ZERO)
        assertThat(captured.deposit.ada.lovelace).isEqualTo(BigInteger.valueOf(2_000_000))
        assertThat(captured.delegateRepresentative).isNull()
        val script = response.result[1]
        assertThat(script.stakePool).isNull()
        assertThat(script.rewards.ada.lovelace).isEqualTo(huge)
        assertThat(script.delegateRepresentative).isInstanceOf(DelegateRepresentativeRegistered::class.java)
        assertThat((script.delegateRepresentative as DelegateRepresentativeRegistered).from).isEqualTo("script")
        assertThat(response.result[2].stakePool!!.id).isEqualTo("pool-both")
        assertThat(response.result[2].delegateRepresentative).isSameInstanceAs(DelegateRepresentativeAbstain)
        assertThat(response.result[3].delegateRepresentative)
            .isSameInstanceAs(io.newm.kogmios.protocols.model.DelegateRepresentativeNoConfidence)
        assertThat(response.result[4].stakePool).isNull()
        assertThat(response.result[4].delegateRepresentative).isNull()

        val empty =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/rewardAccountSummaries","result":[],"id":"empty"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryRewardAccountSummariesResponse
        assertThat(empty.result).isEmpty()

        listOf(
            """{"from":"verificationKey","rewards":{"ada":{"lovelace":0}},"deposit":{"ada":{"lovelace":0}}}""",
            """{"credential":"$credential","rewards":{"ada":{"lovelace":0}},"deposit":{"ada":{"lovelace":0}}}""",
        ).forEach { entry ->
            assertThrows<JsonMappingException> {
                mapper.readValue(
                    """{"jsonrpc":"2.0","method":"queryLedgerState/rewardAccountSummaries","result":[$entry],"id":"invalid"}""",
                    JsonRpcResponse::class.java,
                )
            }
        }
        assertThrows<JsonMappingException> {
            mapper.readValue(
                """{"type":"registered","id":"11111111111111111111111111111111111111111111111111111111"}""",
                DelegateRepresentative::class.java,
            )
        }

        val certificate =
            mapper.readValue(
                """{"type":"stakeDelegation","from":"verificationKey","credential":"$credential","delegateRepresentative":{"type":"registered","id":"11111111111111111111111111111111111111111111111111111111","from":"verificationKey"}}""",
                Certificate::class.java,
            ) as StakeDelegationCertificate
        assertThat((certificate.delegateRepresentative as DelegateRepresentativeRegistered).from)
            .isEqualTo("verificationKey")
    }

    @Test
    fun `Ogmios 6 14 sparse stake pool views retain ids and optional stake`() {
        val response =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/stakePools","result":{"retired":{"id":"pool-retired","stake":{"ada":{"lovelace":123}}},"id-only":{"id":"pool-id-only"}},"id":"pools"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryStakePoolsResponse

        val retired = response.result.getValue("retired")
        assertThat(retired.id).isEqualTo("pool-retired")
        assertThat(retired.stake!!.ada.lovelace).isEqualTo(BigInteger.valueOf(123))
        assertThat(retired.vrfVerificationKeyHash).isNull()
        assertThat(retired.pledge).isNull()
        assertThat(retired.cost).isNull()
        assertThat(retired.margin).isNull()
        assertThat(retired.rewardAccount).isNull()
        assertThat(retired.owners).isNull()
        assertThat(retired.relays).isNull()
        assertThat(retired.metadata).isNull()
        val idOnly = response.result.getValue("id-only")
        assertThat(idOnly.id).isEqualTo("pool-id-only")
        assertThat(idOnly.stake).isNull()

        assertThrows<JsonMappingException> {
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/stakePools","result":{"invalid":{"stake":{"ada":{"lovelace":1}}}},"id":"invalid"}""",
                JsonRpcResponse::class.java,
            )
        }
    }

    @Test
    fun `transformed values scalars collections and required fields retain fidelity`() {
        val projected =
            mapper.readValue(
                """{"result":{"stake1":{"pool1":{"ada":{"lovelace":7}}}},"method":"queryLedgerState/projectedRewards","id":"projected"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryProjectedRewardsResponse
        assertThat(
            projected.result
                .getValue("stake1")
                .getValue("pool1")
                .ada.lovelace
        ).isEqualTo(BigInteger.valueOf(7))

        val huge = BigInteger("922337203685477580812345")
        val utxo =
            mapper.readValue(
                """{"result":[{"transaction":{"id":"tx"},"index":0,"address":"addr","value":{"ada":{"lovelace":1},"policy":{"":$huge}},"script":{"language":"plutus:v1","cbor":"01"}}],"method":"queryLedgerState/utxo","id":"utxo"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryUtxoResponse
        assertThat(
            utxo.result
                .single()
                .value.assets!!
                .single()
        ).isEqualTo(Asset("policy", "", huge))
        assertThat(utxo.result.single().script).isInstanceOf(ScriptPlutusV1::class.java)

        val valueJson = mapper.writeValueAsString(utxo.result.single().value)
        val valueTree = mapper.readTree(valueJson)
        assertThat(valueTree.path("ada").path("lovelace").bigIntegerValue()).isEqualTo(BigInteger.ONE)
        assertThat(valueTree.path("policy").path("").bigIntegerValue()).isEqualTo(huge)
        assertThat(valueTree.has("assets")).isFalse()
        val valueRoundTrip = mapper.readValue(valueJson, UtxoOutputValue::class.java)
        assertThat(valueRoundTrip.assets!!.single().quantity).isEqualTo(huge)

        assertThat(mapper.readValue("\"3/4\"", BigFraction::class.java)).isEqualTo(BigFraction.of(3, 4))
        assertThat(mapper.readValue("\"0.75\"", BigFraction::class.java)).isEqualTo(BigFraction.of(3, 4))
        assertThat(mapper.readValue("\"1E+3\"", BigFraction::class.java)).isEqualTo(BigFraction.of(1000))
        val prices = mapper.readValue("""{"memory":"1/3","cpu":"0.2"}""", ExecutionPrices::class.java)
        assertThat(prices.cpu).isEqualTo(BigFraction.of(1, 5))

        val instant = mapper.readValue("\"2024-01-02T03:04:05Z\"", InstantResult::class.java)
        assertThat(instant.value).isEqualTo(Instant.parse("2024-01-02T03:04:05Z"))
        assertThat(mapper.writeValueAsString(instant)).isEqualTo("\"2024-01-02T03:04:05Z\"")

        val health =
            mapper.readValue(
                """{"connectionStatus":"connected","currentEpoch":1,"currentEra":"conway","lastKnownTip":{"height":2,"id":"tip","slot":3},"lastTipUpdate":"now","metrics":{"activeConnections":1,"runtimeStats":{"cpuTime":1,"currentHeapSize":2,"gcCpuTime":3,"maxHeapSize":4},"sessionDurations":{"max":1,"mean":1,"min":1},"totalConnections":1,"totalMessages":2,"totalUnrouted":0},"network":"preprod","networkSynchronization":1.0,"slotInEpoch":4,"startTime":"then","version":"1"}""",
                HealthResult::class.java,
            )
        assertThat(health.currentEra.name).isEqualTo("CONWAY")
        assertThat(mapper.writeValueAsString(health)).contains("\"currentEra\":\"CONWAY\"")

        val nullable = mapper.readValue("""{"signature":"s","key":"k","chainCode":null,"addressAttributes":null}""", TxShelleyBootstrap::class.java)
        assertThat(nullable.chainCode).isNull()
        assertThrows<JsonMappingException> {
            mapper.readValue("""{"signature":"s","key":"k","addressAttributes":null}""", TxShelleyBootstrap::class.java)
        }
    }

    @Test
    fun `metadata tagged values round trip with nested exact integers`() {
        val json =
            """{"hash":"hash","labels":{"674":{"json":{"map":[{"k":{"string":"msg"},"v":{"list":[{"string":"hello"},{"int":42}]}},{"k":{"bytes":"deadbeef"},"v":{"map":[{"k":{"string":"favorite_number"},"v":{"int":79223372036854775807}}]}}]}}},"scripts":[]}"""
        val metadata = mapper.readValue(json, TransactionMetadata::class.java)
        val root = metadata.labels.getValue("674").json as MetadataMap
        val list = root[MetadataString("msg")] as MetadataList
        assertThat((list[0] as MetadataString).string).isEqualTo("hello")
        assertThat((list[1] as MetadataInteger).int).isEqualTo(BigInteger.valueOf(42))
        val nested = root[MetadataBytes("deadbeef")] as MetadataMap
        assertThat((nested[MetadataString("favorite_number")] as MetadataInteger).int)
            .isEqualTo(BigInteger("79223372036854775807"))

        val roundTrip = mapper.readValue(mapper.writeValueAsString(metadata), TransactionMetadata::class.java)
        val roundTripRoot = roundTrip.labels.getValue("674").json as MetadataMap
        assertThat(((roundTripRoot[MetadataBytes("deadbeef")] as MetadataMap)[MetadataString("favorite_number")] as MetadataInteger).int)
            .isEqualTo(BigInteger("79223372036854775807"))
    }

    @Test
    fun `Ogmios v7 0 0 exposes all 34 client RPC methods and excludes server dump`() {
        val expectedMethods =
            setOf(
                MsgAcquire.METHOD_NAME,
                MsgAcquireMempool.METHOD_NAME,
                MsgEvaluateTx.METHOD_EVALUATE_TX,
                MsgFindIntersect.METHOD_FIND_INTERSECTION,
                MsgHasTransaction.METHOD_NAME,
                MsgNextBlock.METHOD_NEXT_BLOCK,
                MsgNextTransaction.METHOD_NAME,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTION,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTIONAL_COMMITTEE,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_DELEGATE_REPRESENTATIVES,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_EPOCH,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_ERA_START,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_ERA_SUMMARIES,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_GOVERNANCE_PROPOSALS,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_LIVE_STAKE_DISTRIBUTION,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_NONCES,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_OPERATIONAL_CERTIFICATES,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_PROJECTED_REWARDS,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_PROTOCOL_PARAMETERS,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARD_ACCOUNT_SUMMARIES,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARDS_PROVENANCE,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS_PERFORMANCES,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_TIP,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_TREASURY_AND_RESERVES,
                MsgQuery.METHOD_QUERY_LEDGER_STATE_UTXO,
                MsgQuery.METHOD_QUERY_NETWORK_BLOCK_HEIGHT,
                MsgQuery.METHOD_QUERY_NETWORK_GENESIS_CONFIGURATION,
                MsgQuery.METHOD_QUERY_NETWORK_START_TIME,
                MsgQuery.METHOD_QUERY_NETWORK_TIP,
                MsgRelease.METHOD_NAME,
                MsgReleaseMempool.METHOD_NAME,
                MsgSizeOfMempool.METHOD_NAME,
                MsgSubmitTx.METHOD_SUBMIT_TX,
            )

        assertThat(expectedMethods).hasSize(34)
        assertThat(expectedMethods).doesNotContain("queryLedgerState/dump")
        assertThat(expectedMethods).doesNotContain("queryLedgerState/stakePoolParameters")

        val registeredResponseMethods =
            JsonRpcSuccessResponse::class
                .sealedSubclasses
                .mapNotNull { it.findAnnotation<JsonTypeName>()?.value }
                .toSet()
        assertThat(registeredResponseMethods).containsExactlyElementsIn(expectedMethods)

        val msgQueryConstants =
            MsgQuery::class.java.declaredFields
                .filter { it.name.startsWith("METHOD_") }
                .map { it.get(null) as String }
                .toSet()
        assertThat(msgQueryConstants).doesNotContain("queryLedgerState/stakePoolParameters")
        assertThat(msgQueryConstants).doesNotContain("queryLedgerState/dump")
        assertThat(msgQueryConstants).contains("queryLedgerState/tip")
    }

    @Test
    fun `Ogmios v7 0 0 optional request filters and parameters serialize cleanly`() {
        val evalLegacy = mapper.valueToTree<JsonNode>(MsgEvaluateTx(params = SubmitOrEvalTx(Cbor("00")), id = "eval-legacy"))
        assertThat(
            evalLegacy
                .path("params")
                .path("transaction")
                .path("cbor")
                .textValue(),
        ).isEqualTo("00")
        assertThat(evalLegacy.path("params").has("additionalUtxo")).isFalse()

        val additionalItem =
            UtxoResultItem(
                transaction = Transaction("1111111111111111111111111111111111111111111111111111111111111111"),
                index = 0,
                address = "addr_test1vz09v9yfxguvl6e94032j736342x9v9yfxguvl6e94032j7g7v8p6",
                value = UtxoOutputValue(ada = Ada(Lovelace(BigInteger.valueOf(2_000_000)))),
            )
        val evalWithUtxo =
            mapper.valueToTree<JsonNode>(
                MsgEvaluateTx(
                    params = EvaluateTxParams(transaction = Cbor("00"), additionalUtxo = listOf(additionalItem)),
                    id = "eval-utxo",
                ),
            )
        val serializedUtxo = evalWithUtxo.path("params").path("additionalUtxo").single()
        assertThat(serializedUtxo.path("transaction").path("id").textValue())
            .isEqualTo("1111111111111111111111111111111111111111111111111111111111111111")
        assertThat(serializedUtxo.path("index").intValue()).isEqualTo(0)
        assertThat(serializedUtxo.has("datum")).isFalse()
        assertThat(serializedUtxo.has("datumHash")).isFalse()
        assertThat(serializedUtxo.has("script")).isFalse()

        val nextDefault = mapper.valueToTree<JsonNode>(MsgNextTransaction(id = "next-all"))
        assertThat(nextDefault.path("params").path("fields").textValue()).isEqualTo("all")

        val nextIdOnly = mapper.valueToTree<JsonNode>(MsgNextTransaction(params = Fields(fields = null), id = "next-id"))
        assertThat(nextIdOnly.path("params").isObject).isTrue()
        assertThat(nextIdOnly.path("params").size()).isEqualTo(0)

        val nextNoParams = mapper.valueToTree<JsonNode>(MsgNextTransaction(params = null, id = "next-none"))
        assertThat(nextNoParams.has("params")).isFalse()

        val allPools = mapper.valueToTree<JsonNode>(ParamsPoolParameters())
        assertThat(allPools.isObject && allPools.size() == 0).isTrue()
        val poolsWithStake =
            mapper.valueToTree<JsonNode>(
                ParamsPoolParameters(stakePools = listOf(StakePool("pool1abc")), includeStake = true),
            )
        assertThat(poolsWithStake.path("includeStake").booleanValue()).isTrue()
        assertThat(
            poolsWithStake
                .path("stakePools")
                .single()
                .path("id")
                .textValue()
        ).isEqualTo("pool1abc")

        val summariesByScript = mapper.valueToTree<JsonNode>(ParamsRewardAccountSummaries(scripts = listOf("script1")))
        assertThat(summariesByScript.has("keys")).isFalse()
        assertThat(summariesByScript.path("scripts").single().textValue()).isEqualTo("script1")

        val projectedKeysOnly =
            mapper.valueToTree<JsonNode>(
                ParamsProjectedRewards(
                    stake = listOf(AdaRewardsInput(Lovelace(BigInteger.TEN))),
                    keys = listOf("stake_vk1"),
                ),
            )
        assertThat(projectedKeysOnly.has("scripts")).isFalse()
        assertThat(projectedKeysOnly.path("keys").single().textValue()).isEqualTo("stake_vk1")
        assertThat(
            projectedKeysOnly
                .path("stake")
                .single()
                .path("ada")
                .path("lovelace")
                .bigIntegerValue()
        ).isEqualTo(BigInteger.TEN)

        val wholeUtxoQuery =
            mapper.valueToTree<JsonNode>(
                MsgQuery(method = MsgQuery.METHOD_QUERY_LEDGER_STATE_UTXO, params = ParamsWholeUtxo, id = "whole-utxo"),
            )
        assertThat(wholeUtxoQuery.path("params").isObject).isTrue()
        assertThat(wholeUtxoQuery.path("params").size()).isEqualTo(0)

        val drepsUnfiltered = mapper.valueToTree<JsonNode>(ParamsDelegateRepresentatives())
        assertThat(drepsUnfiltered.isObject && drepsUnfiltered.size() == 0).isTrue()
        val drepsFiltered =
            mapper.valueToTree<JsonNode>(
                ParamsDelegateRepresentatives(keys = listOf("drep_vk"), scripts = listOf("drep_script")),
            )
        assertThat(drepsFiltered.path("keys").single().textValue()).isEqualTo("drep_vk")
        assertThat(drepsFiltered.path("scripts").single().textValue()).isEqualTo("drep_script")

        val proposalsWhole = mapper.valueToTree<JsonNode>(ParamsGovernanceProposals())
        assertThat(proposalsWhole.isObject && proposalsWhole.size() == 0).isTrue()
        val proposalsFiltered =
            mapper.valueToTree<JsonNode>(
                ParamsGovernanceProposals(
                    proposals = listOf(GovernanceProposalReference(Transaction("tx123"), 2)),
                ),
            )
        assertThat(
            proposalsFiltered
                .path("proposals")
                .single()
                .path("index")
                .intValue()
        ).isEqualTo(2)
    }

    @Test
    fun `all 114 upstream Ogmios v7 0 0 missing query vectors deserialize and round trip`() {
        val expectedSuiteClasses =
            mapOf(
                "QueryLedgerStateConstitution" to MsgQueryConstitutionResponse::class.java,
                "QueryLedgerStateConstitutionalCommittee" to MsgQueryConstitutionalCommitteeResponse::class.java,
                "QueryLedgerStateDelegateRepresentatives" to MsgQueryDelegateRepresentativesResponse::class.java,
                "QueryLedgerStateGovernanceProposals" to MsgQueryGovernanceProposalsResponse::class.java,
                "QueryLedgerStateRewardsProvenance" to MsgQueryRewardsProvenanceResponse::class.java,
                "QueryLedgerStateStakePoolsPerformances" to MsgQueryStakePoolsPerformancesResponse::class.java,
                "QueryLedgerStateTip" to MsgQueryLedgerTipResponse::class.java,
                "QueryLedgerStateTreasuryAndReserves" to MsgQueryTreasuryAndReservesResponse::class.java,
            )

        val records = loadBundledVectors().filter { it.suite in expectedSuiteClasses.keys }
        assertThat(records).hasSize(114)

        val countsBySuite = mutableMapOf<String, Int>()
        records.forEach { record ->
            countsBySuite[record.suite] = (countsBySuite[record.suite] ?: 0) + 1
            val response = mapper.readValue(record.normalizedJson, JsonRpcResponse::class.java)
            assertThat(response).isInstanceOf(expectedSuiteClasses.getValue(record.suite))
            response.toString()

            val roundTrip = mapper.readValue(mapper.writeValueAsString(response), JsonRpcResponse::class.java)
            assertThat(roundTrip).isEqualTo(response)
        }

        assertThat(countsBySuite).containsExactly(
            "QueryLedgerStateConstitution",
            10,
            "QueryLedgerStateConstitutionalCommittee",
            10,
            "QueryLedgerStateDelegateRepresentatives",
            10,
            "QueryLedgerStateGovernanceProposals",
            10,
            "QueryLedgerStateRewardsProvenance",
            27,
            "QueryLedgerStateStakePoolsPerformances",
            27,
            "QueryLedgerStateTip",
            10,
            "QueryLedgerStateTreasuryAndReserves",
            10,
        )
    }

    @Test
    fun `all identifier only full and null NextTransactionResponse payloads deserialize and round trip`() {
        val records = loadBundledVectors().filter { it.suite == "NextTransactionResponse" }
        assertThat(records).hasSize(7)

        var idOnlyCount = 0
        var fullTxCount = 0
        records.forEach { record ->
            val response = mapper.readValue(record.normalizedJson, JsonRpcResponse::class.java) as MsgNextTransactionResponse
            if (response.result.transaction == null) {
                idOnlyCount++
                assertThat(response.result.transactionId).isNotNull()
                assertThat(response.result.transactionId).isNotEmpty()
            } else {
                fullTxCount++
                assertThat(response.result.transactionId).isEqualTo(response.result.transaction.id)
            }
            val serialized = mapper.writeValueAsString(response)
            val roundTrip = mapper.readValue(serialized, JsonRpcResponse::class.java) as MsgNextTransactionResponse
            assertThat(roundTrip).isEqualTo(response)
        }

        assertThat(idOnlyCount).isEqualTo(5)
        assertThat(fullTxCount).isEqualTo(2)

        val endOfMempool =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"nextTransaction","result":{"transaction":null},"id":"end"}""",
                JsonRpcResponse::class.java,
            ) as MsgNextTransactionResponse
        assertThat(endOfMempool.result.transaction).isNull()
        assertThat(endOfMempool.result.transactionId).isNull()
        val roundTripNull =
            mapper.readValue(mapper.writeValueAsString(endOfMempool), JsonRpcResponse::class.java) as MsgNextTransactionResponse
        assertThat(roundTripNull).isEqualTo(endOfMempool)

        assertThrows<JsonMappingException> {
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"nextTransaction","result":{},"id":"missing-tx-key"}""",
                JsonRpcResponse::class.java,
            )
        }
        assertThrows<JsonMappingException> {
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"nextTransaction","result":{"transaction":{"id":"abc","spends":"inputs"}},"id":"incomplete-tx"}""",
                JsonRpcResponse::class.java,
            )
        }
    }

    @Test
    fun `nonces operationalCertificates null committee and origin ledgerTip preserve strict types`() {
        val noncesResponse =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/nonces","result":{"epochNonce":"neutral","candidateNonce":"a01b527a9c9f4e23ed55f84bab4cc5fd9f4673a94eb4d9539d13378e391a5158","evolvingNonce":"b01b527a9c9f4e23ed55f84bab4cc5fd9f4673a94eb4d9539d13378e391a5158","lastEpochLastAncestor":"neutral"},"id":"nonces"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryNoncesResponse
        assertThat(noncesResponse.result.epochNonce).isEqualTo("neutral")
        assertThat(noncesResponse.result.lastEpochLastAncestor).isEqualTo("neutral")
        assertThat(mapper.readValue(mapper.writeValueAsString(noncesResponse), JsonRpcResponse::class.java))
            .isEqualTo(noncesResponse)

        val hugeCounter = BigInteger("18446744073709551615")
        val opCertsResponse =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/operationalCertificates","result":{"pool1abc":$hugeCounter,"pool1def":0},"id":"opcerts"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryOperationalCertificatesResponse
        assertThat(opCertsResponse.result.getValue("pool1abc")).isEqualTo(hugeCounter)
        assertThat(opCertsResponse.result.getValue("pool1def")).isEqualTo(BigInteger.ZERO)
        assertThat(mapper.readValue(mapper.writeValueAsString(opCertsResponse), JsonRpcResponse::class.java))
            .isEqualTo(opCertsResponse)

        val noConfidenceCommittee =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/constitutionalCommittee","result":null,"id":"cc-null"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryConstitutionalCommitteeResponse
        assertThat(noConfidenceCommittee.result).isNull()

        val originLedgerTip =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/tip","result":"origin","id":"tip-origin"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryLedgerTipResponse
        assertThat(originLedgerTip.result).isEqualTo(LedgerTipOrigin())
        assertThat(mapper.readValue(mapper.writeValueAsString(originLedgerTip), JsonRpcResponse::class.java))
            .isEqualTo(originLedgerTip)

        val pointLedgerTip =
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/tip","result":{"slot":42,"id":"blockhash"},"id":"tip-point"}""",
                JsonRpcResponse::class.java,
            ) as MsgQueryLedgerTipResponse
        assertThat((pointLedgerTip.result as LedgerTipPoint).toPointDetail().slot).isEqualTo(42L)

        assertThrows<JsonMappingException> {
            mapper.readValue(
                """{"jsonrpc":"2.0","method":"queryLedgerState/nonces","result":{"epochNonce":"neutral","candidateNonce":"abc","evolvingNonce":"def"},"id":"missing-field"}""",
                JsonRpcResponse::class.java,
            )
        }
    }

    @Test
    fun `client interfaces preserve existing call sites and resolve new optional overloads`() {
        val stateClient: StateQueryClient = createStateQueryClient("localhost", 1337)
        val submitClient: TxSubmitClient = createTxSubmitClient("localhost", 1337)
        val monitorClient: TxMonitorClient = createTxMonitorClient("localhost", 1337)

        val disconnectedCalls: List<suspend () -> Any> =
            listOf(
                { stateClient.stakePools(listOf("pool1")) },
                { stateClient.stakePools(listOf("pool1"), 1000L) },
                { stateClient.stakePools() },
                { stateClient.stakePools(includeStake = true) },
                { stateClient.stakePools(pools = listOf("pool1"), includeStake = true, timeoutMs = 1000L) },
                { stateClient.stakePools(ParamsPoolParameters(includeStake = true)) },
                { stateClient.rewardAccountSummaries(listOf("stake1")) },
                { stateClient.rewardAccountSummaries(listOf("stake1"), 1000L) },
                { stateClient.rewardAccountSummaries(scripts = listOf("script1")) },
                { stateClient.rewardAccountSummaries(ParamsRewardAccountSummaries(keys = listOf("stake1"))) },
                { stateClient.utxo(ParamsUtxoByAddresses(listOf("addr1"))) },
                { stateClient.utxo() },
                { stateClient.constitution() },
                { stateClient.constitutionalCommittee() },
                { stateClient.delegateRepresentatives() },
                { stateClient.delegateRepresentatives(keys = listOf("vk1"), scripts = listOf("sc1")) },
                { stateClient.governanceProposals() },
                { stateClient.governanceProposals(listOf(GovernanceProposalReference(Transaction("tx"), 0))) },
                { stateClient.nonces() },
                { stateClient.operationalCertificates() },
                { stateClient.rewardsProvenance() },
                { stateClient.stakePoolsPerformances() },
                { stateClient.ledgerTip() },
                { stateClient.treasuryAndReserves() },
                { submitClient.evaluate("00") },
                { submitClient.evaluate("00", 1000L) },
                { submitClient.evaluate(tx = "00", timeoutMs = 1000L) },
                { submitClient.evaluate("00", emptyList()) },
                { submitClient.evaluate("00", emptyList(), 1000L) },
                { monitorClient.nextTransaction() },
                { monitorClient.nextTransaction(1000L) },
                { monitorClient.nextTransaction(includeAllFields = false) },
                { monitorClient.nextTransaction(false, 1000L) },
            )

        disconnectedCalls.forEach { call ->
            assertThrows<IllegalStateException> {
                runBlocking { call() }
            }
        }
    }

    @Test
    fun `connected clients round trip all new and extended Ogmios v7 0 0 RPC methods over WebSocket`() =
        runBlocking {
            val vectorsBySuite = loadBundledVectors().groupBy { it.suite }
            val cannedByMethod: Map<String, ObjectNode> =
                mapOf(
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTION to
                        mapper.readTree(vectorsBySuite.getValue("QueryLedgerStateConstitution").first().normalizedJson) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_CONSTITUTIONAL_COMMITTEE to
                        mapper.readTree(
                            vectorsBySuite.getValue("QueryLedgerStateConstitutionalCommittee").first().normalizedJson,
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_DELEGATE_REPRESENTATIVES to
                        mapper.readTree(
                            vectorsBySuite.getValue("QueryLedgerStateDelegateRepresentatives").first().normalizedJson,
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_GOVERNANCE_PROPOSALS to
                        mapper.readTree(
                            vectorsBySuite.getValue("QueryLedgerStateGovernanceProposals").first().normalizedJson,
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_NONCES to
                        mapper.readTree(
                            """{"jsonrpc":"2.0","method":"queryLedgerState/nonces","result":{"epochNonce":"neutral","candidateNonce":"a01b","evolvingNonce":"b01b","lastEpochLastAncestor":"neutral"},"id":"stub"}""",
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_OPERATIONAL_CERTIFICATES to
                        mapper.readTree(
                            """{"jsonrpc":"2.0","method":"queryLedgerState/operationalCertificates","result":{"pool1xyz":7},"id":"stub"}""",
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARDS_PROVENANCE to
                        mapper.readTree(vectorsBySuite.getValue("QueryLedgerStateRewardsProvenance").first().normalizedJson) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS_PERFORMANCES to
                        mapper.readTree(
                            vectorsBySuite.getValue("QueryLedgerStateStakePoolsPerformances").first().normalizedJson,
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_TIP to
                        mapper.readTree(vectorsBySuite.getValue("QueryLedgerStateTip").first().normalizedJson) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_TREASURY_AND_RESERVES to
                        mapper.readTree(
                            vectorsBySuite.getValue("QueryLedgerStateTreasuryAndReserves").first().normalizedJson,
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS to
                        mapper.readTree(
                            """{"jsonrpc":"2.0","method":"queryLedgerState/stakePools","result":{"pool1abc":{"id":"pool1abc","stake":{"ada":{"lovelace":5000000}}}},"id":"stub"}""",
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARD_ACCOUNT_SUMMARIES to
                        mapper.readTree(
                            """{"jsonrpc":"2.0","method":"queryLedgerState/rewardAccountSummaries","result":[{"from":"script","credential":"script_cred","rewards":{"ada":{"lovelace":4}},"deposit":{"ada":{"lovelace":359382}}}],"id":"stub"}""",
                        ) as ObjectNode,
                    MsgQuery.METHOD_QUERY_LEDGER_STATE_UTXO to
                        mapper.readTree(
                            """{"jsonrpc":"2.0","method":"queryLedgerState/utxo","result":[],"id":"stub"}""",
                        ) as ObjectNode,
                    MsgEvaluateTx.METHOD_EVALUATE_TX to
                        mapper.readTree(
                            """{"jsonrpc":"2.0","method":"evaluateTransaction","result":[],"id":"stub"}""",
                        ) as ObjectNode,
                    MsgNextTransaction.METHOD_NAME to
                        mapper.readTree(
                            """{"jsonrpc":"2.0","method":"nextTransaction","result":{"transaction":{"id":"deadbeef"}},"id":"stub"}""",
                        ) as ObjectNode,
                )

            val receivedRequests = ConcurrentLinkedQueue<JsonNode>()
            withLoopbackWsServer(receivedRequests, cannedByMethod) { port ->
                createStateQueryClient("127.0.0.1", port).use { state ->
                    assertThat(state.connect()).isTrue()
                    assertThat(
                        state
                            .constitution()
                            .result.metadata.hash
                    ).isNotEmpty()
                    state.constitutionalCommittee()
                    assertThat(
                        state
                            .delegateRepresentatives(keys = listOf("drep_vk1"), scripts = listOf("drep_sc1"))
                            .result,
                    ).isNotNull()
                    assertThat(state.governanceProposals().result).isNotNull()
                    assertThat(state.nonces().result.epochNonce).isEqualTo("neutral")
                    assertThat(state.operationalCertificates().result.getValue("pool1xyz")).isEqualTo(BigInteger.valueOf(7))
                    assertThat(state.rewardsProvenance().result.stakePools).isNotNull()
                    assertThat(state.stakePoolsPerformances().result.stakePools).isNotNull()
                    assertThat(state.ledgerTip().result).isNotNull()
                    assertThat(
                        state
                            .treasuryAndReserves()
                            .result.treasury.ada.lovelace
                    ).isAtLeast(BigInteger.ZERO)

                    val poolsResp = state.stakePools(includeStake = true)
                    assertThat(poolsResp.result.getValue("pool1abc").stake).isEqualTo(Ada(Lovelace(BigInteger.valueOf(5_000_000))))
                    val summariesResp = state.rewardAccountSummaries(scripts = listOf("script_cred"))
                    assertThat(summariesResp.result.single().from).isEqualTo("script")
                    assertThat(state.utxo().result).isEmpty()
                }

                createTxSubmitClient("127.0.0.1", port).use { submit ->
                    assertThat(submit.connect()).isTrue()
                    val extraUtxo =
                        UtxoResultItem(
                            transaction = Transaction("2222222222222222222222222222222222222222222222222222222222222222"),
                            index = 1,
                            address = "addr_test1vz",
                            value = UtxoOutputValue(ada = Ada(Lovelace(BigInteger.valueOf(1_000_000)))),
                        )
                    assertThat(submit.evaluate("00", listOf(extraUtxo)).result).isEmpty()
                }

                createTxMonitorClient("127.0.0.1", port).use { monitor ->
                    assertThat(monitor.connect()).isTrue()
                    val nextTx = monitor.nextTransaction(includeAllFields = false)
                    assertThat(nextTx.result.transaction).isNull()
                    assertThat(nextTx.result.transactionId).isEqualTo("deadbeef")
                }
            }

            val byMethod = receivedRequests.associateBy { it.path("method").textValue() }
            assertThat(byMethod.keys).containsExactlyElementsIn(cannedByMethod.keys)
            assertThat(byMethod.getValue(MsgQuery.METHOD_QUERY_LEDGER_STATE_STAKE_POOLS).path("params"))
                .isEqualTo(mapper.readTree("""{"includeStake":true}"""))
            assertThat(byMethod.getValue(MsgQuery.METHOD_QUERY_LEDGER_STATE_REWARD_ACCOUNT_SUMMARIES).path("params"))
                .isEqualTo(mapper.readTree("""{"scripts":["script_cred"]}"""))
            assertThat(byMethod.getValue(MsgQuery.METHOD_QUERY_LEDGER_STATE_UTXO).path("params"))
                .isEqualTo(mapper.readTree("""{}"""))
            assertThat(byMethod.getValue(MsgQuery.METHOD_QUERY_LEDGER_STATE_GOVERNANCE_PROPOSALS).path("params"))
                .isEqualTo(mapper.readTree("""{}"""))
            assertThat(byMethod.getValue(MsgNextTransaction.METHOD_NAME).path("params"))
                .isEqualTo(mapper.readTree("""{}"""))
            assertThat(
                byMethod
                    .getValue(MsgEvaluateTx.METHOD_EVALUATE_TX)
                    .path("params")
                    .path("additionalUtxo")
                    .size(),
            ).isEqualTo(1)
        }

    private data class VectorRecord(
        val suite: String,
        val file: String,
        val normalizedJson: String,
    )

    private fun loadBundledVectors(): List<VectorRecord> {
        val stream = checkNotNull(javaClass.getResourceAsStream("/vectors/ogmios_v7_vectors.jsonl"))
        return stream.bufferedReader().useLines { lines ->
            lines
                .filter { it.isNotBlank() }
                .map { line ->
                    val root = mapper.readTree(line)
                    val suite = root.path("suite").textValue()
                    val file = root.path("file").textValue()
                    val vector = root.path("vector") as ObjectNode
                    if (vector.path("id").isNull || vector.path("id").isMissingNode) {
                        vector.put("id", "$suite/$file")
                    }
                    VectorRecord(
                        suite = suite,
                        file = file,
                        normalizedJson = mapper.writeValueAsString(vector),
                    )
                }.toList()
        }
    }

    private fun deepNativeScript(depth: Int): String =
        buildString {
            repeat(depth) { append("""{"clause":"all","from":[""") }
            append("""{"clause":"signature","from":"ba386209c0f81f9570b6feb45cedc2649144440157677c720bfd314a"}""")
            repeat(depth) { append("]}") }
        }

    private fun assertDeepSignature(
        root: JsonNode,
        depth: Int
    ) {
        var node = root
        repeat(depth) {
            assertThat(node.path("clause").textValue()).isEqualTo("all")
            node = node.path("from")[0]
        }
        assertThat(node.path("clause").textValue()).isEqualTo("signature")
        assertThat(node.path("from").textValue())
            .isEqualTo("ba386209c0f81f9570b6feb45cedc2649144440157677c720bfd314a")
    }

    private suspend fun withLoopbackWsServer(
        receivedRequests: ConcurrentLinkedQueue<JsonNode>,
        cannedByMethod: Map<String, ObjectNode>,
        block: suspend (Int) -> Unit,
    ) {
        ServerSocket(0).use { server ->
            val acceptThread =
                thread(isDaemon = true) {
                    while (!server.isClosed) {
                        val socket =
                            try {
                                server.accept()
                            } catch (_: Exception) {
                                break
                            }
                        thread(isDaemon = true) {
                            socket.use { client ->
                                val input = DataInputStream(client.getInputStream())
                                val output = client.getOutputStream()
                                val headers = mutableMapOf<String, String>()
                                val lineBuilder = StringBuilder()
                                while (true) {
                                    val b = input.read()
                                    if (b == -1) return@use
                                    if (b == '\n'.code) {
                                        val line = lineBuilder.toString().trimEnd('\r')
                                        lineBuilder.clear()
                                        if (line.isEmpty()) break
                                        val colon = line.indexOf(':')
                                        if (colon > 0) {
                                            headers[line.substring(0, colon).trim().lowercase()] =
                                                line.substring(colon + 1).trim()
                                        }
                                    } else {
                                        lineBuilder.append(b.toChar())
                                    }
                                }
                                val wsKey = headers["sec-websocket-key"] ?: return@use
                                val acceptKey =
                                    Base64.getEncoder().encodeToString(
                                        MessageDigest
                                            .getInstance("SHA-1")
                                            .digest("${wsKey}258EAFA5-E914-47DA-95CA-C5AB0DC85B11".toByteArray(StandardCharsets.US_ASCII)),
                                    )
                                val handshake =
                                    "HTTP/1.1 101 Switching Protocols\r\n" +
                                        "Upgrade: websocket\r\n" +
                                        "Connection: Upgrade\r\n" +
                                        "Sec-WebSocket-Accept: $acceptKey\r\n\r\n"
                                output.write(handshake.toByteArray(StandardCharsets.US_ASCII))
                                output.flush()

                                while (!client.isClosed) {
                                    val b0 = input.read()
                                    if (b0 == -1) break
                                    val opcode = b0 and 0x0F
                                    val b1 = input.read()
                                    if (b1 == -1) break
                                    val masked = (b1 and 0x80) != 0
                                    var length = (b1 and 0x7F).toLong()
                                    if (length == 126L) {
                                        length = input.readUnsignedShort().toLong()
                                    } else if (length == 127L) {
                                        length = input.readLong()
                                    }
                                    val mask = ByteArray(4)
                                    if (masked) {
                                        input.readFully(mask)
                                    }
                                    val payload = ByteArray(length.toInt())
                                    input.readFully(payload)
                                    if (masked) {
                                        for (i in payload.indices) {
                                            payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                                        }
                                    }
                                    when (opcode) {
                                        0x8 -> {
                                            writeWsFrame(output, 0x8, ByteArray(0))
                                            break
                                        }

                                        0x9 -> {
                                            writeWsFrame(output, 0xA, payload)
                                        }

                                        0x1 -> {
                                            val reqNode = mapper.readTree(String(payload, StandardCharsets.UTF_8))
                                            receivedRequests.add(reqNode)
                                            val method = reqNode.path("method").textValue()
                                            val reply = cannedByMethod.getValue(method).deepCopy()
                                            reply.set<JsonNode>("id", reqNode.get("id"))
                                            val replyBytes = mapper.writeValueAsBytes(reply)
                                            writeWsFrame(output, 0x1, replyBytes)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            try {
                block(server.localPort)
            } finally {
                server.close()
                acceptThread.join(1_000)
            }
        }
    }

    private fun writeWsFrame(
        output: OutputStream,
        opcode: Int,
        payload: ByteArray,
    ) {
        output.write(0x80 or opcode)
        when {
            payload.size < 126 -> {
                output.write(payload.size)
            }

            payload.size <= 0xFFFF -> {
                output.write(126)
                output.write((payload.size ushr 8) and 0xFF)
                output.write(payload.size and 0xFF)
            }

            else -> {
                output.write(127)
                val len = payload.size.toLong()
                for (shift in 56 downTo 0 step 8) {
                    output.write(((len ushr shift) and 0xFF).toInt())
                }
            }
        }
        output.write(payload)
        output.flush()
    }
}
