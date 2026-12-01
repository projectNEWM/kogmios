package io.newm.kogmios.schema

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException
import com.google.common.truth.Truth.assertThat
import io.newm.kogmios.createStateQueryClient
import io.newm.kogmios.protocols.adapters.OgmiosClientAdapters
import io.newm.kogmios.protocols.adapters.asConwayOrNull
import io.newm.kogmios.protocols.adapters.asDijkstraOrNull
import io.newm.kogmios.protocols.adapters.cardanoEra
import io.newm.kogmios.protocols.adapters.cardanoNetwork
import io.newm.kogmios.protocols.adapters.conwayGenesisConfig
import io.newm.kogmios.protocols.adapters.credentialOrigin
import io.newm.kogmios.protocols.adapters.dijkstraGenesisConfig
import io.newm.kogmios.protocols.adapters.genesisEra
import io.newm.kogmios.protocols.adapters.inputSource
import io.newm.kogmios.protocols.adapters.languageName
import io.newm.kogmios.protocols.adapters.nestedSubTransactions
import io.newm.kogmios.protocols.adapters.plutusLanguage
import io.newm.kogmios.protocols.adapters.plutusV4CostModel
import io.newm.kogmios.protocols.adapters.redeemerPurpose
import io.newm.kogmios.protocols.adapters.referenceScriptLimits
import io.newm.kogmios.protocols.adapters.transactionsOrEmpty
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.MsgEvaluateTxResponse
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.messages.MsgNextTransactionResponse
import io.newm.kogmios.protocols.messages.MsgQueryGenesisConfigResponse
import io.newm.kogmios.protocols.messages.MsgQueryProtocolParametersResponse
import io.newm.kogmios.protocols.messages.OgmiosSchemaMetadata
import io.newm.kogmios.protocols.model.AccountBalanceInterval
import io.newm.kogmios.protocols.model.AccountBalanceIntervalAtLeast
import io.newm.kogmios.protocols.model.AccountBalanceIntervalAtMost
import io.newm.kogmios.protocols.model.AccountBalanceIntervalUnknown
import io.newm.kogmios.protocols.model.AccountBalanceIntervalWithin
import io.newm.kogmios.protocols.model.Block
import io.newm.kogmios.protocols.model.BlockPraos
import io.newm.kogmios.protocols.model.BlockUnknown
import io.newm.kogmios.protocols.model.CardanoEra
import io.newm.kogmios.protocols.model.CardanoNetwork
import io.newm.kogmios.protocols.model.Certificate
import io.newm.kogmios.protocols.model.CertificateUnknown
import io.newm.kogmios.protocols.model.ConstitutionalCommitteeDelegate
import io.newm.kogmios.protocols.model.ConstitutionalCommitteeDelegateUnknown
import io.newm.kogmios.protocols.model.ConwayGenesisProtocolParameters
import io.newm.kogmios.protocols.model.CredentialOrigin
import io.newm.kogmios.protocols.model.DelegateRepresentative
import io.newm.kogmios.protocols.model.DelegateRepresentativeSummary
import io.newm.kogmios.protocols.model.DelegateRepresentativeSummaryRegistered
import io.newm.kogmios.protocols.model.DelegateRepresentativeSummaryUnknown
import io.newm.kogmios.protocols.model.DelegateRepresentativeUnknown
import io.newm.kogmios.protocols.model.EraSummary
import io.newm.kogmios.protocols.model.GenesisEra
import io.newm.kogmios.protocols.model.GovernanceAction
import io.newm.kogmios.protocols.model.GovernanceActionUnknown
import io.newm.kogmios.protocols.model.GovernanceVoter
import io.newm.kogmios.protocols.model.GovernanceVoterUnknown
import io.newm.kogmios.protocols.model.InputSource
import io.newm.kogmios.protocols.model.PlutusLanguage
import io.newm.kogmios.protocols.model.ProposedProtocolParameters
import io.newm.kogmios.protocols.model.RedeemerPurpose
import io.newm.kogmios.protocols.model.RelayResult
import io.newm.kogmios.protocols.model.RelayResultUnknown
import io.newm.kogmios.protocols.model.Script
import io.newm.kogmios.protocols.model.ScriptPlutusV4
import io.newm.kogmios.protocols.model.ScriptPurpose
import io.newm.kogmios.protocols.model.ScriptPurposeGuard
import io.newm.kogmios.protocols.model.ScriptPurposeUnknown
import io.newm.kogmios.protocols.model.ScriptUnknown
import io.newm.kogmios.protocols.model.Tx
import io.newm.kogmios.protocols.model.Vote
import io.newm.kogmios.protocols.model.Voter
import io.newm.kogmios.protocols.model.VoterUnknown
import io.newm.kogmios.protocols.model.VotingPeriod
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.protocols.model.fault.InvalidHardForkVersionBumpFault
import io.newm.kogmios.protocols.model.fault.QueryLedgerStateEraMismatchFault
import io.newm.kogmios.protocols.model.fault.UnknownFault
import io.newm.kogmios.protocols.model.result.AlonzoGenesisConfigResult
import io.newm.kogmios.protocols.model.result.ByronGenesisConfigResult
import io.newm.kogmios.protocols.model.result.ConwayGenesisConfigResult
import io.newm.kogmios.protocols.model.result.DijkstraGenesisConfigResult
import io.newm.kogmios.protocols.model.result.GenesisConfigResult
import io.newm.kogmios.protocols.model.result.ProtocolParametersResult
import io.newm.kogmios.protocols.model.result.RollBackward
import io.newm.kogmios.protocols.model.result.RollForward
import io.newm.kogmios.protocols.model.result.ShelleyGenesisConfigResult
import io.newm.kogmios.protocols.model.result.UnknownGenesisConfigResult
import io.newm.kogmios.serializers.OgmiosJson
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.math.BigInteger
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.apache.commons.numbers.fraction.BigFraction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class OgmiosV7SchemaGenerationTest {
    private val mapper = OgmiosJson.mapper
    private val strictMapper = OgmiosJson.strictMapper

    @Test
    fun `pinned v7_0_0 schemas match generated metadata and exclude experimental leios`() {
        val cardanoFile = File("schema/v7.0.0/cardano.json")
        val ogmiosFile = File("schema/v7.0.0/ogmios.json")
        assertThat(cardanoFile.isFile).isTrue()
        assertThat(ogmiosFile.isFile).isTrue()

        val cardanoRoot = mapper.readTree(cardanoFile)
        val ogmiosRoot = mapper.readTree(ogmiosFile)

        val cardanoDefs =
            cardanoRoot
                .get("definitions")
                .fieldNames()
                .asSequence()
                .toSet()
        val ogmiosDefs =
            ogmiosRoot
                .get("definitions")
                .fieldNames()
                .asSequence()
                .toSet()
        val ogmiosMessages =
            ogmiosRoot
                .get("properties")
                .fieldNames()
                .asSequence()
                .toSet()

        assertThat(OgmiosSchemaMetadata.OGMIOS_VERSION).isEqualTo("7.0.0")
        assertThat(OgmiosSchemaMetadata.CARDANO_DEFINITIONS).isEqualTo(cardanoDefs)
        assertThat(OgmiosSchemaMetadata.OGMIOS_DEFINITIONS).isEqualTo(ogmiosDefs)
        assertThat(OgmiosSchemaMetadata.OGMIOS_RPC_MESSAGES).isEqualTo(ogmiosMessages)
        assertThat(OgmiosSchemaMetadata.CARDANO_DEFINITIONS.any { it.contains("leios", ignoreCase = true) }).isFalse()

        val generatedRoot = File("build/generated/source/ogmios/main/kotlin")
        assertThat(generatedRoot.isDirectory).isTrue()
        val generatedFiles =
            generatedRoot
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .toList()
        assertThat(generatedFiles).hasSize(18)
        generatedFiles.forEach { file ->
            assertThat(file.readLines().first()).startsWith("// GENERATED BY generateOgmiosModels")
        }
    }

    @Test
    fun `empty-output NextBlockResponse vectors 003 005 023 027 and 048 deserialize cleanly under strict checks`() {
        val targetVectors = listOf("003.json", "005.json", "023.json", "027.json", "048.json")
        for (fileName in targetVectors) {
            val raw = readVector("NextBlockResponse/$fileName")
            val rawTree = strictMapper.readTree(raw)
            val rawBlock = rawTree.path("result").path("block")
            val rawTransactions = rawBlock.path("transactions")
            assertThat(rawTransactions.isArray).isTrue()
            assertThat(rawTransactions.any { tx -> !tx.has("outputs") }).isTrue()

            val decoded = OgmiosClientAdapters.decodeNextBlockResponse(raw, strict = true)
            assertThat(decoded).isInstanceOf(MsgNextBlockResponse::class.java)
            val rollForward = (decoded as MsgNextBlockResponse).result as RollForward
            val txs = rollForward.block.transactionsOrEmpty
            assertThat(txs).isNotEmpty()
            assertThat(txs.any { it.outputs.isEmpty() }).isTrue()
        }
    }

    @Test
    fun `all 50 NextBlockResponse vectors deserialize and round-trip under strict property checks`() {
        val vectorNames = (0 until 50).map { "%03d.json".format(it) }
        for (fileName in vectorNames) {
            val raw = readVector("NextBlockResponse/$fileName")
            val decoded = OgmiosClientAdapters.decodeNextBlockResponse(raw, strict = true)
            assertThat(decoded).isInstanceOf(MsgNextBlockResponse::class.java)
            val result = (decoded as MsgNextBlockResponse).result
            when (result) {
                is RollForward -> {
                    assertThat(result.block.cardanoEra).isNotInstanceOf(CardanoEra.Unknown::class.java)
                    val reencoded = strictMapper.writeValueAsString(result)
                    val reparsed = strictMapper.readValue(reencoded, RollForward::class.java)
                    assertThat(reparsed).isEqualTo(result)
                }

                is RollBackward -> {
                    val reencoded = strictMapper.writeValueAsString(result)
                    val reparsed = strictMapper.readValue(reencoded, RollBackward::class.java)
                    assertThat(reparsed).isEqualTo(result)
                }
            }
        }
    }

    @Test
    fun `all 30 QueryLedgerStateProtocolParameters vectors preserve reference script limits and plutus v4 under strict checks`() {
        val vectorNames = (0 until 30).map { "%03d.json".format(it) }
        var successCount = 0
        var errorCount = 0
        var maxRefTxChecked = 0
        var maxRefBlockChecked = 0
        var plutusV4Checked = 0

        for (fileName in vectorNames) {
            val raw = readVector("QueryLedgerStateProtocolParameters/$fileName")
            val rawTree = strictMapper.readTree(raw)
            val decoded = OgmiosClientAdapters.decodeProtocolParametersResponse(raw, strict = true)

            if (rawTree.has("error")) {
                errorCount++
                assertThat(decoded).isInstanceOf(JsonRpcErrorResponse::class.java)
                val fault = (decoded as JsonRpcErrorResponse).error
                assertThat(fault).isInstanceOf(QueryLedgerStateEraMismatchFault::class.java)
                assertThat(fault.code).isEqualTo(2001L)
            } else {
                successCount++
                assertThat(decoded).isInstanceOf(MsgQueryProtocolParametersResponse::class.java)
                val params = (decoded as MsgQueryProtocolParametersResponse).result
                val resultNode = rawTree.path("result")

                if (resultNode.has("maxReferenceScriptsSizePerTransaction")) {
                    maxRefTxChecked++
                    val expectedBytes =
                        resultNode
                            .path("maxReferenceScriptsSizePerTransaction")
                            .path("bytes")
                            .bigIntegerValue()
                    assertThat(params.maxReferenceScriptsSizePerTransaction?.bytes).isEqualTo(expectedBytes)
                    assertThat(params.referenceScriptLimits.first?.bytes).isEqualTo(expectedBytes)
                } else {
                    assertThat(params.maxReferenceScriptsSizePerTransaction).isNull()
                }

                if (resultNode.has("maxReferenceScriptsSizePerBlock")) {
                    maxRefBlockChecked++
                    val expectedBytes =
                        resultNode
                            .path("maxReferenceScriptsSizePerBlock")
                            .path("bytes")
                            .bigIntegerValue()
                    assertThat(params.maxReferenceScriptsSizePerBlock?.bytes).isEqualTo(expectedBytes)
                    assertThat(params.referenceScriptLimits.second?.bytes).isEqualTo(expectedBytes)
                } else {
                    assertThat(params.maxReferenceScriptsSizePerBlock).isNull()
                }

                val rawPlutusV4 = resultNode.path("plutusCostModels").get("plutus:v4")
                if (rawPlutusV4 != null && rawPlutusV4.isArray) {
                    plutusV4Checked++
                    val expectedCosts = rawPlutusV4.map { it.bigIntegerValue() }
                    assertThat(params.plutusCostModels?.plutusV4).isEqualTo(expectedCosts)
                    assertThat(params.plutusV4CostModel).isEqualTo(expectedCosts)
                }

                val reencoded = strictMapper.writeValueAsString(params)
                val reparsed = strictMapper.readValue(reencoded, ProtocolParametersResult::class.java)
                assertThat(reparsed).isEqualTo(params)
            }
        }

        assertThat(successCount).isEqualTo(27)
        assertThat(errorCount).isEqualTo(3)
        assertThat(maxRefTxChecked).isGreaterThan(0)
        assertThat(plutusV4Checked).isGreaterThan(0)

        // Verify per-block limit and Plutus V4 preservation on active, proposed, and Conway genesis parameter models
        val sampleParams =
            strictMapper
                .readValue(
                    readVector("QueryLedgerStateProtocolParameters/002.json"),
                    JsonNode::class.java,
                ).path("result")
        val enrichedNode = sampleParams.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>()
        enrichedNode.putObject("maxReferenceScriptsSizePerTransaction").put("bytes", 204800)
        enrichedNode.putObject("maxReferenceScriptsSizePerBlock").put("bytes", 1048576)
        val enrichedParams = strictMapper.treeToValue(enrichedNode, ProtocolParametersResult::class.java)
        assertThat(enrichedParams.maxReferenceScriptsSizePerTransaction?.bytes).isEqualTo(BigInteger.valueOf(204800))
        assertThat(enrichedParams.maxReferenceScriptsSizePerBlock?.bytes).isEqualTo(BigInteger.valueOf(1048576))
        val enrichedRoundTrip = strictMapper.readTree(strictMapper.writeValueAsString(enrichedParams))
        assertThat(enrichedRoundTrip.path("maxReferenceScriptsSizePerBlock").path("bytes").intValue()).isEqualTo(1048576)

        val proposed =
            strictMapper.readValue(
                """{"maxReferenceScriptsSizePerTransaction":{"bytes":16384},"maxReferenceScriptsSizePerBlock":{"bytes":65536},"plutusCostModels":{"plutus:v4":[10,20,30]}}""",
                ProposedProtocolParameters::class.java,
            )
        assertThat(proposed.maxReferenceScriptsSizePerTransaction?.bytes).isEqualTo(BigInteger.valueOf(16384))
        assertThat(proposed.maxReferenceScriptsSizePerBlock?.bytes).isEqualTo(BigInteger.valueOf(65536))
        assertThat(proposed.plutusCostModels?.plutusV4)
            .containsExactly(
                BigInteger.valueOf(10),
                BigInteger.valueOf(20),
                BigInteger.valueOf(30),
            ).inOrder()

        // Verify strictMapper fails on unmapped unknown properties
        val driftedNode = sampleParams.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>()
        driftedNode.put("unexpectedUnmappedUpstreamProperty", 123)
        assertThrows<UnrecognizedPropertyException> {
            strictMapper.treeToValue(driftedNode, ProtocolParametersResult::class.java)
        }
    }

    @Test
    fun `StateQueryClient genesisConfig supports Dijkstra and Conway queries over WebSocket and all genesis vectors`() =
        runBlocking {
            val dijkstraResponseJson =
                """
                {
                  "jsonrpc": "2.0",
                  "method": "queryNetwork/genesisConfiguration",
                  "result": {
                    "era": "dijkstra",
                    "maxReferenceScriptsSizePerTransaction": { "bytes": 204800 },
                    "maxReferenceScriptsSizePerBlock": { "bytes": 1048576 },
                    "minFeeReferenceScripts": {
                      "range": 25600,
                      "multiplier": 1.2
                    }
                  },
                  "id": "__ID__"
                }
                """.trimIndent()
            val conwayVectorTree =
                strictMapper.readTree(readVector("QueryNetworkGenesisConfiguration_conway/000.json"))
            val conwayResultJson = strictMapper.writeValueAsString(conwayVectorTree.path("result"))

            val observedRequests = mutableListOf<JsonNode>()
            withLocalOgmiosWebSocketServer(
                responder = { requestText ->
                    val req = strictMapper.readTree(requestText)
                    synchronized(observedRequests) {
                        observedRequests.add(req)
                    }
                    val id = req.path("id").asText()
                    val era = req.path("params").path("era").asText()
                    when (era) {
                        "dijkstra" -> {
                            dijkstraResponseJson.replace("__ID__", id)
                        }

                        "conway" -> {
                            """{"jsonrpc":"2.0","method":"queryNetwork/genesisConfiguration","result":$conwayResultJson,"id":"$id"}"""
                        }

                        else -> {
                            error("Unexpected genesis era request: $era")
                        }
                    }
                }
            ) { port ->
                createStateQueryClient(
                    websocketHost = "127.0.0.1",
                    websocketPort = port,
                    secure = false,
                ).use { client ->
                    assertThat(client.connect()).isTrue()

                    val dijkstraMsg: MsgQueryGenesisConfigResponse = client.genesisConfig(GenesisEra.DIJKSTRA)
                    val dijkstra = dijkstraMsg.result.asDijkstraOrNull()
                    assertThat(dijkstra).isNotNull()
                    assertThat(dijkstra!!.era).isEqualTo("dijkstra")
                    assertThat(dijkstra.genesisEra).isEqualTo(GenesisEra.DIJKSTRA)
                    assertThat(dijkstra.maxReferenceScriptsSizePerTransaction.bytes)
                        .isEqualTo(BigInteger.valueOf(204_800))
                    assertThat(dijkstra.maxReferenceScriptsSizePerBlock.bytes)
                        .isEqualTo(BigInteger.valueOf(1_048_576))
                    assertThat(dijkstra.minFeeReferenceScripts.range).isEqualTo(25_600L)
                    assertThat(dijkstra.minFeeReferenceScripts.multiplier).isEqualTo(1.2)

                    val conway: ConwayGenesisConfigResult = client.conwayGenesisConfig()
                    assertThat(conway.era).isEqualTo("conway")
                    assertThat(conway.genesisEra).isEqualTo(GenesisEra.CONWAY)
                    assertThat(conway.asConwayOrNull()).isEqualTo(conway)

                    val dijkstraDirect: DijkstraGenesisConfigResult = client.dijkstraGenesisConfig()
                    assertThat(dijkstraDirect).isEqualTo(dijkstra)
                }
            }

            assertThat(observedRequests.map { it.path("params").path("era").asText() })
                .containsExactly("dijkstra", "conway", "dijkstra")
                .inOrder()

            // Verify all Conway, Alonzo, Shelley genesis vectors and Byron genesis under strictMapper
            (0 until 10).forEach { idx ->
                val raw = readVector("QueryNetworkGenesisConfiguration_conway/%03d.json".format(idx))
                val resp = OgmiosClientAdapters.decodeGenesisConfigResponse(raw, strict = true) as MsgQueryGenesisConfigResponse
                val result = resp.result as ConwayGenesisConfigResult
                val roundTrip = strictMapper.readValue(strictMapper.writeValueAsString(result), ConwayGenesisProtocolParameters::class.java.let { GenesisConfigResult::class.java })
                assertThat(roundTrip).isEqualTo(result)
            }
            (0 until 20).forEach { idx ->
                val raw = readVector("QueryNetworkGenesisConfiguration_alonzo/%03d.json".format(idx))
                val resp = OgmiosClientAdapters.decodeGenesisConfigResponse(raw, strict = true) as MsgQueryGenesisConfigResponse
                val result = resp.result as AlonzoGenesisConfigResult
                val roundTrip = strictMapper.readValue(strictMapper.writeValueAsString(result), GenesisConfigResult::class.java)
                assertThat(roundTrip).isEqualTo(result)
            }
            (0 until 10).forEach { idx ->
                val raw = readVector("QueryNetworkGenesisConfiguration_shelley/%03d.json".format(idx))
                val resp = OgmiosClientAdapters.decodeGenesisConfigResponse(raw, strict = true) as MsgQueryGenesisConfigResponse
                assertThat(resp.result).isInstanceOf(ShelleyGenesisConfigResult::class.java)
            }

            val byronParametersJson =
                strictMapper.writeValueAsString(
                    strictMapper.readTree(readVector("QueryLedgerStateProtocolParameters/002.json")).path("result"),
                )
            val byronJson =
                """
                {
                  "era": "byron",
                  "genesisKeyHashes": ["k1"],
                  "genesisDelegations": {},
                  "startTime": "2017-09-23T21:44:51Z",
                  "initialFunds": {"addr1": {"ada": {"lovelace": 100}}},
                  "initialVouchers": {},
                  "securityParameter": 2160,
                  "networkMagic": 764824073,
                  "updatableParameters": $byronParametersJson
                }
                """.trimIndent()
            val byron = strictMapper.readValue(byronJson, GenesisConfigResult::class.java)
            assertThat(byron).isInstanceOf(ByronGenesisConfigResult::class.java)
        }

    @Test
    fun `Dijkstra transactions nested subTransactions Plutus V4 and mempool and eval vectors parse strictly`() {
        val dijkstraTxJson =
            """
            {
              "id": "1111111111111111111111111111111111111111111111111111111111111111",
              "spends": "inputs",
              "inputs": [{"transaction": {"id": "2222222222222222222222222222222222222222222222222222222222222222"}, "index": 0}],
              "credits": {"stake_test1uq": {"ada": {"lovelace": 2500000}}},
              "fee": {"ada": {"lovelace": 180000}},
              "guards": ["aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"],
              "treasury": {
                "value": {"ada": {"lovelace": 1000000000}},
                "donation": {"ada": {"lovelace": 5000000}}
              },
              "accountBalanceIntervals": [
                {"from": "verificationKey", "credential": "c1", "atLeast": {"ada": {"lovelace": 100}}},
                {"from": "script", "credential": "c2", "atMost": {"ada": {"lovelace": 500}}},
                {"from": "script", "credential": "c3", "atLeast": {"ada": {"lovelace": 10}}, "atMost": {"ada": {"lovelace": 90}}}
              ],
              "scripts": {
                "s4": {"language": "plutus:v4", "cbor": "4d01000033222220051200120011"}
              },
              "signatories": [],
              "redeemers": [
                {
                  "redeemer": "d87980",
                  "executionUnits": {"memory": 1000, "cpu": 50000},
                  "validator": {
                    "purpose": "guard",
                    "index": 0
                  }
                }
              ],
              "subTransactions": [
                {
                  "id": "3333333333333333333333333333333333333333333333333333333333333333",
                  "inputs": [],
                  "credits": {"stake_test1ur": {"ada": {"lovelace": 500000}}},
                  "guards": ["bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"],
                  "topLevelGuards": [
                    {"from": "script", "credential": "cccccccccccccccccccccccccccccccccccccccccccccccccccccccc", "datum": "d87980"}
                  ],
                  "treasury": {"donation": {"ada": {"lovelace": 100000}}},
                  "accountBalanceIntervals": [
                    {"from": "verificationKey", "credential": "c4", "atLeast": {"ada": {"lovelace": 1}}}
                  ],
                  "signatories": []
                }
              ]
            }
            """.trimIndent()

        val tx = strictMapper.readValue(dijkstraTxJson, Tx::class.java)
        assertThat(tx.outputs).isEmpty()
        assertThat(
            tx.credits
                ?.getValue("stake_test1uq")
                ?.ada
                ?.lovelace
        ).isEqualTo(BigInteger.valueOf(2_500_000))
        assertThat(tx.guards).containsExactly("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
        assertThat(
            tx.treasury
                ?.value
                ?.ada
                ?.lovelace
        ).isEqualTo(BigInteger.valueOf(1_000_000_000))
        assertThat(
            tx.treasury
                ?.donation
                ?.ada
                ?.lovelace
        ).isEqualTo(BigInteger.valueOf(5_000_000))
        val intervals = tx.accountBalanceIntervals!!
        assertThat(intervals).hasSize(3)
        assertThat(intervals[0]).isInstanceOf(AccountBalanceIntervalAtLeast::class.java)
        assertThat(intervals[1]).isInstanceOf(AccountBalanceIntervalAtMost::class.java)
        assertThat(intervals[2]).isInstanceOf(AccountBalanceIntervalWithin::class.java)
        val scriptV4 = tx.scripts?.getValue("s4")
        assertThat(scriptV4).isInstanceOf(ScriptPlutusV4::class.java)
        assertThat(scriptV4?.languageName).isEqualTo("plutus:v4")
        assertThat(scriptV4?.plutusLanguage).isEqualTo(PlutusLanguage.PLUTUS_V4)
        assertThat(tx.inputSource).isEqualTo(InputSource.INPUTS)
        assertThat(tx.cardanoNetwork).isNull()
        val guardRedeemerValidator = tx.redeemers!!.single().validator
        assertThat(guardRedeemerValidator.purpose).isEqualTo("guard")
        assertThat(guardRedeemerValidator.redeemerPurpose).isEqualTo(RedeemerPurpose.GUARD)
        assertThat(guardRedeemerValidator.index).isEqualTo(0)

        val guardScriptPurpose =
            strictMapper.readValue(
                """{"purpose":"guard","script":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}""",
                ScriptPurpose::class.java,
            )
        assertThat(guardScriptPurpose).isInstanceOf(ScriptPurposeGuard::class.java)
        assertThat((guardScriptPurpose as ScriptPurposeGuard).script)
            .isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")

        val subTx = tx.nestedSubTransactions.single()
        assertThat(subTx.outputs).isEmpty()
        assertThat(subTx.topLevelGuards!!.single().datum).isEqualTo("d87980")
        assertThat(subTx.topLevelGuards.single().credentialOrigin).isEqualTo(CredentialOrigin.SCRIPT)

        val eraSummaryOpenJson =
            """{"start":{"time":{"seconds":0},"slot":0,"epoch":0},"parameters":{"epochLength":432000,"slotLength":{"milliseconds":1000}}}"""
        val eraSummaryOpen = strictMapper.readValue(eraSummaryOpenJson, EraSummary::class.java)
        assertThat(eraSummaryOpen.end).isNull()

        val roundTripTx = strictMapper.readValue(strictMapper.writeValueAsString(tx), Tx::class.java)
        assertThat(roundTripTx).isEqualTo(tx)

        // Verify all NextTransactionResponse (10) and EvaluateTransactionResponse (50) vectors strictly
        (0 until 10).forEach { idx ->
            val raw = readVector("NextTransactionResponse/%03d.json".format(idx))
            val decoded = OgmiosClientAdapters.decodeNextTransactionResponse(raw, strict = true)
            assertThat(decoded).isAnyOf(
                decoded.takeIf { it is MsgNextTransactionResponse },
                decoded.takeIf { it is JsonRpcErrorResponse },
            )
        }
        (0 until 50).forEach { idx ->
            val raw = readVector("EvaluateTransactionResponse/%03d.json".format(idx))
            val decoded = OgmiosClientAdapters.decodeEvaluateTransactionResponse(raw, strict = true)
            assertThat(decoded).isAnyOf(
                decoded.takeIf { it is MsgEvaluateTxResponse },
                decoded.takeIf { it is JsonRpcErrorResponse },
            )
        }
    }

    @Test
    fun `synthetic unknown block script certificate governance and era discriminators preserve raw JSON`() {
        val blockJson =
            """{"type":"leiosEndorsement","era":"leios","id":"b99","ancestor":"b98","height":777,"endorsementCert":{"quorum":42}}"""
        val unknownBlock = strictMapper.readValue(blockJson, Block::class.java)
        assertThat(unknownBlock).isInstanceOf(BlockUnknown::class.java)
        val blockFallback = unknownBlock as BlockUnknown
        assertThat(blockFallback.type).isEqualTo("leiosEndorsement")
        assertThat(blockFallback.cardanoEra).isInstanceOf(CardanoEra.Unknown::class.java)
        assertThat(blockFallback.raw).isEqualTo(strictMapper.readTree(blockJson))
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownBlock)))
            .isEqualTo(strictMapper.readTree(blockJson))

        val scriptJson = """{"language":"plutus:v5","cbor":"cafebabe","futureOption":true}"""
        val unknownScript = strictMapper.readValue(scriptJson, Script::class.java)
        assertThat(unknownScript).isInstanceOf(ScriptUnknown::class.java)
        assertThat((unknownScript as ScriptUnknown).language).isEqualTo("plutus:v5")
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownScript)))
            .isEqualTo(strictMapper.readTree(scriptJson))

        val certJson = """{"type":"leiosPoolEndorserRegistration","endorserKey":"ek1","epoch":600}"""
        val unknownCert = strictMapper.readValue(certJson, Certificate::class.java)
        assertThat(unknownCert).isInstanceOf(CertificateUnknown::class.java)
        assertThat((unknownCert as CertificateUnknown).type).isEqualTo("leiosPoolEndorserRegistration")
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownCert)))
            .isEqualTo(strictMapper.readTree(certJson))

        val ccDelegateJson = """{"status":"rotating","nextKey":"nk1"}"""
        val unknownCcDelegate = strictMapper.readValue(ccDelegateJson, ConstitutionalCommitteeDelegate::class.java)
        assertThat(unknownCcDelegate).isInstanceOf(ConstitutionalCommitteeDelegateUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownCcDelegate)))
            .isEqualTo(strictMapper.readTree(ccDelegateJson))

        val govActionJson = """{"type":"consensusPipelineUpdate","stages":4}"""
        val unknownGovAction = strictMapper.readValue(govActionJson, GovernanceAction::class.java)
        assertThat(unknownGovAction).isInstanceOf(GovernanceActionUnknown::class.java)
        assertThat((unknownGovAction as GovernanceActionUnknown).type).isEqualTo("consensusPipelineUpdate")
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownGovAction)))
            .isEqualTo(strictMapper.readTree(govActionJson))

        val govVoterJson = """{"role":"securityCouncil","id":"sc1"}"""
        val unknownGovVoter = strictMapper.readValue(govVoterJson, GovernanceVoter::class.java)
        assertThat(unknownGovVoter).isInstanceOf(GovernanceVoterUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownGovVoter)))
            .isEqualTo(strictMapper.readTree(govVoterJson))

        val voterJson = """{"role":"securityCouncil","id":"sc1"}"""
        val unknownVoter = strictMapper.readValue(voterJson, Voter::class.java)
        assertThat(unknownVoter).isInstanceOf(VoterUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownVoter)))
            .isEqualTo(strictMapper.readTree(voterJson))

        val purposeJson = """{"purpose":"endorse","pipeline":1}"""
        val unknownPurpose = strictMapper.readValue(purposeJson, ScriptPurpose::class.java)
        assertThat(unknownPurpose).isInstanceOf(ScriptPurposeUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownPurpose)))
            .isEqualTo(strictMapper.readTree(purposeJson))

        val drepJson = """{"type":"automatedCouncil","policy":"p1"}"""
        val unknownDrep = strictMapper.readValue(drepJson, DelegateRepresentative::class.java)
        assertThat(unknownDrep).isInstanceOf(DelegateRepresentativeUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownDrep)))
            .isEqualTo(strictMapper.readTree(drepJson))

        val relayJson = """{"type":"quicEndpoint","uri":"quic://relay.example.org:4433"}"""
        val unknownRelay = strictMapper.readValue(relayJson, RelayResult::class.java)
        assertThat(unknownRelay).isInstanceOf(RelayResultUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownRelay)))
            .isEqualTo(strictMapper.readTree(relayJson))

        val intervalJson = """{"from":"script","credential":"c9","exact":{"ada":{"lovelace":50}}}"""
        val unknownInterval = strictMapper.readValue(intervalJson, AccountBalanceInterval::class.java)
        assertThat(unknownInterval).isInstanceOf(AccountBalanceIntervalUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownInterval)))
            .isEqualTo(strictMapper.readTree(intervalJson))

        val genesisJson = """{"era":"leios","endorsementLength":20}"""
        val unknownGenesis = strictMapper.readValue(genesisJson, GenesisConfigResult::class.java)
        assertThat(unknownGenesis).isInstanceOf(UnknownGenesisConfigResult::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownGenesis)))
            .isEqualTo(strictMapper.readTree(genesisJson))

        val unknownCardanoEra = strictMapper.readValue("\"leios\"", CardanoEra::class.java)
        assertThat(unknownCardanoEra).isInstanceOf(CardanoEra.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownCardanoEra)).isEqualTo("\"leios\"")

        val unknownGenesisEra = strictMapper.readValue("\"leios\"", GenesisEra::class.java)
        assertThat(unknownGenesisEra).isInstanceOf(GenesisEra.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownGenesisEra)).isEqualTo("\"leios\"")

        val unknownVote = strictMapper.readValue("\"veto\"", Vote::class.java)
        assertThat(unknownVote).isInstanceOf(Vote.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownVote)).isEqualTo("\"veto\"")

        val unknownPlutusLang = strictMapper.readValue("\"plutus:v5\"", PlutusLanguage::class.java)
        assertThat(unknownPlutusLang).isInstanceOf(PlutusLanguage.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownPlutusLang)).isEqualTo("\"plutus:v5\"")

        val unknownCredOrigin = strictMapper.readValue("\"multisig\"", CredentialOrigin::class.java)
        assertThat(unknownCredOrigin).isInstanceOf(CredentialOrigin.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownCredOrigin)).isEqualTo("\"multisig\"")

        val unknownInputSource = strictMapper.readValue("\"sponsorInputs\"", InputSource::class.java)
        assertThat(unknownInputSource).isInstanceOf(InputSource.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownInputSource)).isEqualTo("\"sponsorInputs\"")

        val unknownNetwork = strictMapper.readValue("\"sancho\"", CardanoNetwork::class.java)
        assertThat(unknownNetwork).isInstanceOf(CardanoNetwork.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownNetwork)).isEqualTo("\"sancho\"")
        assertThat(strictMapper.readValue("\"mainnet\"", CardanoNetwork::class.java)).isEqualTo(CardanoNetwork.MAINNET)

        val unknownVotingPeriod = strictMapper.readValue("\"voteForTwoEpochs\"", VotingPeriod::class.java)
        assertThat(unknownVotingPeriod).isInstanceOf(VotingPeriod.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownVotingPeriod)).isEqualTo("\"voteForTwoEpochs\"")

        val unknownRedeemerPurpose = strictMapper.readValue("\"endorse\"", RedeemerPurpose::class.java)
        assertThat(unknownRedeemerPurpose).isInstanceOf(RedeemerPurpose.Unknown::class.java)
        assertThat(strictMapper.writeValueAsString(unknownRedeemerPurpose)).isEqualTo("\"endorse\"")

        val drepSummaryRegisteredJson =
            """{"type":"registered","id":"drep1","from":"verificationKey","mandate":{"epoch":520},"deposit":{"ada":{"lovelace":500000000}},"stake":{"ada":{"lovelace":1000000000}},"delegators":[{"credential":"cred1","from":"verificationKey"}]}"""
        val drepSummaryRegistered =
            strictMapper.readValue(drepSummaryRegisteredJson, DelegateRepresentativeSummary::class.java)
        assertThat(drepSummaryRegistered).isInstanceOf(DelegateRepresentativeSummaryRegistered::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(drepSummaryRegistered)))
            .isEqualTo(strictMapper.readTree(drepSummaryRegisteredJson))

        val drepSummaryUnknownJson = """{"type":"delegatedCouncil","stake":{"ada":{"lovelace":100}}}"""
        val drepSummaryUnknown =
            strictMapper.readValue(drepSummaryUnknownJson, DelegateRepresentativeSummary::class.java)
        assertThat(drepSummaryUnknown).isInstanceOf(DelegateRepresentativeSummaryUnknown::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(drepSummaryUnknown)))
            .isEqualTo(strictMapper.readTree(drepSummaryUnknownJson))

        val hardForkFaultJson =
            """{"code":3162,"message":"Invalid hard-fork version bump","data":{"proposedVersion":{"major":12,"minor":0},"currentVersion":{"major":10,"minor":2}}}"""
        val hardForkFault = strictMapper.readValue(hardForkFaultJson, Fault::class.java)
        assertThat(hardForkFault).isInstanceOf(InvalidHardForkVersionBumpFault::class.java)
        assertThat((hardForkFault as InvalidHardForkVersionBumpFault).data.proposedVersion.major).isEqualTo(12)

        val faultJson = """{"code":9999,"message":"Future ledger fault","data":{"detail":"preserved"}}"""
        val unknownFault = strictMapper.readValue(faultJson, Fault::class.java)
        assertThat(unknownFault).isInstanceOf(UnknownFault::class.java)
        assertThat(strictMapper.readTree(strictMapper.writeValueAsString(unknownFault)))
            .isEqualTo(strictMapper.readTree(faultJson))
    }

    private fun readVector(relativePath: String): String {
        val stream =
            javaClass.classLoader.getResourceAsStream("vectors/$relativePath")
                ?: error("Missing test vector resource: vectors/$relativePath")
        return stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    }

    private suspend fun <T> withLocalOgmiosWebSocketServer(
        responder: (String) -> String,
        block: suspend (Int) -> T
    ): T {
        ServerSocket(0).use { serverSocket ->
            val worker =
                thread(start = true, isDaemon = true, name = "mock-ogmios-ws") {
                    runCatching {
                        serverSocket.accept().use { socket ->
                            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                            val output = BufferedOutputStream(socket.getOutputStream())
                            performWebSocketHandshake(input, output)
                            while (!socket.isClosed) {
                                val frame = readWebSocketFrame(input) ?: break
                                when (frame.first) {
                                    0x8 -> {
                                        writeWebSocketFrame(output, 0x8, ByteArray(0))
                                        break
                                    }

                                    0x9 -> {
                                        writeWebSocketFrame(output, 0xA, frame.second)
                                    }

                                    0x1 -> {
                                        val reply = responder(String(frame.second, StandardCharsets.UTF_8))
                                        writeWebSocketFrame(output, 0x1, reply.toByteArray(StandardCharsets.UTF_8))
                                    }
                                }
                            }
                        }
                    }
                }
            return try {
                block(serverSocket.localPort)
            } finally {
                runCatching { serverSocket.close() }
                worker.join(2_000)
            }
        }
    }

    private fun performWebSocketHandshake(
        input: DataInputStream,
        output: BufferedOutputStream
    ) {
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readAsciiLine(input)
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
        }
        val key = headers.getValue("sec-websocket-key")
        val acceptSeed = (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(StandardCharsets.US_ASCII)
        val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(acceptSeed))
        val response =
            buildString {
                append("HTTP/1.1 101 Switching Protocols\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Accept: $accept\r\n")
                append("\r\n")
            }
        output.write(response.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    private fun readAsciiLine(input: DataInputStream): String {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1 || b == '\n'.code) break
            if (b != '\r'.code) buffer.write(b)
        }
        return buffer.toString(StandardCharsets.US_ASCII)
    }

    private fun readWebSocketFrame(input: DataInputStream): Pair<Int, ByteArray>? {
        val b0 = input.read()
        if (b0 == -1) return null
        val b1 = input.read()
        if (b1 == -1) return null
        val opcode = b0 and 0x0F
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
        return opcode to payload
    }

    private fun writeWebSocketFrame(
        output: BufferedOutputStream,
        opcode: Int,
        payload: ByteArray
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
