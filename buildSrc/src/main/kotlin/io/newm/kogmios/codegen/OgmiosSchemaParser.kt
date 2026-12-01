package io.newm.kogmios.codegen

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import org.gradle.api.GradleException

data class SchemaPropertySpec(
    val wireName: String,
    val required: Boolean,
    val schemaNode: JsonNode,
    val description: String?,
)

data class SchemaObjectSpec(
    val name: String,
    val description: String?,
    val properties: List<SchemaPropertySpec>,
    val requiredSet: Set<String>,
    val rawNode: JsonNode,
)

data class SchemaEnumSpec(
    val name: String,
    val description: String?,
    val values: List<String>,
)

data class SchemaUnionVariantSpec(
    val title: String,
    val discriminatorValue: String?,
    val properties: List<SchemaPropertySpec>,
    val requiredSet: Set<String>,
    val refTarget: String?,
    val rawNode: JsonNode,
)

data class SchemaUnionSpec(
    val name: String,
    val description: String?,
    val discriminatorProperty: String?,
    val variants: List<SchemaUnionVariantSpec>,
    val rawNode: JsonNode,
)

data class SchemaFaultSpec(
    val code: Long,
    val title: String,
    val description: String?,
    val dataNode: JsonNode?,
)

data class ParsedOgmiosSchemas(
    val cardanoRoot: JsonNode,
    val ogmiosRoot: JsonNode,
    val cardanoDefinitions: Map<String, JsonNode>,
    val ogmiosDefinitions: Map<String, JsonNode>,
    val ogmiosProperties: Map<String, JsonNode>,
    val objects: Map<String, SchemaObjectSpec>,
    val enums: Map<String, SchemaEnumSpec>,
    val unions: Map<String, SchemaUnionSpec>,
    val faults: Map<Long, SchemaFaultSpec>,
)

object OgmiosSchemaParser {
    private val mapper = ObjectMapper()

    // Every cardano.json#/definitions/* key expected and mapped in Ogmios v7.0.0.
    val EXPECTED_CARDANO_DEFINITIONS: Set<String> =
        linkedSetOf(
            "AccountBalanceInterval",
            "Address",
            "AddressAttributes",
            "Anchor",
            "AssetQuantity",
            "Assets",
            "Block",
            "Block<BFT>",
            "Block<EBB>",
            "Block<Praos>",
            "BlockHeight",
            "BootstrapOperationalCertificate",
            "BootstrapProtocolId",
            "BootstrapProtocolParameters",
            "BootstrapProtocolUpdate",
            "BootstrapVote",
            "Bound",
            "Certificate",
            "CertifiedVrf",
            "ChainCode",
            "Constitution",
            "ConstitutionalCommitteeDelegate",
            "ConstitutionalCommitteeMember",
            "ConstitutionalCommitteeMemberSummary",
            "CostModel",
            "CostModels",
            "CredentialOrigin",
            "Credits",
            "Datum",
            "DelegateRepresentative",
            "DelegateRepresentativeSummary",
            "DelegateRepresentativeVotingThresholds",
            "Digest<Any>",
            "Digest<Blake2b, 224>",
            "Digest<Blake2b, 256>",
            "Epoch",
            "Era",
            "EraParameters",
            "EraSummary",
            "EraWithGenesis",
            "ExecutionUnits",
            "ExtendedVerificationKey",
            "Genesis<Alonzo>",
            "Genesis<Byron>",
            "Genesis<Conway>",
            "Genesis<Dijkstra>",
            "Genesis<Shelley>",
            "GenesisDelegate",
            "GenesisStakePools",
            "GovernanceAction",
            "GovernanceProposal",
            "GovernanceProposalReference",
            "GovernanceProposalState",
            "GovernanceVote",
            "GovernanceVoter",
            "InitialDelegates",
            "InputSource",
            "Int64",
            "KesVerificationKey",
            "Language",
            "Mandate",
            "Metadata",
            "MetadataLabels",
            "Metadatum",
            "MetadatumMap",
            "MinFeeReferenceScripts",
            "Network",
            "NetworkMagic",
            "Nonce",
            "Null",
            "NumberOfBytes",
            "OperationalCertificate",
            "Origin",
            "PolicyId",
            "ProposedProtocolParameters",
            "ProtocolParameters",
            "ProtocolVersion",
            "Ratio",
            "Redeemer",
            "RedeemerData",
            "RedeemerPointer",
            "RelativeTime",
            "Relay",
            "RewardAccount",
            "RewardTransfer",
            "SafeZone",
            "Script",
            "Script<Native>",
            "ScriptExecutionPrices",
            "ScriptPurpose",
            "Signatory",
            "Signature",
            "Slot",
            "SlotLength",
            "SoftwareVersion",
            "StakeAddress",
            "StakePool",
            "StakePoolId",
            "StakePoolView",
            "StakePoolVotingThresholds",
            "SubTransaction",
            "Tip",
            "TopLevelGuard",
            "Transaction",
            "TransactionId",
            "TransactionOutput",
            "TransactionOutputReference",
            "UInt16",
            "UInt32",
            "UInt64",
            "UInt8",
            "UtcTime",
            "Utxo",
            "ValidityInterval",
            "Value",
            "Value<AdaOnly>",
            "Value<Delta>",
            "VerificationKey",
            "VotingPeriod",
            "VrfOutput",
            "VrfProof",
            "Withdrawals",
        )

