package io.newm.kogmios.serializers

import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.JsonNode
import com.google.common.truth.Truth.assertThat
import io.newm.kogmios.protocols.messages.JsonRpcErrorResponse
import io.newm.kogmios.protocols.messages.JsonRpcResponse
import io.newm.kogmios.protocols.messages.MsgAcquireResponse
import io.newm.kogmios.protocols.messages.MsgQueryBlockHeightResponse
import io.newm.kogmios.protocols.messages.MsgQueryEpochResponse
import io.newm.kogmios.protocols.model.GovernanceVoterConstitutionalCommittee
import io.newm.kogmios.protocols.model.GovernanceVoterDelegateRepresentative
import io.newm.kogmios.protocols.model.GovernanceVoterStakePoolOperator
import io.newm.kogmios.protocols.model.PointDetail
import io.newm.kogmios.protocols.model.fault.ConflictingInputsAndReferencesFault
import io.newm.kogmios.protocols.model.fault.ConstitutionGuardrailsHashMismatchFault
import io.newm.kogmios.protocols.model.fault.CredentialAlreadyRegisteredFault
import io.newm.kogmios.protocols.model.fault.CredentialDepositMismatchFault
import io.newm.kogmios.protocols.model.fault.EmptyTreasuryWithdrawalFault
import io.newm.kogmios.protocols.model.fault.EvaluateTransactionDeserializationErrorFault
import io.newm.kogmios.protocols.model.fault.ExecutionBudgetOutOfBoundsFault
import io.newm.kogmios.protocols.model.fault.Fault
import io.newm.kogmios.protocols.model.fault.InsufficientlyFundedOutputsFault
import io.newm.kogmios.protocols.model.fault.InterleavedFindIntersectionFault
import io.newm.kogmios.protocols.model.fault.InvalidHardForkVersionBumpFault
import io.newm.kogmios.protocols.model.fault.InvalidOrMissingPreviousProposalsFault
import io.newm.kogmios.protocols.model.fault.PointerAddressInCollateralReturnFault
import io.newm.kogmios.protocols.model.fault.QueryLedgerStateAcquiredExpiredFault
import io.newm.kogmios.protocols.model.fault.QueryLedgerStateEraMismatchFault
import io.newm.kogmios.protocols.model.fault.QueryLedgerStateUnavailableInCurrentEraFault
import io.newm.kogmios.protocols.model.fault.QueryNetworkInvalidGenesisFault
import io.newm.kogmios.protocols.model.fault.ReferenceScriptsTooLargeFault
import io.newm.kogmios.protocols.model.fault.ScriptExecutionFailureFault
import io.newm.kogmios.protocols.model.fault.StakePoolVrfKeyAlreadyRegisteredFault
import io.newm.kogmios.protocols.model.fault.UnauthorizedGovernanceActionFault
import io.newm.kogmios.protocols.model.fault.UnexpectedMempoolErrorFault
import io.newm.kogmios.protocols.model.fault.UnknownCredentialFault
import io.newm.kogmios.protocols.model.fault.UnknownFault
import io.newm.kogmios.protocols.model.fault.UnknownVotersFault
import io.newm.kogmios.protocols.model.fault.UnsuitableOutputReferenceFault
import io.newm.kogmios.protocols.model.fault.UnsupportedEraFault
import io.newm.kogmios.protocols.model.fault.VotingOnExpiredActionsFault
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class TwoStageEnvelopeAndFaultTest {
    private val mapper = OgmiosJson.mapper

    @Test
    fun `two-stage decoding extracts missing null scalar numeric boolean and object ids without regexes`() {
        val hugeInt = "92233720368547758081234567890123456789"
        val cases =
            listOf(
                Triple("""{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":101}""", false, null),
                Triple("""{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":101,"id":null}""", true, null),
                Triple("""{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":101,"id":"req-1"}""", true, "req-1"),
                Triple("""{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":101,"id":$hugeInt}""", true, hugeInt),
                Triple("""{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":101,"id":true}""", true, "true"),
                Triple("""{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":101,"id":{"client":"newm","seq":7}}""", true, """{"client":"newm","seq":7}"""),
                Triple("""{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":101,"id":["batch",42]}""", true, """["batch",42]"""),
            )

        for ((json, expectedHasId, expectedId) in cases) {
            val envelope = OgmiosJson.decodeEnvelope(json)
            assertThat(envelope.hasId).isEqualTo(expectedHasId)
            assertThat(envelope.correlationId).isEqualTo(expectedId)
            assertThat(envelope.hasResult).isTrue()
            assertThat(envelope.hasError).isFalse()

            val stage2 = OgmiosJson.decodeResponse(envelope) as MsgQueryBlockHeightResponse
            assertThat(stage2.id).isEqualTo(expectedId)
            assertThat(stage2.result.value).isEqualTo(101L)

            val standalone = mapper.readValue(json, JsonRpcResponse::class.java) as MsgQueryBlockHeightResponse
            assertThat(standalone.id).isEqualTo(expectedId)
            assertThat(standalone.result.value).isEqualTo(101L)
        }

        // Deeply nested object id survives Stage 1 + Stage 2 + toString without stack overflow
        val depth = 5_000
        val deepId = buildString {
            repeat(depth) { append("""{"k":""") }
            append("1")
            repeat(depth) { append("}") }
        }
        val deepEnvelopeJson = """{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":7,"id":$deepId}"""
        val deepEnvelope = OgmiosJson.decodeEnvelope(deepEnvelopeJson)
        assertThat(deepEnvelope.correlationId).isEqualTo(deepId)
        assertThat(deepEnvelope.toString()).contains("hasResult=true")
        val deepResponse = OgmiosJson.decodeResponse(deepEnvelope) as MsgQueryBlockHeightResponse
        assertThat(deepResponse.id).isEqualTo(deepId)
    }

    @Test
    fun `two-stage decoding isolates correlation id when inner result payload fails validation`() {
        val malformedInner = """{"jsonrpc":"2.0","method":"queryNetwork/blockHeight","result":{"unexpected":"object"},"id":"corr-99"}"""
        val envelope = OgmiosJson.decodeEnvelope(malformedInner)
        assertThat(envelope.correlationId).isEqualTo("corr-99")
        assertThat(envelope.method).isEqualTo("queryNetwork/blockHeight")

        assertThrows<JsonMappingException> {
            OgmiosJson.decodeResponse(envelope)
        }

        // Strict RPC response omitting method succeeds when expectedMethod is supplied from pending request registry
        val strictJson = """{"jsonrpc":"2.0","result":512,"id":{"req":9}}"""
        val strictEnvelope = OgmiosJson.decodeEnvelope(strictJson)
        assertThat(strictEnvelope.method).isNull()
        assertThat(strictEnvelope.correlationId).isEqualTo("""{"req":9}""")

        val strictDecoded =
            OgmiosJson.decodeResponse(
                envelope = strictEnvelope,
                expectedMethod = "queryLedgerState/epoch",
            ) as MsgQueryEpochResponse
        assertThat(strictDecoded.result.value).isEqualTo(512L)
        assertThat(strictDecoded.id).isEqualTo("""{"req":9}""")

        val strictAcquire =
            OgmiosJson.decodeResponse(
                envelope =
                    OgmiosJson.decodeEnvelope(
                        """{"jsonrpc":"2.0","result":{"acquired":"ledgerState","point":{"slot":77,"id":"point-77"}},"id":"acq-1"}""",
                    ),
                expectedMethod = "acquireLedgerState",
            ) as MsgAcquireResponse
        assertThat(strictAcquire.result.point).isEqualTo(PointDetail(slot = 77L, id = "point-77"))
        assertThat(strictAcquire.id).isEqualTo("acq-1")

        // Envelope validation rejects non-object root or missing result & error
        assertThrows<JsonMappingException> {
            OgmiosJson.decodeEnvelope("[1,2,3]")
        }
        assertThrows<JsonMappingException> {
            OgmiosJson.decodeResponse(OgmiosJson.decodeEnvelope("""{"jsonrpc":"2.0","id":"empty"}"""))
        }
    }

    @Test
    fun `Fault registry covers all 92 Ogmios v7 0 0 fault codes plus legacy codes`() {
        val expectedOgmiosV7Codes =
            setOf(
                -32602L,
                1000L,
                1001L,
                2000L,
                2001L,
                2002L,
                2003L,
                2004L,
                3000L,
                3001L,
                3002L,
                3003L,
                3004L,
                3005L,
                3010L,
                3011L,
                3012L,
                3013L,
                3100L,
                3101L,
                3102L,
                3103L,
                3104L,
                3105L,
                3106L,
                3107L,
                3108L,
                3109L,
                3110L,
                3111L,
                3112L,
                3113L,
                3114L,
                3115L,
                3116L,
                3117L,
                3118L,
                3119L,
                3120L,
                3121L,
                3122L,
                3123L,
                3124L,
                3125L,
                3126L,
                3127L,
                3128L,
                3129L,
                3130L,
                3131L,
                3132L,
                3133L,
                3134L,
                3135L,
                3136L,
                3137L,
                3138L,
                3139L,
                3140L,
                3141L,
                3142L,
                3143L,
                3144L,
                3145L,
                3146L,
                3147L,
                3148L,
                3149L,
                3150L,
                3151L,
                3152L,
                3153L,
                3154L,
                3155L,
                3156L,
                3157L,
                3158L,
                3159L,
                3160L,
                3161L,
                3162L,
                3163L,
                3164L,
                3165L,
                3166L,
                3167L,
                3168L,
                3169L,
                3170L,
                3997L,
                3998L,
                4000L,
            )
        assertThat(expectedOgmiosV7Codes).hasSize(92)
        for (code in expectedOgmiosV7Codes) {
            assertThat(Fault.faultClassForCode(code)).isNotNull()
        }
        // Legacy internal codes remain registered
        assertThat(Fault.faultClassForCode(-1L)).isNotNull()
        assertThat(Fault.faultClassForCode(3999L)).isNotNull()
    }

    @Test
    fun `code -32602 distinguishes era deserialization maps from generic invalid-parameter errors and UnknownFault handles -32700 to -32000`() {
        val eraFaultJson =
            """
            {
              "jsonrpc": "2.0",
              "error": {
                "code": -32602,
                "message": "Invalid transaction; couldn't deserialize across eras.",
                "data": {
                  "alonzo": "DecoderErrorDeserialiseFailure alonzo",
                  "babbage": "DecoderErrorDeserialiseFailure babbage",
                  "conway": "DecoderErrorDeserialiseFailure conway",
                  "dijkstra": "DecoderErrorDeserialiseFailure dijkstra"
                }
              },
              "id": null
            }
            """.trimIndent()

        val eraErrorResponse = OgmiosJson.decodeResponse(OgmiosJson.decodeEnvelope(eraFaultJson)) as JsonRpcErrorResponse
        assertThat(eraErrorResponse.id).isNull()
        assertThat(eraErrorResponse.error).isInstanceOf(EvaluateTransactionDeserializationErrorFault::class.java)
        val eraFault = eraErrorResponse.error as EvaluateTransactionDeserializationErrorFault
        assertThat(eraFault.data.shelley).isNull()
        assertThat(eraFault.data.alonzo).isEqualTo("DecoderErrorDeserialiseFailure alonzo")
        assertThat(eraFault.data.babbage).isEqualTo("DecoderErrorDeserialiseFailure babbage")
        assertThat(eraFault.data.conway).isEqualTo("DecoderErrorDeserialiseFailure conway")
        assertThat(eraFault.data.dijkstra).isEqualTo("DecoderErrorDeserialiseFailure dijkstra")

        // Single-era dijkstra map also resolves to EvaluateTransactionDeserializationErrorFault
        val dijkstraOnly =
            mapper.readValue(
                """{"code":-32602,"message":"Invalid tx","data":{"dijkstra":"bad cbor"}}""",
                Fault::class.java,
            )
        assertThat(dijkstraOnly).isInstanceOf(EvaluateTransactionDeserializationErrorFault::class.java)
        assertThat((dijkstraOnly as EvaluateTransactionDeserializationErrorFault).data.dijkstra).isEqualTo("bad cbor")

        // Generic -32602 Invalid Params payloads route to UnknownFault and preserve raw data
        val genericInvalidParamsPayloads =
            listOf(
                """{"code":-32602,"message":"Invalid params"}""",
                """{"code":-32602,"message":"Invalid params","data":null}""",
                """{"code":-32602,"message":"Invalid params","data":"Expected object at params.point"}""",
                """{"code":-32602,"message":"Invalid params","data":{}}""",
                """{"code":-32602,"message":"Invalid params","data":{"unexpectedField":"bad"}}""",
                """{"code":-32602,"message":"Invalid params","data":{"conway":123}}""",
                """{"code":-32602,"message":"Invalid params","data":["missing field"]}""",
            )

        for (payload in genericInvalidParamsPayloads) {
            val fault = mapper.readValue(payload, Fault::class.java)
            assertThat(fault).isInstanceOf(UnknownFault::class.java)
            assertThat(fault.code).isEqualTo(-32602L)
        }

        // Standard JSON-RPC error range (-32700..-32000) and unrecognized future codes map to UnknownFault and round-trip cleanly
        val fallbackCodes = listOf(-32700L, -32600L, -32601L, -32603L, -32099L, -32000L, 9999L)
        for (code in fallbackCodes) {
            val raw = """{"jsonrpc":"2.0","error":{"code":$code,"message":"Fault $code","data":{"detail":"info","code":$code}},"id":null}"""
            val decoded = mapper.readValue(raw, JsonRpcResponse::class.java) as JsonRpcErrorResponse
            assertThat(decoded.id).isNull()
            assertThat(decoded.error).isInstanceOf(UnknownFault::class.java)
            val unknown = decoded.error as UnknownFault
            assertThat(unknown.code).isEqualTo(code)
            assertThat(
                unknown.data!!
                    .value
                    .path("detail")
                    .textValue()
            ).isEqualTo("info")

            // Round-trip serialization preserves code, message, and raw data
            val serialized = mapper.writeValueAsString(decoded)
            val tree = mapper.readTree(serialized)
            assertThat(tree.path("error").path("code").longValue()).isEqualTo(code)
            assertThat(
                tree
                    .path("error")
                    .path("data")
                    .path("detail")
                    .textValue()
            ).isEqualTo("info")
            val redecoded = mapper.readValue(serialized, JsonRpcResponse::class.java) as JsonRpcErrorResponse
            assertThat(redecoded).isEqualTo(decoded)
        }
    }

    @Test
    fun `all 16 newly added Ogmios v7 0 0 fault models deserialize accurately`() {
        val hash28 = "00000000000000000000000000000000000000000000000000000000"
        val hash32 = "1111111111111111111111111111111111111111111111111111111111111111"

        val f1001 = mapper.readValue("""{"code":1001,"message":"Interleaved findIntersection"}""", Fault::class.java)
        assertThat(f1001).isInstanceOf(InterleavedFindIntersectionFault::class.java)

        val f2001 =
            mapper.readValue(
                """{"code":2001,"message":"Era mismatch","data":{"queryEra":"babbage","ledgerEra":"conway"}}""",
                Fault::class.java,
            ) as QueryLedgerStateEraMismatchFault
        assertThat(f2001.data.queryEra).isEqualTo("babbage")
        assertThat(f2001.data.ledgerEra).isEqualTo("conway")

        val f2002 = mapper.readValue("""{"code":2002,"message":"Unavailable in current era"}""", Fault::class.java)
        assertThat(f2002).isInstanceOf(QueryLedgerStateUnavailableInCurrentEraFault::class.java)

        val f2003 =
            mapper.readValue(
                """{"code":2003,"message":"Acquired point expired","data":"Slot too old"}""",
                Fault::class.java,
            ) as QueryLedgerStateAcquiredExpiredFault
        assertThat(f2003.data.value).isEqualTo("Slot too old")

        val f2004 =
            mapper.readValue(
                """{"code":2004,"message":"Invalid genesis","data":"Missing dijkstra genesis"}""",
                Fault::class.java,
            ) as QueryNetworkInvalidGenesisFault
        assertThat(f2004.data.value).isEqualTo("Missing dijkstra genesis")

        val f3161 =
            mapper.readValue(
                """{"code":3161,"message":"Budget out of bounds","data":{"budgetUsed":{"memory":14000000,"cpu":10000000000}}}""",
                Fault::class.java,
            ) as ExecutionBudgetOutOfBoundsFault
        assertThat(f3161.data.budgetUsed.memory).isEqualTo(BigInteger.valueOf(14_000_000))
        assertThat(f3161.data.budgetUsed.cpu).isEqualTo(BigInteger.valueOf(10_000_000_000L))

        val f3162 =
            mapper.readValue(
                """{"code":3162,"message":"Invalid hard-fork bump","data":{"proposedVersion":{"major":11,"minor":0},"currentVersion":{"major":9,"minor":0}}}""",
                Fault::class.java,
            ) as InvalidHardForkVersionBumpFault
        assertThat(f3162.data.proposedVersion.major).isEqualTo(11)
        assertThat(f3162.data.currentVersion.major).isEqualTo(9)

        val f3163 =
            mapper.readValue(
                """{"code":3163,"message":"Guardrails mismatch","data":{"providedHash":null,"expectedHash":"$hash28"}}""",
                Fault::class.java,
            ) as ConstitutionGuardrailsHashMismatchFault
        assertThat(f3163.data.providedHash).isNull()
        assertThat(f3163.data.expectedHash).isEqualTo(hash28)

        val f3164 =
            mapper.readValue(
                """{"code":3164,"message":"Conflicting inputs and references","data":{"conflictingReferences":[{"transaction":{"id":"$hash32"},"index":2}]}}""",
                Fault::class.java,
            ) as ConflictingInputsAndReferencesFault
        assertThat(
            f3164.data.conflictingReferences
                .single()
                .index
        ).isEqualTo(2L)

        val f3165 = mapper.readValue("""{"code":3165,"message":"Unauthorized governance action"}""", Fault::class.java)
        assertThat(f3165).isInstanceOf(UnauthorizedGovernanceActionFault::class.java)

        val f3166 =
            mapper.readValue(
                """{"code":3166,"message":"Reference scripts too large","data":{"measuredReferenceScriptsSize":{"bytes":204800},"maximumReferenceScriptsSize":{"bytes":102400}}}""",
                Fault::class.java,
            ) as ReferenceScriptsTooLargeFault
        assertThat(f3166.data.measuredReferenceScriptsSize.bytes).isEqualTo(BigInteger.valueOf(204_800))
        assertThat(f3166.data.maximumReferenceScriptsSize.bytes).isEqualTo(BigInteger.valueOf(102_400))

        val f3167 =
            mapper.readValue(
                """{"code":3167,"message":"Unknown voters","data":{"unknownVoters":[{"role":"delegateRepresentative","id":"$hash28"},{"role":"stakePoolOperator","id":"$hash28"}]}}""",
                Fault::class.java,
            ) as UnknownVotersFault
        assertThat(f3167.data.unknownVoters[0]).isInstanceOf(GovernanceVoterDelegateRepresentative::class.java)
        assertThat(f3167.data.unknownVoters[1]).isInstanceOf(GovernanceVoterStakePoolOperator::class.java)

        val f3168 = mapper.readValue("""{"code":3168,"message":"Empty treasury withdrawal"}""", Fault::class.java)
        assertThat(f3168).isInstanceOf(EmptyTreasuryWithdrawalFault::class.java)

        val f3169 =
            mapper.readValue(
                """{"code":3169,"message":"Pointer address in collateral return","data":{"output":{"address":"addr_test1...","value":{"ada":{"lovelace":5000000}}}}}""",
                Fault::class.java,
            ) as PointerAddressInCollateralReturnFault
        assertThat(f3169.data.output.address).isEqualTo("addr_test1...")
        assertThat(f3169.data.output.value.ada.ada.lovelace).isEqualTo(BigInteger.valueOf(5_000_000))

        val f3170 =
            mapper.readValue(
                """{"code":3170,"message":"VRF key already registered","data":{"poolId":"pool1abc","alreadyRegisteredVrfKey":"$hash32"}}""",
                Fault::class.java,
            ) as StakePoolVrfKeyAlreadyRegisteredFault
        assertThat(f3170.data.poolId).isEqualTo("pool1abc")
        assertThat(f3170.data.alreadyRegisteredVrfKey).isEqualTo(hash32)

        val f3997 =
            mapper.readValue(
                """{"code":3997,"message":"Unexpected mempool error","data":{"error":"Custom mempool rule rejected tx"}}""",
                Fault::class.java,
            ) as UnexpectedMempoolErrorFault
        assertThat(f3997.data.error).isEqualTo("Custom mempool rule rejected tx")
    }

    @Test
    fun `all eight drifted Fault models align with Ogmios v7 0 0 schemas`() {
        val hash28 = "22222222222222222222222222222222222222222222222222222222"
        val hash32 = "3333333333333333333333333333333333333333333333333333333333333333"

        // 1. -32602 EvaluateTransactionDeserializationErrorFault (optional era keys + dijkstra) + 3001 UnsupportedEraFault hints
        val f3001 =
            mapper.readValue(
                """{"code":3001,"message":"Unsupported era","data":{"unsupportedEra":"byron","hints":{"conway":"err1","dijkstra":"err2"}}}""",
                Fault::class.java,
            ) as UnsupportedEraFault
        assertThat(f3001.data.unsupportedEra).isEqualTo("byron")
        assertThat(f3001.data.hints!!.dijkstra).isEqualTo("err2")

        // 2. 3013 UnsuitableOutputReferenceFault (unsuitableOutputReference, also nested inside 3010 ScriptExecutionFailureFault)
        val f3010With3013 =
            mapper.readValue(
                """{"code":3010,"message":"Script failure","data":[{"validator":{"purpose":"spend","index":0},"error":{"code":3013,"message":"Unsuitable output reference","data":{"unsuitableOutputReference":{"transaction":{"id":"$hash32"},"index":1}}}}]}""",
                Fault::class.java,
            ) as ScriptExecutionFailureFault
        val nested3013 = f3010With3013.data.single().error as UnsuitableOutputReferenceFault
        assertThat(nested3013.data.unsuitableOutputReference.transaction.id).isEqualTo(hash32)
        assertThat(nested3013.data.unsuitableOutputReference.index).isEqualTo(1L)

        // 3. 3125 InsufficientlyFundedOutputsFault (minimumRequiredValue optional)
        val f3125 =
            mapper.readValue(
                """{"code":3125,"message":"Insufficiently funded outputs","data":{"insufficientlyFundedOutputs":[{"output":{"address":"addr1","value":{"ada":{"lovelace":100}}}},{"output":{"address":"addr2","value":{"ada":{"lovelace":200}}},"minimumRequiredValue":{"ada":{"lovelace":1000000}}}]}}""",
                Fault::class.java,
            ) as InsufficientlyFundedOutputsFault
        assertThat(f3125.data.insufficientlyFundedOutputs[0].minimumRequiredValue).isNull()
        assertThat(
            f3125.data.insufficientlyFundedOutputs[1]
                .minimumRequiredValue!!
                .ada.lovelace
        ).isEqualTo(BigInteger.valueOf(1_000_000))

        // 4. 3145 CredentialAlreadyRegisteredFault (requires knownCredential + from)
        val f3145 =
            mapper.readValue(
                """{"code":3145,"message":"Credential already registered","data":{"knownCredential":"$hash28","from":"verificationKey"}}""",
                Fault::class.java,
            ) as CredentialAlreadyRegisteredFault
        assertThat(f3145.data.knownCredential).isEqualTo(hash28)
        assertThat(f3145.data.from).isEqualTo("verificationKey")
        assertThrows<JsonMappingException> {
            mapper.readValue(
                """{"code":3145,"message":"Credential already registered","data":{"knownCredential":"$hash28"}}""",
                Fault::class.java,
            )
        }

        // 5. 3146 UnknownCredentialFault (requires unknownCredential + from)
        val f3146 =
            mapper.readValue(
                """{"code":3146,"message":"Unknown credential","data":{"unknownCredential":"$hash28","from":"script"}}""",
                Fault::class.java,
            ) as UnknownCredentialFault
        assertThat(f3146.data.unknownCredential).isEqualTo(hash28)
        assertThat(f3146.data.from).isEqualTo("script")
        assertThrows<JsonMappingException> {
            mapper.readValue(
                """{"code":3146,"message":"Unknown credential","data":{"unknownCredential":"$hash28"}}""",
                Fault::class.java,
            )
        }

        // 6. 3151 CredentialDepositMismatchFault (expectedDeposit optional)
        val f3151WithoutExpected =
            mapper.readValue(
                """{"code":3151,"message":"Credential deposit mismatch","data":{"providedDeposit":{"ada":{"lovelace":2000000}}}}""",
                Fault::class.java,
            ) as CredentialDepositMismatchFault
        assertThat(f3151WithoutExpected.data.providedDeposit.ada.lovelace).isEqualTo(BigInteger.valueOf(2_000_000))
        assertThat(f3151WithoutExpected.data.expectedDeposit).isNull()

        val f3151WithExpected =
            mapper.readValue(
                """{"code":3151,"message":"Credential deposit mismatch","data":{"providedDeposit":{"ada":{"lovelace":1000000}},"expectedDeposit":{"ada":{"lovelace":2000000}}}}""",
                Fault::class.java,
            ) as CredentialDepositMismatchFault
        assertThat(
            f3151WithExpected.data.expectedDeposit!!
                .ada.lovelace
        ).isEqualTo(BigInteger.valueOf(2_000_000))

        // 7. 3159 InvalidOrMissingPreviousProposalsFault (metadata replaces anchor)
        val f3159 =
            mapper.readValue(
                """{"code":3159,"message":"Invalid or missing previous proposals","data":{"invalidOrMissingPreviousProposals":[{"metadata":{"url":"https://cardano.org/gov.json","hash":"$hash32"},"type":"hardForkInitiation","invalidPreviousProposal":{"transaction":{"id":"$hash32"},"index":0}},{"metadata":{"url":"https://cardano.org/params.json","hash":"$hash32"},"type":"protocolParametersUpdate"}]}}""",
                Fault::class.java,
            ) as InvalidOrMissingPreviousProposalsFault
        assertThat(
            f3159.data.invalidOrMissingPreviousProposals[0]
                .metadata.url
        ).isEqualTo("https://cardano.org/gov.json")
        assertThat(
            f3159.data.invalidOrMissingPreviousProposals[0]
                .invalidPreviousProposal!!
                .index
        ).isEqualTo(0L)
        assertThat(f3159.data.invalidOrMissingPreviousProposals[1].invalidPreviousProposal).isNull()

        // 8. 3160 VotingOnExpiredActionsFault (invalidVotes with proposal + voter)
        val f3160 =
            mapper.readValue(
                """{"code":3160,"message":"Voting on expired actions","data":{"invalidVotes":[{"proposal":{"transaction":{"id":"$hash32"},"index":3},"voter":{"role":"constitutionalCommittee","id":"$hash28"}}]}}""",
                Fault::class.java,
            ) as VotingOnExpiredActionsFault
        val invalidVote = f3160.data.invalidVotes.single()
        assertThat(invalidVote.proposal.transaction.id).isEqualTo(hash32)
        assertThat(invalidVote.proposal.index).isEqualTo(3L)
        assertThat(invalidVote.voter).isInstanceOf(GovernanceVoterConstitutionalCommittee::class.java)
    }

    @Test
    fun `upstream Ogmios v7 0 0 response and error vectors deserialize without ID normalization when corpus is available`() {
        val vectorsRoot = Path.of("/tmp/ogmios-v7/repo/server/test/vectors")
        if (!Files.isDirectory(vectorsRoot)) {
            return
        }

        val vectorFiles =
            Files.walk(vectorsRoot).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.extension == "json" }.sorted().toList()
            }

        var responseEnvelopeCount = 0
        var nullIdEnvelopeCount = 0
        var errorVectorCount = 0
        var idOnlySuccessCount = 0

        val errorVectorFailures = mutableListOf<String>()

        for (file in vectorFiles) {
            val rawJson = file.readText()
            val tree: JsonNode = mapper.readTree(rawJson)
            if (!tree.isObject || (!tree.has("result") && !tree.has("error"))) {
                continue
            }
            responseEnvelopeCount++

            // Stage 1 must succeed on every single upstream response vector (all 671)
            val envelope = OgmiosJson.decodeEnvelope(rawJson)
            if (tree.path("id").isNull) {
                nullIdEnvelopeCount++
                assertThat(envelope.correlationId).isNull()
            }

            if (envelope.hasError) {
                errorVectorCount++
                try {
                    val stage2 = OgmiosJson.decodeResponse(envelope)
                    assertThat(stage2).isInstanceOf(JsonRpcErrorResponse::class.java)
                    val standalone = mapper.readValue(rawJson, JsonRpcResponse::class.java)
                    assertThat(standalone).isInstanceOf(JsonRpcErrorResponse::class.java)
                } catch (e: Exception) {
                    errorVectorFailures.add("${file.fileName} (${file.parent.fileName}): ${e.message}")
                }
            }

            // Verify zero vectors fail solely due to null/missing ID (if normalized-ID succeeds, raw JSON must also succeed)
            val normalizedNode = tree.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>().put("id", "normalized-id")
            val normalizedPassed =
                runCatching {
                    mapper.treeToValue(normalizedNode, JsonRpcResponse::class.java)
                }.isSuccess
            if (normalizedPassed && tree.path("id").isNull) {
                idOnlySuccessCount++
                val rawResponse = mapper.readValue(rawJson, JsonRpcResponse::class.java)
                val stage2Response = OgmiosJson.decodeResponse(envelope)
                assertThat(rawResponse.id).isNull()
                assertThat(stage2Response.id).isNull()
            }
        }

        assertThat(responseEnvelopeCount).isEqualTo(671)
        assertThat(errorVectorCount).isEqualTo(287)
        assertThat(errorVectorFailures).isEmpty()
        assertThat(nullIdEnvelopeCount).isAtLeast(278)
        assertThat(idOnlySuccessCount).isAtLeast(278)
    }
}
