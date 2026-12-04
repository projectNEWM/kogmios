package io.newm.kogmios.serializers

import com.fasterxml.jackson.core.exc.StreamConstraintsException
import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.TreeTraversingParser
import com.google.common.truth.Truth.assertThat
import io.newm.kogmios.protocols.messages.Cbor
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.JsonRpcResponse
import io.newm.kogmios.protocols.messages.MsgAcquire
import io.newm.kogmios.protocols.messages.MsgFindIntersect
import io.newm.kogmios.protocols.messages.MsgNextBlockResponse
import io.newm.kogmios.protocols.messages.MsgNextTransaction
import io.newm.kogmios.protocols.messages.MsgQuery
import io.newm.kogmios.protocols.messages.MsgQueryBlockHeightResponse
import io.newm.kogmios.protocols.messages.MsgQueryProjectedRewardsResponse
import io.newm.kogmios.protocols.messages.MsgQueryUtxoResponse
import io.newm.kogmios.protocols.messages.MsgQueryRewardAccountSummariesResponse
import io.newm.kogmios.protocols.messages.MsgQueryStakePoolsResponse
import io.newm.kogmios.protocols.messages.MsgSubmitTx
import io.newm.kogmios.protocols.messages.SubmitOrEvalTx
import io.newm.kogmios.protocols.model.Asset
import io.newm.kogmios.protocols.model.Certificate
import io.newm.kogmios.protocols.model.DelegateRepresentative
import io.newm.kogmios.protocols.model.DelegateRepresentativeAbstain
import io.newm.kogmios.protocols.model.DelegateRepresentativeRegistered
import io.newm.kogmios.protocols.model.ExecutionPrices
import io.newm.kogmios.protocols.model.result.GenesisConfigResult
import io.newm.kogmios.protocols.model.GovernanceAction
import io.newm.kogmios.protocols.model.GovernanceVoter
import io.newm.kogmios.protocols.model.GovernanceVoterGenesisDelegate
import io.newm.kogmios.protocols.model.InformationGovernanceAction
import io.newm.kogmios.protocols.model.MetadataBytes
import io.newm.kogmios.protocols.model.MetadataInteger
import io.newm.kogmios.protocols.model.MetadataJson
import io.newm.kogmios.protocols.model.MetadataList
import io.newm.kogmios.protocols.model.MetadataMap
import io.newm.kogmios.protocols.model.MetadataString
import io.newm.kogmios.protocols.model.MetadataValue
import io.newm.kogmios.protocols.model.Origin
import io.newm.kogmios.protocols.model.ProtocolParametersUpdateGovernanceAction
import io.newm.kogmios.protocols.model.OriginString
import io.newm.kogmios.protocols.model.Script
import io.newm.kogmios.protocols.model.ScriptNative
import io.newm.kogmios.protocols.model.ScriptPlutusV1
import io.newm.kogmios.protocols.model.ScriptPlutusV2
import io.newm.kogmios.protocols.model.ScriptPlutusV3
import io.newm.kogmios.protocols.model.ScriptPurpose
import io.newm.kogmios.protocols.model.ScriptPurposeSpend
import io.newm.kogmios.protocols.model.StakeDelegationCertificate
import io.newm.kogmios.protocols.model.TransactionMetadata
import io.newm.kogmios.protocols.model.TxShelleyBootstrap
import io.newm.kogmios.protocols.model.UtxoOutputValue
import io.newm.kogmios.protocols.model.Voter
import io.newm.kogmios.protocols.model.result.AlonzoGenesisConfigResult
import io.newm.kogmios.protocols.model.result.HealthResult
import io.newm.kogmios.protocols.model.result.InstantResult
import io.newm.kogmios.protocols.model.result.RollForward
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.protocols.model.fault.InternalErrorFault
import io.newm.kogmios.protocols.model.fault.ScriptExecutionFailureFault
import java.math.BigInteger
import kotlin.time.Instant
import org.apache.commons.numbers.fraction.BigFraction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class OgmiosJsonTest {
    private val mapper = OgmiosJson.mapper

    @Test
    fun `deep native scripts survive response decoding logging and encoding`() {
        val depth = 5_383
        val nativeScript = deepNativeScript(depth)
        val json = nextBlockResponseWithScript(nativeScript)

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

        val reorderedResponse =
            mapper.readValue(
                nextBlockResponseWithScript(deepNativeScript(depth, reversedKeys = true)),
                JsonRpcResponse::class.java,
            ) as MsgNextBlockResponse
        val reorderedScript =
            ((reorderedResponse.result as RollForward).block as io.newm.kogmios.protocols.model.BlockPraos)
                .transactions
                .single()
                .scripts!!
                .getValue("script") as ScriptNative
        val differentLeafResponse =
            mapper.readValue(
                nextBlockResponseWithScript(
                    deepNativeScript(
                        depth = depth,
                        leafKeyHash = "00000000000000000000000000000000000000000000000000000000",
                    ),
                ),
                JsonRpcResponse::class.java,
            ) as MsgNextBlockResponse

        assertThat(witness).isEqualTo(output)
        assertThat(witness.hashCode()).isEqualTo(output.hashCode())
        assertThat(witness).isEqualTo(reorderedScript)
        assertThat(witness.hashCode()).isEqualTo(reorderedScript.hashCode())
        assertThat(witness).isNotEqualTo(witness.copy(cbor = "00"))

        assertThat(response).isEqualTo(roundTrip)
        assertThat(response.hashCode()).isEqualTo(roundTrip.hashCode())
        assertThat(response).isEqualTo(reorderedResponse)
        assertThat(response.hashCode()).isEqualTo(reorderedResponse.hashCode())
        assertThat(response).isNotEqualTo(differentLeafResponse)

        val responseSet = hashSetOf(response)
        assertThat(responseSet).contains(roundTrip)
        assertThat(responseSet).contains(reorderedResponse)
        assertThat(responseSet).doesNotContain(differentLeafResponse)

        val scriptSet = hashSetOf(witness)
        assertThat(scriptSet).contains(roundTripScript)
        assertThat(scriptSet).contains(reorderedScript)
        assertThat(scriptSet).doesNotContain(witness.copy(cbor = "00"))

        val shallowNode = mapper.readTree(deepNativeScript(depth = 5, reversedKeys = true))
        assertThat(ScriptNative(shallowNode, "deadbeef").hashCode())
            .isEqualTo(31 * shallowNode.hashCode() + "deadbeef".hashCode())
        val mixedNode = mapper.readTree("""{"emptyObj":{},"emptyArr":[],"nested":[[1,true,null,"x"],{"b":false,"a":2}]}""")
        assertThat(ScriptNative(mixedNode, null).hashCode())
            .isEqualTo(31 * mixedNode.hashCode())
    }

    @Test
    fun `deep metadata lists and maps round trip and format iteratively`() {
        val listDepth = 8_191
        val expectedLeafInt = BigInteger("79223372036854775807")
        val deepList = buildDeepMetadataList(listDepth, MetadataInteger(expectedLeafInt))

        val formattedList = deepList.toString()
        val expectedLeafText = "MetadataInteger(int=79223372036854775807)"
        assertThat(formattedList.length).isEqualTo(listDepth * 16 + expectedLeafText.length)
        assertThat(formattedList).startsWith("MetadataList([".repeat(4))
        assertThat(formattedList).contains(expectedLeafText)
        assertThat(formattedList).endsWith("])".repeat(4))

        val encodedList = mapper.writeValueAsString(deepList)
        assertDeepMetadataListLeaf(
            mapper.readValue(encodedList, MetadataValue::class.java),
            listDepth,
            expectedLeafInt,
        )
        assertDeepMetadataListLeaf(
            mapper.readValue(encodedList, MetadataList::class.java),
            listDepth,
            expectedLeafInt,
        )
        TreeTraversingParser(mapper.readTree(encodedList), mapper).use { parser ->
            assertThat(parser.currentToken()).isNull()
            assertDeepMetadataListLeaf(
                mapper.readValue(parser, MetadataValue::class.java),
                listDepth,
                expectedLeafInt,
            )
        }

        val rpcListDepth = 8_180
        val rpcMetadataJson =
            buildString {
                append("""{"jsonrpc":"2.0","result":{"tip":{"slot":133883340,"id":"tip","height":5183974},"block":{"era":"conway","id":"block","ancestor":"parent","height":5183974,"slot":133883340,"size":{"bytes":1},"transactions":[{"id":"tx","spends":"inputs","inputs":[],"outputs":[],"fee":{"ada":{"lovelace":0}},"signatories":[],"metadata":{"hash":"meta","labels":{"674":{"json":""")
                repeat(rpcListDepth) { append("""{"list":[""") }
                append("""{"int":79223372036854775807}""")
                repeat(rpcListDepth) { append("]}") }
                append("""}}}}],"protocol":{"version":{"major":8,"minor":0}},"issuer":{"verificationKey":"vk","vrfVerificationKey":"vrf","operationalCertificate":{"count":1,"kes":{"period":1,"verificationKey":"kes"}},"leaderValue":{"output":"out","proof":"proof"}},"type":"praos"},"direction":"forward"},"method":"nextBlock","id":"id"}""")
            }
        val rpcResponse = mapper.readValue(rpcMetadataJson, JsonRpcResponse::class.java) as MsgNextBlockResponse
        val rpcLabelValue =
            ((rpcResponse.result as RollForward).block as io.newm.kogmios.protocols.model.BlockPraos)
                .transactions
                .single()
                .metadata!!
                .labels
                .getValue("674")
                .json!!
        assertDeepMetadataListLeaf(rpcLabelValue, rpcListDepth, expectedLeafInt)
        rpcResponse.toString()
        val encodedRpcResponse = mapper.writeValueAsString(rpcResponse)
        val roundTripRpcResponse = mapper.readValue(encodedRpcResponse, JsonRpcResponse::class.java) as MsgNextBlockResponse
        val roundTripRpcLabelValue =
            ((roundTripRpcResponse.result as RollForward).block as io.newm.kogmios.protocols.model.BlockPraos)
                .transactions
                .single()
                .metadata!!
                .labels
                .getValue("674")
                .json!!
        assertDeepMetadataListLeaf(roundTripRpcLabelValue, rpcListDepth, expectedLeafInt)

        val mapDepth = 5_461
        val deepMap = buildDeepNestedKeyMetadataMap(mapDepth)
        val formattedMap = deepMap.toString()
        assertThat(formattedMap).startsWith("MetadataMap({".repeat(4))
        assertThat(formattedMap).contains("MetadataString(string=leaf-key):MetadataInteger(int=0)}")
        assertThat(formattedMap).endsWith(":MetadataInteger(int=${mapDepth - 1})})")

        val encodedMap = mapper.writeValueAsString(deepMap)
        assertDeepNestedKeyMetadataMap(mapper.readValue(encodedMap, MetadataValue::class.java), mapDepth)
        assertDeepNestedKeyMetadataMap(mapper.readValue(encodedMap, MetadataMap::class.java), mapDepth)
    }

    @Test
    fun `metadata reads and writes beyond configured depth fail with StreamConstraintsException`() {
        val overLimitListDepth = 8_192
        val overLimitListJson =
            buildString {
                repeat(overLimitListDepth) { append("""{"list":[""") }
                append("""{"int":0}""")
                repeat(overLimitListDepth) { append("]}") }
            }
        assertThrows<StreamConstraintsException> {
            mapper.readValue(overLimitListJson, MetadataValue::class.java)
        }
        assertThrows<StreamConstraintsException> {
            mapper.readValue(overLimitListJson, MetadataList::class.java)
        }
        val overLimitList = buildDeepMetadataList(overLimitListDepth, MetadataInteger(BigInteger.ZERO))
        assertThrows<StreamConstraintsException> {
            mapper.writeValueAsString(overLimitList)
        }

        val overLimitMapDepth = 5_462
        val overLimitMapJson =
            buildString {
                repeat(overLimitMapDepth) { append("""{"map":[{"k":""") }
                append("""{"string":"leaf-key"}""")
                repeat(overLimitMapDepth) { append(""","v":{"int":0}}]}""") }
            }
        assertThrows<StreamConstraintsException> {
            mapper.readValue(overLimitMapJson, MetadataValue::class.java)
        }
        assertThrows<StreamConstraintsException> {
            mapper.readValue(overLimitMapJson, MetadataMap::class.java)
        }
        val overLimitMap = buildDeepNestedKeyMetadataMap(overLimitMapDepth)
        assertThrows<StreamConstraintsException> {
            mapper.writeValueAsString(overLimitMap)
        }
    }

    @Test
    fun `metadata codecs and formatting handle unordered map entries NoSchema fallback cycles and malformed inputs`() {
        val unorderedDetailedJson =
            """{"map":[{"v":{"bytes":"cafe"},"k":{"list":[{"string":"nested-key"}]}},{"v":{"list":[{"int":-99},{"map":[]},{"list":[]}]},"k":{"map":[{"v":{"string":"inner-val"},"k":{"int":1}}]}}]}"""
        val decodedValue = mapper.readValue(unorderedDetailedJson, MetadataValue::class.java) as MetadataMap
        val complexJsonWithExtraFields =
            """{"ignoredBefore":{"nested":[1,2,3]},"map":[{"extraEntryField":[true],"v":{"afterTag":"skip","bytes":"cafe"},"k":{"list":[{"string":"nested-key","ignoredScalar":9}]}},{"v":{"list":[{"int":-99},{"map":[]},{"list":[]}]},"k":{"map":[{"v":{"string":"inner-val"},"k":{"int":1}}]}}],"ignoredAfter":{"a":"b"}}"""
        val decoded = mapper.readValue(complexJsonWithExtraFields, MetadataMap::class.java)
        assertThat(decodedValue.toString()).isEqualTo(decoded.toString())
        assertThat(decoded).hasSize(2)
        val entries = decoded.entries.toList()
        val firstKey = entries[0].key as MetadataList
        assertThat(firstKey.single()).isEqualTo(MetadataString("nested-key"))
        assertThat(entries[0].value).isEqualTo(MetadataBytes("cafe"))
        val secondKey = entries[1].key as MetadataMap
        assertThat(secondKey[MetadataInteger(BigInteger.ONE)]).isEqualTo(MetadataString("inner-val"))
        val secondValue = entries[1].value as MetadataList
        assertThat(secondValue[0]).isEqualTo(MetadataInteger(BigInteger.valueOf(-99)))
        assertThat(secondValue[1] as MetadataMap).isEmpty()
        assertThat(secondValue[2] as MetadataList).isEmpty()
        assertThrows<JsonMappingException> {
            OgmiosJson.strictMapper.readValue(complexJsonWithExtraFields, MetadataMap::class.java)
        }

        val fallbackFromExtraFields = mapper.readValue(complexJsonWithExtraFields, MetadataValue::class.java)
        assertThat(fallbackFromExtraFields).isInstanceOf(MetadataJson::class.java)
        assertThat(mapper.readTree(mapper.writeValueAsString(fallbackFromExtraFields)))
            .isEqualTo(mapper.readTree(complexJsonWithExtraFields))

        assertThat(MetadataMap().toString()).isEqualTo("MetadataMap()")
        assertThat(MetadataList().toString()).isEqualTo("MetadataList([])")
        assertThat(decoded.toString())
            .isEqualTo(
                "MetadataMap({MetadataList([MetadataString(string=nested-key)]):MetadataBytes(bytes=cafe)}, {MetadataMap({MetadataInteger(int=1):MetadataString(string=inner-val)}):MetadataList([MetadataInteger(int=-99), MetadataMap(), MetadataList([])])})",
            )
        val roundTripComplex = mapper.readValue(mapper.writeValueAsString(decoded), MetadataMap::class.java)
        assertThat(roundTripComplex.toString()).isEqualTo(decoded.toString())

        val sharedLeafList = MetadataList().apply { add(MetadataString("shared")) }
        val dagList =
            MetadataList().apply {
                add(sharedLeafList)
                add(sharedLeafList)
            }
        assertThat(dagList.toString())
            .isEqualTo("MetadataList([MetadataList([MetadataString(string=shared)]), MetadataList([MetadataString(string=shared)])])")
        assertThat(mapper.writeValueAsString(dagList))
            .isEqualTo("""{"list":[{"list":[{"string":"shared"}]},{"list":[{"string":"shared"}]}]}""")

        val cyclicList = MetadataList()
        cyclicList.add(cyclicList)
        assertThat(cyclicList.toString()).isEqualTo("MetadataList([MetadataList([...])])")
        assertThrows<JsonMappingException> { mapper.writeValueAsString(cyclicList) }
        assertThat(assertThrows<IllegalArgumentException> { mapper.valueToTree<JsonNode>(cyclicList) })
            .hasCauseThat()
            .isInstanceOf(JsonMappingException::class.java)

        val cyclicMap = MetadataMap()
        cyclicMap[MetadataString("self")] = cyclicMap
        assertThat(cyclicMap.toString()).isEqualTo("MetadataMap({MetadataString(string=self):MetadataMap({...})})")
        assertThrows<JsonMappingException> { mapper.writeValueAsString(cyclicMap) }
        assertThat(assertThrows<IllegalArgumentException> { mapper.valueToTree<JsonNode>(cyclicMap) })
            .hasCauseThat()
            .isInstanceOf(JsonMappingException::class.java)

        val cyclicKeyMap = MetadataMap()
        cyclicKeyMap[cyclicKeyMap] = MetadataInteger(BigInteger.ONE)
        assertThat(cyclicKeyMap.toString()).isEqualTo("MetadataMap({MetadataMap({...}):MetadataInteger(int=1)})")
        assertThrows<JsonMappingException> { mapper.writeValueAsString(cyclicKeyMap) }

        listOf(
            """123""",
            """"raw-text"""",
            """[]""",
            """{}""",
            """{"unknown":1}""",
            """{"int":1,"string":"conflict"}""",
            """{"int":"not-an-int"}""",
            """{"list":["not-detailed"]}""",
            """{"map":[123]}""",
        ).forEach { noSchemaJson ->
            val metadataJson = mapper.readValue(noSchemaJson, MetadataValue::class.java)
            assertThat(metadataJson).isInstanceOf(MetadataJson::class.java)
            assertThat(mapper.readTree(mapper.writeValueAsString(metadataJson)))
                .isEqualTo(mapper.readTree(noSchemaJson))
        }

        val deepNoSchemaDepth = 8_191
        val deepNoSchemaJson =
            buildString {
                repeat(deepNoSchemaDepth) { append("""{"a":1,"nested":[""") }
                append("42")
                repeat(deepNoSchemaDepth) { append("]}") }
            }
        val deepNoSchemaReorderedJson =
            buildString {
                repeat(deepNoSchemaDepth) { append("""{"nested":[""") }
                append("42")
                repeat(deepNoSchemaDepth) { append("""],"a":1}""") }
            }
        val decodedDeepNoSchema = mapper.readValue(deepNoSchemaJson, MetadataValue::class.java) as MetadataJson
        val reorderedDeepNoSchema = mapper.readValue(deepNoSchemaReorderedJson, MetadataValue::class.java) as MetadataJson
        assertThat(decodedDeepNoSchema).isEqualTo(reorderedDeepNoSchema)
        assertThat(decodedDeepNoSchema.hashCode()).isEqualTo(reorderedDeepNoSchema.hashCode())
        assertThat(hashSetOf(decodedDeepNoSchema)).contains(reorderedDeepNoSchema)
        assertThat(decodedDeepNoSchema.toString()).startsWith("""MetadataJson(value={"a":1,"nested":[""")
        val roundTripDeepNoSchema =
            mapper.readValue(mapper.writeValueAsString(decodedDeepNoSchema), MetadataValue::class.java)
        assertThat(roundTripDeepNoSchema).isEqualTo(decodedDeepNoSchema)

        listOf(
            """{}""",
            """{"unknown":1}""",
            """{"int":1}""",
            """{"map":{}}""",
            """{"map":[123]}""",
            """{"map":[{}]}""",
            """{"map":[{"k":{"int":1}}]}""",
            """{"map":[{"v":{"int":1}}]}""",
            """{"map":[{"k":null,"v":{"int":1}}]}""",
            """{"map":[{"k":{"int":"bad"},"v":{"int":1}}]}""",
            """123""",
            """[]""",
        ).forEach { invalidMap ->
            assertThrows<JsonMappingException> {
                mapper.readValue(invalidMap, MetadataMap::class.java)
            }
        }
        listOf(
            """{}""",
            """{"unknown":1}""",
            """{"int":1}""",
            """{"list":{}}""",
            """{"list":[123]}""",
            """{"list":[{"string":123}]}""",
            """123""",
            """[]""",
        ).forEach { invalidList ->
            assertThrows<JsonMappingException> {
                mapper.readValue(invalidList, MetadataList::class.java)
            }
        }
        assertThrows<JsonMappingException> {
            mapper.readValue("", MetadataValue::class.java)
        }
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

    private fun nextBlockResponseWithScript(nativeScript: String): String =
        buildString {
            append("""{"jsonrpc":"2.0","result":{"tip":{"slot":133883340,"id":"tip","height":5183974},"block":{"era":"conway","id":"block","ancestor":"parent","height":5183974,"slot":133883340,"size":{"bytes":1},"transactions":[{"id":"tx","spends":"inputs","inputs":[],"outputs":[{"address":"addr","value":{"ada":{"lovelace":0}},"script":{"language":"native","json":""")
            append(nativeScript)
            append("""}}],"fee":{"ada":{"lovelace":0}},"signatories":[],"scripts":{"script":{"language":"native","json":""")
            append(nativeScript)
            append("""}}}],"protocol":{"version":{"major":8,"minor":0}},"issuer":{"verificationKey":"vk","vrfVerificationKey":"vrf","operationalCertificate":{"count":1,"kes":{"period":1,"verificationKey":"kes"}},"leaderValue":{"output":"out","proof":"proof"}},"type":"praos"},"direction":"forward"},"method":"nextBlock","id":"id"}""")
        }

    private fun deepNativeScript(
        depth: Int,
        reversedKeys: Boolean = false,
        leafKeyHash: String = "ba386209c0f81f9570b6feb45cedc2649144440157677c720bfd314a",
    ): String =
        buildString {
            if (reversedKeys) {
                repeat(depth) { append("""{"from":[""") }
                append("""{"from":"$leafKeyHash","clause":"signature"}""")
                repeat(depth) { append("""],"clause":"all"}""") }
            } else {
                repeat(depth) { append("""{"clause":"all","from":[""") }
                append("""{"clause":"signature","from":"$leafKeyHash"}""")
                repeat(depth) { append("]}") }
            }
        }

    private fun buildDeepMetadataList(
        depth: Int,
        leaf: MetadataValue,
    ): MetadataList {
        var current = leaf
        repeat(depth) {
            current = MetadataList().apply { add(current) }
        }
        return current as MetadataList
    }

    private fun assertDeepMetadataListLeaf(
        root: MetadataValue,
        depth: Int,
        expectedInt: BigInteger,
    ) {
        var current = root
        repeat(depth) {
            current = (current as MetadataList).single()
        }
        assertThat((current as MetadataInteger).int).isEqualTo(expectedInt)
    }

    private fun buildDeepNestedKeyMetadataMap(depth: Int): MetadataMap {
        var current: MetadataValue = MetadataString("leaf-key")
        repeat(depth) { level ->
            current =
                MetadataMap().apply {
                    put(current, MetadataInteger(BigInteger.valueOf(level.toLong())))
                }
        }
        return current as MetadataMap
    }

    private fun assertDeepNestedKeyMetadataMap(
        root: MetadataValue,
        depth: Int,
    ) {
        var current = root
        for (level in (depth - 1) downTo 0) {
            val map = current as MetadataMap
            val entry = map.entries.single()
            assertThat((entry.value as MetadataInteger).int).isEqualTo(BigInteger.valueOf(level.toLong()))
            current = entry.key
        }
        assertThat(current).isEqualTo(MetadataString("leaf-key"))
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
}