    val EXPECTED_OGMIOS_DEFINITIONS: Set<String> =
        linkedSetOf(
            "AnyDelegateRepresentativeCredential",
            "AnyStakeCredential",
            "DeserialisationFailure",
            "DeserialisationFailures",
            "EraMismatch",
            "EvaluateTransactionFailure",
            "LiveStakeDistribution",
            "MempoolSizeAndCapacity",
            "Nonces",
            "OperationalCertificates",
            "PointOrOrigin",
            "ProjectedRewards",
            "RewardAccountSummary",
            "RewardsProvenance",
            "ScriptExecutionFailure",
            "StakePoolSummary",
            "StakePoolsPerformances",
            "SubmitTransactionFailure",
            "SubmitTransactionFailure<ExecutionBudgetOutOfBounds>",
            "SubmitTransactionFailure<ExtraneousRedeemers>",
            "SubmitTransactionFailure<MissingCostModels>",
            "SubmitTransactionFailure<MissingDatums>",
            "SubmitTransactionFailure<UnknownOutputReference>",
            "TipOrOrigin",
            "_encodingBase16",
        )

    fun parseAndVerify(
        cardanoFile: File,
        ogmiosFile: File,
    ): ParsedOgmiosSchemas {
        if (!cardanoFile.isFile) {
            throw GradleException("Missing pinned Cardano schema file: ${cardanoFile.absolutePath}")
        }
        if (!ogmiosFile.isFile) {
            throw GradleException("Missing pinned Ogmios schema file: ${ogmiosFile.absolutePath}")
        }

        val cardanoRoot = mapper.readTree(cardanoFile)
        val ogmiosRoot = mapper.readTree(ogmiosFile)

        val cardanoDefsNode =
            cardanoRoot.get("definitions")
                ?: throw GradleException("cardano.json is missing top-level 'definitions'")
        val ogmiosDefsNode =
            ogmiosRoot.get("definitions")
                ?: throw GradleException("ogmios.json is missing top-level 'definitions'")
        val ogmiosPropsNode =
            ogmiosRoot.get("properties")
                ?: throw GradleException("ogmios.json is missing top-level 'properties'")

        val cardanoDefs = linkedMapOf<String, JsonNode>()
        cardanoDefsNode.fieldNames().asSequence().sorted().forEach { name ->
            cardanoDefs[name] = cardanoDefsNode.get(name)
        }

        val ogmiosDefs = linkedMapOf<String, JsonNode>()
        ogmiosDefsNode.fieldNames().asSequence().sorted().forEach { name ->
            ogmiosDefs[name] = ogmiosDefsNode.get(name)
        }

        val ogmiosProps = linkedMapOf<String, JsonNode>()
        ogmiosPropsNode.fieldNames().asSequence().sorted().forEach { name ->
            ogmiosProps[name] = ogmiosPropsNode.get(name)
        }

        val unmappedCardanoDefs = cardanoDefs.keys - EXPECTED_CARDANO_DEFINITIONS
        if (unmappedCardanoDefs.isNotEmpty()) {
            throw GradleException(
                "Unmapped upstream definitions in cardano.json: $unmappedCardanoDefs. " +
                    "Update OgmiosSchemaParser and KotlinModelEmitter mappings.",
            )
        }
        val missingCardanoDefs = EXPECTED_CARDANO_DEFINITIONS - cardanoDefs.keys
        if (missingCardanoDefs.isNotEmpty()) {
            throw GradleException("Expected definitions missing from cardano.json: $missingCardanoDefs")
        }

        val unmappedOgmiosDefs = ogmiosDefs.keys - EXPECTED_OGMIOS_DEFINITIONS
        if (unmappedOgmiosDefs.isNotEmpty()) {
            throw GradleException(
                "Unmapped upstream definitions in ogmios.json: $unmappedOgmiosDefs. " +
                    "Update OgmiosSchemaParser and KotlinModelEmitter mappings.",
            )
        }

        val objects = linkedMapOf<String, SchemaObjectSpec>()
        val enums = linkedMapOf<String, SchemaEnumSpec>()
        val unions = linkedMapOf<String, SchemaUnionSpec>()

        cardanoDefs.forEach { (name, node) ->
            classifyDefinition(name, node, cardanoDefs, objects, enums, unions)
        }
        ogmiosDefs.forEach { (name, node) ->
            classifyDefinition("ogmios:$name", node, cardanoDefs, objects, enums, unions)
        }

        // Also parse GenesisConfig union from QueryNetworkGenesisConfigurationResponse
        val genesisResultUnionNode =
            ogmiosProps["QueryNetworkGenesisConfigurationResponse"]
                ?.path("properties")
                ?.path("result")
                ?.path("oneOf")
                ?.get(1)
        if (genesisResultUnionNode != null && genesisResultUnionNode.has("oneOf")) {
            unions["GenesisConfiguration"] =
                parseUnion("GenesisConfiguration", genesisResultUnionNode, cardanoDefs)
        }

        val faults = linkedMapOf<Long, SchemaFaultSpec>()
        collectFaults(ogmiosRoot, "", faults)

        return ParsedOgmiosSchemas(
            cardanoRoot = cardanoRoot,
            ogmiosRoot = ogmiosRoot,
            cardanoDefinitions = cardanoDefs,
            ogmiosDefinitions = ogmiosDefs,
            ogmiosProperties = ogmiosProps,
            objects = objects,
            enums = enums,
            unions = unions,
            faults = faults.toSortedMap(),
        )
    }

    private fun classifyDefinition(
        name: String,
        node: JsonNode,
        cardanoDefs: Map<String, JsonNode>,
        objects: MutableMap<String, SchemaObjectSpec>,
        enums: MutableMap<String, SchemaEnumSpec>,
        unions: MutableMap<String, SchemaUnionSpec>,
    ) {
        when {
            node.has("enum") && node.path("type").asText() == "string" -> {
                val values = node.get("enum").map { it.asText() }
                enums[name] =
                    SchemaEnumSpec(
                        name = name,
                        description = node.get("description")?.asText(),
                        values = values,
                    )
            }

            node.has("oneOf") || node.has("anyOf") -> {
                unions[name] = parseUnion(name, node, cardanoDefs)
            }

            node.path("type").asText() == "object" && node.has("properties") -> {
                objects[name] = parseObject(name, node)
            }
        }
    }

    fun parseObject(
        name: String,
        node: JsonNode,
    ): SchemaObjectSpec {
        val requiredSet =
            node
                .get("required")
                ?.map { it.asText() }
                ?.toSet()
                .orEmpty()
        val propsNode = node.get("properties")
        val props = mutableListOf<SchemaPropertySpec>()
        if (propsNode != null && propsNode.isObject) {
            propsNode.fieldNames().forEach { propName ->
                val propSchema = propsNode.get(propName)
                props +=
                    SchemaPropertySpec(
                        wireName = propName,
                        required = propName in requiredSet,
                        schemaNode = propSchema,
                        description = propSchema.get("description")?.asText(),
                    )
            }
        }
        return SchemaObjectSpec(
            name = name,
            description = node.get("description")?.asText(),
            properties = props,
            requiredSet = requiredSet,
            rawNode = node,
        )
    }

    private fun parseUnion(
        name: String,
        node: JsonNode,
        cardanoDefs: Map<String, JsonNode>,
    ): SchemaUnionSpec {
        val branchesNode = node.get("oneOf") ?: node.get("anyOf")
        val rawBranches = branchesNode.toList()

        // Expand multi-enum language branches (such as Script Plutus branch with enum [plutus:v1..v4])
        val resolvedBranches = mutableListOf<Pair<String?, JsonNode>>()
        rawBranches.forEach { branch ->
            val ref = branch.get("\$ref")?.asText()
            if (ref != null && ref.startsWith("cardano.json#/definitions/")) {
                val targetName = ref.removePrefix("cardano.json#/definitions/")
                val targetNode = cardanoDefs[targetName]
                if (targetNode != null) {
                    resolvedBranches += ref to targetNode
                } else {
                    resolvedBranches += ref to branch
                }
            } else {
                resolvedBranches += ref to branch
            }
        }

        val candidateDiscriminators = listOf("type", "language", "purpose", "role", "era", "status", "change", "clause")
        val discriminator =
            candidateDiscriminators.firstOrNull { cand ->
                resolvedBranches.isNotEmpty() &&
                    resolvedBranches.all { (_, b) ->
                        val prop = b.path("properties").get(cand)
                        prop != null && prop.has("enum") && prop.get("enum").size() >= 1
                    }
            }

        val variants = mutableListOf<SchemaUnionVariantSpec>()
        resolvedBranches.forEachIndexed { idx, (ref, b) ->
            val title = b.get("title")?.asText() ?: ref?.substringAfterLast('/') ?: "${name}Branch$idx"
            val obj = parseObject(title, b)
            if (discriminator != null) {
                val enumValues =
                    b
                        .path("properties")
                        .path(discriminator)
                        .path("enum")
                        .map { it.asText() }
                enumValues.forEach { discVal ->
                    variants +=
                        SchemaUnionVariantSpec(
                            title = if (enumValues.size > 1) "$title<$discVal>" else title,
                            discriminatorValue = discVal,
                            properties = obj.properties,
                            requiredSet = obj.requiredSet,
                            refTarget = ref,
                            rawNode = b,
                        )
                }
            } else {
                variants +=
                    SchemaUnionVariantSpec(
                        title = title,
                        discriminatorValue = null,
                        properties = obj.properties,
                        requiredSet = obj.requiredSet,
                        refTarget = ref,
                        rawNode = b,
                    )
            }
        }

        return SchemaUnionSpec(
            name = name,
            description = node.get("description")?.asText(),
            discriminatorProperty = discriminator,
            variants = variants,
            rawNode = node,
        )
    }

    private fun collectFaults(
        node: JsonNode,
        contextTitle: String,
        out: MutableMap<Long, SchemaFaultSpec>,
    ) {
        if (node.isObject) {
            val title = node.get("title")?.asText() ?: contextTitle
            val props = node.get("properties")
            if (props != null && props.has("code") && props.has("message")) {
                val codeEnum = props.path("code").get("enum")
                if (codeEnum != null && codeEnum.size() == 1 && codeEnum[0].isIntegralNumber) {
                    val code = codeEnum[0].longValue()
                    out.putIfAbsent(
                        code,
                        SchemaFaultSpec(
                            code = code,
                            title = title,
                            description = node.get("description")?.asText(),
                            dataNode = props.get("data"),
                        ),
                    )
                }
            }
            node.properties().forEach { (k, v) ->
                val nextTitle = if (k != "properties" && k != "error" && k != "definitions") k else title
                collectFaults(v, nextTitle, out)
            }
        } else if (node.isArray) {
            node.forEach { collectFaults(it, contextTitle, out) }
        }
    }
}
