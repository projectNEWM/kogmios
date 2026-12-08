package io.newm.kogmios.codegen

import com.fasterxml.jackson.databind.JsonNode
import org.gradle.api.GradleException

object KotlinModelEmitter {
    private data class PropertyOverride(
        val kotlinName: String? = null,
        val kotlinType: String? = null,
        val defaultEmptyList: Boolean = false,
        val defaultExpr: String? = null,
        val jsonAlias: String? = null,
        val uint64Long: Boolean = false,
        val deepJsonNode: Boolean = false,
        val forceNullableOptional: Boolean = false,
        val includeNonNullAnnotation: Boolean = false,
    )

    fun emitAll(parsed: ParsedOgmiosSchemas): Map<String, String> {
        verifySchemaParity(parsed)

        val files = linkedMapOf<String, String>()
        files["io/newm/kogmios/serializers/GeneratedOgmiosSerializers.kt"] = emitSerializers()
        files["io/newm/kogmios/protocols/model/CardanoEra.kt"] =
            renderOpenEnum(
                sourceComment = "schema/v7.0.0/cardano.json#/definitions/Era",
                packageName = "io.newm.kogmios.protocols.model",
                className = "CardanoEra",
                wireValues = parsed.enums.getValue("Era").values,
                serializeUsingName = true,
                includeEntriesAndFactory = true,
            )
        files["io/newm/kogmios/protocols/model/GenesisEra.kt"] =
            renderOpenEnum(
                sourceComment = "schema/v7.0.0/cardano.json#/definitions/EraWithGenesis",
                packageName = "io.newm.kogmios.protocols.model",
                className = "GenesisEra",
                wireValues = parsed.enums.getValue("EraWithGenesis").values,
                serializeUsingName = false,
                includeEntriesAndFactory = true,
            )
        val voteValues =
            parsed.objects
                .getValue("GovernanceVote")
                .properties
                .first { it.wireName == "vote" }
                .schemaNode
                .get("enum")
                .map { it.asText() }
        files["io/newm/kogmios/protocols/model/Vote.kt"] =
            renderOpenEnum(
                sourceComment = "schema/v7.0.0/cardano.json#/definitions/GovernanceVote",
                packageName = "io.newm.kogmios.protocols.model",
                className = "Vote",
                wireValues = voteValues,
                serializeUsingName = false,
                includeEntriesAndFactory = true,
            )
        files["io/newm/kogmios/protocols/model/OpenEnums.kt"] = emitOpenEnums(parsed)
        files["io/newm/kogmios/protocols/model/Block.kt"] = emitBlocks(parsed)
        files["io/newm/kogmios/protocols/model/Script.kt"] = emitScripts(parsed)
        files["io/newm/kogmios/protocols/model/Tx.kt"] = emitTransactions(parsed)
        files["io/newm/kogmios/protocols/model/Certificate.kt"] = emitCertificates(parsed)
        files["io/newm/kogmios/protocols/model/GovernanceModels.kt"] = emitGovernance(parsed)
        files["io/newm/kogmios/protocols/model/ScriptPurpose.kt"] = emitScriptPurpose(parsed)
        files["io/newm/kogmios/protocols/model/DelegateRepresentative.kt"] = emitDelegateRepresentative(parsed)
        files["io/newm/kogmios/protocols/model/RelayResult.kt"] = emitRelayResult(parsed)
        files["io/newm/kogmios/protocols/model/ProtocolParametersModels.kt"] = emitProtocolParameterModels(parsed)
        files["io/newm/kogmios/protocols/model/result/ProtocolParametersResult.kt"] = emitProtocolParametersResult(parsed)
        files["io/newm/kogmios/protocols/model/result/GenesisConfigResult.kt"] = emitGenesisConfigResult(parsed)
        files["io/newm/kogmios/protocols/model/fault/Fault.kt"] = emitFaults(parsed)
        files["io/newm/kogmios/protocols/messages/OgmiosSchemaMetadata.kt"] = emitSchemaMetadata(parsed)
        return files
    }

    private fun verifySchemaParity(parsed: ParsedOgmiosSchemas) {
        val requiredUnions =
            listOf(
                "Block",
                "Script",
                "ScriptPurpose",
                "Certificate",
                "GovernanceAction",
                "GovernanceVoter",
                "DelegateRepresentative",
                "DelegateRepresentativeSummary",
                "Relay",
                "ConstitutionalCommitteeDelegate",
                "AccountBalanceInterval",
                "GenesisConfiguration",
            )
        requiredUnions.forEach { unionName ->
            if (unionName !in parsed.unions) {
                throw GradleException("Required schema union '$unionName' missing from parsed schemas")
            }
        }

        val requiredEnums =
            listOf(
                "Era",
                "EraWithGenesis",
                "Language",
                "CredentialOrigin",
                "InputSource",
                "Network",
                "VotingPeriod",
            )
        requiredEnums.forEach { enumName ->
            if (enumName !in parsed.enums) {
                throw GradleException("Required schema enum '$enumName' missing from parsed schemas")
            }
        }

        val unmappedFaultCodes = parsed.faults.keys - KNOWN_FAULT_CLASSES.keys
        if (unmappedFaultCodes.isNotEmpty()) {
            throw GradleException("Unmapped fault codes in ogmios.json: $unmappedFaultCodes")
        }
    }

    private fun wireToPascalIdentifier(wire: String): String =
        wire
            .split(Regex("[^A-Za-z0-9]+"))
            .filter { it.isNotEmpty() }
            .joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }

    private fun wireToScreamingSnake(wire: String): String =
        wire
            .replace(Regex("([a-z0-9])([A-Z])"), "$1_$2")
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
            .uppercase()

    private fun wireToCamelIdentifier(wire: String): String {
        val pascal = wireToPascalIdentifier(wire)
        return pascal.replaceFirstChar { it.lowercaseChar() }
    }

    private fun renderOpenEnum(
        sourceComment: String,
        packageName: String,
        className: String,
        wireValues: List<String>,
        serializeUsingName: Boolean,
        includeEntriesAndFactory: Boolean,
        includeHeaderAndPackage: Boolean = true,
    ): String {
        val variants =
            wireValues.map { wire ->
                Triple(wire, wireToPascalIdentifier(wire), wireToScreamingSnake(wire))
            }
        val sb = StringBuilder()
        if (includeHeaderAndPackage) {
            sb.appendLine("// GENERATED BY generateOgmiosModels FROM $sourceComment — DO NOT EDIT.")
            sb.appendLine("package $packageName")
            sb.appendLine()
            sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
            sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
            sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
            sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
            sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
            sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
            sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonDeserialize")
            sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
            sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
            sb.appendLine("import com.fasterxml.jackson.databind.node.TextNode")
            sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
            sb.appendLine()
        }
        sb.appendLine("@JsonDeserialize(using = ${className}Deserializer::class)")
        sb.appendLine("@JsonSerialize(using = ${className}Serializer::class)")
        sb.appendLine("sealed interface $className {")
        sb.appendLine("    val name: String")
        sb.appendLine("    val wireValue: String")
        sb.appendLine()
        variants.forEach { (wire, pascal, constName) ->
            sb.appendLine("    data object $pascal : $className {")
            sb.appendLine("        override val name: String = \"$constName\"")
            sb.appendLine("        override val wireValue: String = \"$wire\"")
            sb.appendLine("    }")
            sb.appendLine()
        }
        sb.appendLine("    data class Unknown(")
        sb.appendLine("        override val wireValue: String,")
        sb.appendLine("        @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("        val raw: JsonNode = TextNode.valueOf(wireValue),")
        sb.appendLine("    ) : $className {")
        sb.appendLine("        override val name: String")
        sb.appendLine("            get() = wireValue")
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    companion object {")
        variants.forEach { (_, pascal, constName) ->
            sb.appendLine("        val $constName: $className = $pascal")
        }
        if (includeEntriesAndFactory) {
            sb.appendLine()
            sb.appendLine("        fun entries(): List<$className> = listOf(${variants.joinToString(", ") { it.second }})")
            sb.appendLine()
            sb.appendLine("        fun fromWireValue(value: String): $className =")
            sb.appendLine("            when (value.lowercase()) {")
            variants.forEach { (wire, pascal, _) ->
                sb.appendLine("                \"${wire.lowercase()}\" -> $pascal")
            }
            sb.appendLine("                else -> Unknown(wireValue = value, raw = TextNode.valueOf(value))")
            sb.appendLine("            }")
        }
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine("internal class ${className}Deserializer : StdDeserializer<$className>($className::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): $className {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        if (node.isTextual) {")
        sb.appendLine("            val text = node.textValue()")
        sb.appendLine("            return when (text.lowercase()) {")
        variants.forEach { (wire, pascal, _) ->
            sb.appendLine("                \"${wire.lowercase()}\" -> $className.$pascal")
        }
        sb.appendLine("                else -> $className.Unknown(wireValue = text, raw = node)")
        sb.appendLine("            }")
        sb.appendLine("        }")
        sb.appendLine("        return $className.Unknown(wireValue = node.asText(\"\"), raw = node)")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine("internal class ${className}Serializer : JsonSerializer<$className>() {")
        sb.appendLine("    override fun serialize(")
        sb.appendLine("        value: $className,")
        sb.appendLine("        generator: JsonGenerator,")
        sb.appendLine("        serializers: SerializerProvider,")
        sb.appendLine("    ) {")
        sb.appendLine("        when (value) {")
        sb.appendLine("            is $className.Unknown -> DeepJsonNodeSerializer().serialize(value.raw, generator, serializers)")
        val wireField = if (serializeUsingName) "name" else "wireValue"
        sb.appendLine("            else -> generator.writeString(value.$wireField)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        return sb.toString()
    }

    private fun emitOpenEnums(parsed: ParsedOgmiosSchemas): String {
        val redeemerPurposeValues =
            parsed.objects
                .getValue("RedeemerPointer")
                .properties
                .first { it.wireName == "purpose" }
                .schemaNode
                .get("enum")
                .map { it.asText() }

        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/cardano.json — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonDeserialize")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import com.fasterxml.jackson.databind.node.TextNode")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine()
        val enumDefinitions =
            listOf(
                "PlutusLanguage" to parsed.enums.getValue("Language").values,
                "CredentialOrigin" to parsed.enums.getValue("CredentialOrigin").values,
                "InputSource" to parsed.enums.getValue("InputSource").values,
                "CardanoNetwork" to parsed.enums.getValue("Network").values,
                "VotingPeriod" to parsed.enums.getValue("VotingPeriod").values,
                "RedeemerPurpose" to redeemerPurposeValues,
            )
        enumDefinitions.forEachIndexed { index, (enumClassName, values) ->
            sb.append(
                renderOpenEnum(
                    sourceComment = "schema/v7.0.0/cardano.json",
                    packageName = "io.newm.kogmios.protocols.model",
                    className = enumClassName,
                    wireValues = values,
                    serializeUsingName = false,
                    includeEntriesAndFactory = true,
                    includeHeaderAndPackage = false,
                ),
            )
            if (index < enumDefinitions.lastIndex) {
                sb.appendLine()
            }
        }
        return sb.toString()
    }

    private fun isNullableSchemaNode(node: JsonNode): Boolean {
        val union = node.get("oneOf") ?: node.get("anyOf") ?: return false
        return union.any { branch ->
            branch.path("type").asText() == "null" ||
                branch.path("\$ref").asText().endsWith("/Null")
        }
    }

    private fun resolveSchemaKotlinType(
        ownerName: String,
        wireName: String,
        node: JsonNode,
    ): String {
        val ref = node.get("\$ref")?.asText()
        if (ref != null) {
            val refKey = ref.substringAfterLast('/')
            return when (refKey) {
                "Digest<Any>",
                "Digest<Blake2b, 224>",
                "Digest<Blake2b, 256>",
                "Datum",
                "RewardAccount",
                "StakePoolId",
                "PolicyId",
                "Signature",
                "ChainCode",
                "AddressAttributes",
                "Address",
                "StakeAddress",
                "TransactionId",
                "VrfOutput",
                "VrfProof",
                "KesVerificationKey",
                "ExtendedVerificationKey",
                "InputSource",
                "Network",
                "CredentialOrigin",
                "Nonce",
                "RedeemerData",
                -> {
                    "String"
                }

                "Value<AdaOnly>", "Value<Delta>" -> {
                    "Ada"
                }

                "Value" -> {
                    "UtxoOutputValue"
                }

                "NumberOfBytes" -> {
                    "BytesSize"
                }

                "Ratio" -> {
                    "BigFraction"
                }

                "UtcTime" -> {
                    "Instant"
                }

                "SlotLength" -> {
                    "Milliseconds"
                }

                "RelativeTime" -> {
                    "Seconds"
                }

                "UInt8", "UInt16", "UInt64", "Int64", "AssetQuantity", "SafeZone", "Epoch", "BlockHeight", "Slot", "BootstrapProtocolId" -> {
                    "BigInteger"
                }

                "UInt32" -> {
                    "Int"
                }

                "NetworkMagic" -> {
                    "Long"
                }

                "Transaction" -> {
                    "Tx"
                }

                "SubTransaction" -> {
                    "SubTransaction"
                }

                "TopLevelGuard" -> {
                    "TopLevelGuard"
                }

                "AccountBalanceInterval" -> {
                    "AccountBalanceInterval"
                }

                "TransactionOutput" -> {
                    "UtxoOutput"
                }

                "TransactionOutputReference" -> {
                    if (ownerName == "Transaction" || ownerName == "SubTransaction") {
                        "UtxoInput"
                    } else {
                        "UtxoOutputReference"
                    }
                }

                "Withdrawals", "Credits", "RewardTransfer" -> {
                    "Map<String, Ada>"
                }

                "CostModel" -> {
                    "List<BigInteger>"
                }

                "Bound" -> {
                    "Bound"
                }

                "EraParameters" -> {
                    "EraParameters"
                }

                "GenesisDelegate" -> {
                    "GenesisDelegate"
                }

                "MetadataLabels" -> {
                    "MetadataMap"
                }

                "ValidityInterval" -> {
                    "ValidityInterval"
                }

                "Assets" -> {
                    "Map<String, Map<String, BigInteger>>"
                }

                "Certificate" -> {
                    "Certificate"
                }

                "GovernanceProposal" -> {
                    "GovernanceProposal"
                }

                "GovernanceProposalReference" -> {
                    "GovernanceProposalReference"
                }

                "GovernanceVote" -> {
                    "GovernanceVote"
                }

                "GovernanceAction" -> {
                    "GovernanceAction"
                }

                "GovernanceVoter" -> {
                    "GovernanceVoter"
                }

                "Metadata" -> {
                    "TransactionMetadata"
                }

                "Signatory" -> {
                    "Signatory"
                }

                "Script" -> {
                    "Script"
                }

                "Script<Native>" -> {
                    "JsonNode"
                }

                "Redeemer" -> {
                    "TxRedeemer"
                }

                "CostModels" -> {
                    "PlutusCostModels"
                }

                "MinFeeReferenceScripts" -> {
                    "MinFeeReferenceScripts"
                }

                "ScriptExecutionPrices" -> {
                    "ExecutionPrices"
                }

                "ExecutionUnits" -> {
                    "ExecutionUnits"
                }

                "StakePoolVotingThresholds" -> {
                    "StakePoolVotingThresholds"
                }

                "DelegateRepresentativeVotingThresholds" -> {
                    "DelegateRepresentativeVotingThresholds"
                }

                "ProtocolVersion" -> {
                    "Version"
                }

                "SoftwareVersion" -> {
                    "Software"
                }

                "ProtocolParameters" -> {
                    "ProtocolParametersResult"
                }

                "ProposedProtocolParameters" -> {
                    "ProposedProtocolParameters"
                }

                "InitialDelegates" -> {
                    "List<GenesisDelegate>"
                }

                "GenesisStakePools" -> {
                    "ShelleyGenesisStakePools"
                }

                "Constitution" -> {
                    "ConwayConstitution"
                }

                "ConstitutionalCommitteeMemberSummary" -> {
                    "ConwayConstitutionalCommitteeMember"
                }

                "ConstitutionalCommitteeDelegate" -> {
                    "ConstitutionalCommitteeDelegate"
                }

                "DelegateRepresentative" -> {
                    "DelegateRepresentative"
                }

                "DelegateRepresentativeSummary" -> {
                    "DelegateRepresentativeSummary"
                }

                "Mandate" -> {
                    "Mandate"
                }

                "Anchor" -> {
                    "AnchorMetadata"
                }

                "Relay" -> {
                    "RelayResult"
                }

                "StakePool" -> {
                    "StakePoolRegistration"
                }

                "CertifiedVrf" -> {
                    if (ownerName == "Block<Praos>" && wireName == "nonce") "Nonce" else "CertifiedVrf"
                }

                "BootstrapOperationalCertificate" -> {
                    "OperationalCertificate"
                }

                "BootstrapProtocolParameters" -> {
                    "UpdatableParametersProposal"
                }

                "BootstrapProtocolUpdate" -> {
                    "Update"
                }

                "BootstrapVote" -> {
                    "UpdateVote"
                }

                else -> {
                    throw GradleException(
                        "Unmapped schema \$ref '$ref' on property '$ownerName.$wireName'. " +
                            "Update KotlinModelEmitter type mappings.",
                    )
                }
            }
        }

        val union = node.get("oneOf") ?: node.get("anyOf")
        if (union != null) {
            val nonNullBranches =
                union.filterNot { branch ->
                    branch.path("type").asText() == "null" ||
                        branch.path("\$ref").asText().endsWith("/Null")
                }
            if (nonNullBranches.all { b ->
                    b.path("type").asText() == "string" ||
                        b.path("\$ref").asText().contains("Digest<")
                }
            ) {
                return "String"
            }
            if (nonNullBranches.size == 1) {
                val single = nonNullBranches.single()
                if (single.path("type").asText() == "object" && single.path("properties").has("hash")) {
                    return "GuardrailsHash"
                }
                return resolveSchemaKotlinType(ownerName, wireName, single)
            }
        }

        return when (node.path("type").asText()) {
            "string" -> {
                "String"
            }

            "integer" -> {
                "Int"
            }

            "number" -> {
                "Double"
            }

            "boolean" -> {
                "Boolean"
            }

            "array" -> {
                val items =
                    node.get("items")
                        ?: throw GradleException("Array schema missing 'items' on '$ownerName.$wireName'")
                val elemType = resolveSchemaKotlinType(ownerName, wireName, items)
                "List<$elemType>"
            }

            "object" -> {
                val addProps = node.get("additionalProperties")
                if (addProps != null && addProps.isObject) {
                    val valueType = resolveSchemaKotlinType(ownerName, wireName, addProps)
                    "Map<String, $valueType>"
                } else {
                    throw GradleException(
                        "Unmapped inline object schema on '$ownerName.$wireName'. " +
                            "Provide a dedicated type override in KotlinModelEmitter.",
                    )
                }
            }

            else -> {
                throw GradleException(
                    "Unmapped schema property '$ownerName.$wireName': $node",
                )
            }
        }
    }

    private fun renderSchemaDataClass(
        className: String,
        spec: SchemaObjectSpec,
        classAnnotations: List<String> = emptyList(),
        implementsClause: String? = null,
        virtualDiscriminatorProperty: Pair<String, String>? = null,
        overrideFields: Set<String> = emptySet(),
        overrides: Map<String, PropertyOverride> = emptyMap(),
        extraBodyLines: List<String> = emptyList(),
    ): String {
        val sb = StringBuilder()
        classAnnotations.forEach { ann -> sb.appendLine(ann) }
        sb.appendLine("data class $className(")
        val emittedProps =
            spec.properties.filterNot { prop ->
                virtualDiscriminatorProperty != null && prop.wireName == virtualDiscriminatorProperty.first
            }
        if (emittedProps.isEmpty()) {
            throw GradleException("Cannot emit data class '$className' with zero constructor properties")
        }
        emittedProps.forEach { prop ->
            val ov = overrides[prop.wireName] ?: PropertyOverride()
            val kotlinName = ov.kotlinName ?: prop.wireName
            val baseType =
                ov.kotlinType
                    ?: if (ov.uint64Long) {
                        "Long"
                    } else {
                        resolveSchemaKotlinType(spec.name, prop.wireName, prop.schemaNode)
                    }
            val nullableUnion = isNullableSchemaNode(prop.schemaNode)
            val isRequired = prop.required && !nullableUnion && !ov.forceNullableOptional && !ov.defaultEmptyList
            val overridePrefix = if (prop.wireName in overrideFields) "override " else ""

            if (isRequired) {
                sb.appendLine("    @param:JsonProperty(value = \"${prop.wireName}\", required = true)")
                if (ov.jsonAlias != null) {
                    sb.appendLine("    @param:JsonAlias(\"${ov.jsonAlias}\")")
                }
                if (ov.uint64Long) {
                    sb.appendLine("    @param:JsonDeserialize(using = UInt64LongDeserializer::class)")
                }
                sb.appendLine("    @get:JsonProperty(\"${prop.wireName}\")")
                if (ov.uint64Long) {
                    sb.appendLine("    @get:JsonSerialize(using = UInt64LongSerializer::class)")
                }
                if (ov.deepJsonNode) {
                    sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
                }
                val defaultSuffix = if (ov.defaultExpr != null) " = ${ov.defaultExpr}" else ""
                sb.appendLine("    ${overridePrefix}val $kotlinName: $baseType$defaultSuffix,")
            } else if (ov.defaultEmptyList) {
                sb.appendLine("    @param:JsonProperty(\"${prop.wireName}\")")
                sb.appendLine("    @get:JsonProperty(\"${prop.wireName}\")")
                sb.appendLine("    ${overridePrefix}val $kotlinName: $baseType = emptyList(),")
            } else if (ov.defaultExpr != null) {
                sb.appendLine("    @param:JsonProperty(\"${prop.wireName}\")")
                sb.appendLine("    @get:JsonProperty(\"${prop.wireName}\")")
                sb.appendLine("    ${overridePrefix}val $kotlinName: $baseType = ${ov.defaultExpr},")
            } else {
                if (ov.jsonAlias != null) {
                    sb.appendLine("    @param:JsonAlias(\"${ov.jsonAlias}\")")
                }
                if (ov.includeNonNullAnnotation) {
                    sb.appendLine("    @get:JsonInclude(JsonInclude.Include.NON_NULL)")
                }
                sb.appendLine("    ${overridePrefix}val $kotlinName: $baseType? = null,")
            }
        }
        val suffix = if (implementsClause != null) " : $implementsClause" else ""
        if (virtualDiscriminatorProperty == null && extraBodyLines.isEmpty()) {
            sb.append(")$suffix")
        } else {
            sb.appendLine(")$suffix {")
            if (virtualDiscriminatorProperty != null) {
                val (discName, discVal) = virtualDiscriminatorProperty
                sb.appendLine("    @get:JsonProperty(\"$discName\")")
                sb.appendLine("    val $discName: String = \"$discVal\"")
                if (extraBodyLines.isNotEmpty()) {
                    sb.appendLine()
                }
            }
            extraBodyLines.forEach { line ->
                if (line.isEmpty()) {
                    sb.appendLine()
                } else {
                    sb.appendLine("    $line")
                }
            }
            sb.append("}")
        }
        return sb.toString()
    }

    private fun renderUnknownSerializer(
        serializerName: String,
        unknownClassName: String,
    ): String =
        """
        internal class $serializerName : JsonSerializer<$unknownClassName>() {
            override fun serialize(
                value: $unknownClassName,
                generator: JsonGenerator,
                serializers: SerializerProvider,
            ) {
                DeepJsonNodeSerializer().serialize(value.raw, generator, serializers)
            }
        }
        """.trimIndent()

    private fun renderSingletonSerializer(
        serializerName: String,
        singletonClassName: String,
        discriminatorField: String,
        discriminatorValue: String,
    ): String =
        """
        internal class $serializerName : JsonSerializer<$singletonClassName>() {
            override fun serialize(
                value: $singletonClassName,
                generator: JsonGenerator,
                serializers: SerializerProvider,
            ) {
                generator.writeStartObject()
                generator.writeStringField("$discriminatorField", "$discriminatorValue")
                generator.writeEndObject()
            }
        }
        """.trimIndent()

    private fun emitSerializers(): String =
        """
        // GENERATED BY generateOgmiosModels FROM schema/v7.0.0/{cardano.json,ogmios.json} — DO NOT EDIT.
        package io.newm.kogmios.serializers

        import com.fasterxml.jackson.core.JsonGenerator
        import com.fasterxml.jackson.core.JsonParser
        import com.fasterxml.jackson.databind.DeserializationContext
        import com.fasterxml.jackson.databind.DeserializationFeature
        import com.fasterxml.jackson.databind.JsonNode
        import com.fasterxml.jackson.databind.JsonSerializer
        import com.fasterxml.jackson.databind.SerializerProvider
        import com.fasterxml.jackson.databind.deser.std.StdDeserializer
        import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException
        import com.fasterxml.jackson.databind.module.SimpleModule
        import io.newm.kogmios.protocols.model.AccountBalanceInterval
        import io.newm.kogmios.protocols.model.AccountBalanceIntervalDeserializer
        import io.newm.kogmios.protocols.model.Block
        import io.newm.kogmios.protocols.model.BlockDeserializer
        import io.newm.kogmios.protocols.model.Certificate
        import io.newm.kogmios.protocols.model.CertificateDeserializer
        import io.newm.kogmios.protocols.model.ConstitutionalCommitteeDelegate
        import io.newm.kogmios.protocols.model.ConstitutionalCommitteeDelegateDeserializer
        import io.newm.kogmios.protocols.model.DelegateRepresentative
        import io.newm.kogmios.protocols.model.DelegateRepresentativeDeserializer
        import io.newm.kogmios.protocols.model.DelegateRepresentativeSummary
        import io.newm.kogmios.protocols.model.DelegateRepresentativeSummaryDeserializer
        import io.newm.kogmios.protocols.model.GovernanceAction
        import io.newm.kogmios.protocols.model.GovernanceActionDeserializer
        import io.newm.kogmios.protocols.model.GovernanceVoter
        import io.newm.kogmios.protocols.model.GovernanceVoterDeserializer
        import io.newm.kogmios.protocols.model.RelayResult
        import io.newm.kogmios.protocols.model.RelayResultDeserializer
        import io.newm.kogmios.protocols.model.Script
        import io.newm.kogmios.protocols.model.ScriptDeserializer
        import io.newm.kogmios.protocols.model.ScriptPurpose
        import io.newm.kogmios.protocols.model.ScriptPurposeDeserializer
        import io.newm.kogmios.protocols.model.Voter
        import io.newm.kogmios.protocols.model.VoterDeserializer
        import io.newm.kogmios.protocols.model.fault.Fault
        import io.newm.kogmios.protocols.model.fault.FaultDeserializer
        import io.newm.kogmios.protocols.model.result.GenesisConfigResult
        import io.newm.kogmios.protocols.model.result.GenesisConfigResultDeserializer
        import java.math.BigInteger

        internal fun SimpleModule.registerGeneratedOgmiosCodecs() {
            addDeserializer(Block::class.java, BlockDeserializer())
            addDeserializer(Script::class.java, ScriptDeserializer())
            addDeserializer(AccountBalanceInterval::class.java, AccountBalanceIntervalDeserializer())
            addDeserializer(Certificate::class.java, CertificateDeserializer())
            addDeserializer(ConstitutionalCommitteeDelegate::class.java, ConstitutionalCommitteeDelegateDeserializer())
            addDeserializer(GovernanceAction::class.java, GovernanceActionDeserializer())
            addDeserializer(GovernanceVoter::class.java, GovernanceVoterDeserializer())
            addDeserializer(Voter::class.java, VoterDeserializer())
            addDeserializer(ScriptPurpose::class.java, ScriptPurposeDeserializer())
            addDeserializer(DelegateRepresentative::class.java, DelegateRepresentativeDeserializer())
            addDeserializer(DelegateRepresentativeSummary::class.java, DelegateRepresentativeSummaryDeserializer())
            addDeserializer(RelayResult::class.java, RelayResultDeserializer())
            addDeserializer(GenesisConfigResult::class.java, GenesisConfigResultDeserializer())
            addDeserializer(Fault::class.java, FaultDeserializer())
        }

        internal object UInt64LongDeserializer : StdDeserializer<Long>(Long::class.java) {
            private val MIN_INT64: BigInteger = BigInteger.valueOf(Long.MIN_VALUE)
            private val MAX_UINT64: BigInteger = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)

            override fun deserialize(
                parser: JsonParser,
                context: DeserializationContext,
            ): Long {
                if (!parser.currentToken().isNumeric || !parser.currentToken().isScalarValue) {
                    return context.reportInputMismatch(Long::class.java, "Expected integer value for UInt64")
                }
                val big = parser.bigIntegerValue
                if (big < MIN_INT64 || big > MAX_UINT64) {
                    return context.reportInputMismatch(Long::class.java, "Integer out of UInt64 range: ${'$'}big")
                }
                return big.toLong()
            }
        }

        internal object UInt64LongSerializer : JsonSerializer<Long>() {
            override fun serialize(
                value: Long,
                generator: JsonGenerator,
                serializers: SerializerProvider,
            ) {
                if (value >= 0L) {
                    generator.writeNumber(value)
                } else {
                    generator.writeNumber(BigInteger(java.lang.Long.toUnsignedString(value)))
                }
            }
        }

        internal object GeneratedUnionSupport {
            fun requireObject(
                node: JsonNode,
                context: DeserializationContext,
                targetClass: Class<*>,
            ): Boolean {
                if (!node.isObject) {
                    context.reportInputMismatch<Any>(targetClass, "Expected JSON object for ${'$'}{targetClass.simpleName}")
                    return false
                }
                return true
            }

            fun assertOnlyKnownFields(
                node: JsonNode,
                context: DeserializationContext,
                targetClass: Class<*>,
                allowedFields: Set<String>,
            ) {
                if (!context.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)) {
                    return
                }
                val names = node.fieldNames()
                while (names.hasNext()) {
                    val field = names.next()
                    if (field !in allowedFields) {
                        throw UnrecognizedPropertyException.from(
                            context.parser,
                            targetClass,
                            field,
                            allowedFields,
                        )
                    }
                }
            }
        }
        """.trimIndent()

    private fun emitBlocks(parsed: ParsedOgmiosSchemas): String {
        val blockUnion = parsed.unions.getValue("Block")
        val blockPraosSpec = parsed.objects.getValue("Block<Praos>")
        val blockBftSpec = parsed.objects.getValue("Block<BFT>")
        val blockEbbSpec = parsed.objects.getValue("Block<EBB>")
        val opCertSpec = parsed.objects.getValue("OperationalCertificate")
        val bftProtocolSpec =
            OgmiosSchemaParser.parseObject(
                "BootstrapProtocol",
                blockBftSpec.properties.first { it.wireName == "protocol" }.schemaNode,
            )
        val updateSpec = parsed.objects.getValue("BootstrapProtocolUpdate")
        val updateProposalSpec =
            OgmiosSchemaParser.parseObject(
                "BootstrapUpdateProposal",
                updateSpec.properties.first { it.wireName == "proposal" }.schemaNode,
            )
        val updatableParamsSpec = parsed.objects.getValue("BootstrapProtocolParameters")

        val blockClassByDiscriminator =
            linkedMapOf(
                "praos" to "BlockPraos",
                "bft" to "BlockBFT",
                "ebb" to "BlockEBB",
            )
        val unknownDiscriminators =
            blockUnion.variants.mapNotNull { it.discriminatorValue }.toSet() - blockClassByDiscriminator.keys
        if (unknownDiscriminators.isNotEmpty()) {
            throw GradleException("Unmapped Block discriminators in cardano.json: $unknownDiscriminators")
        }

        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/cardano.json#/definitions/Block — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnoreProperties")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonDeserialize")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongSerializer")
        sb.appendLine("import java.math.BigInteger")
        sb.appendLine("import org.apache.commons.numbers.fraction.BigFraction")
        sb.appendLine()
        sb.appendLine("sealed interface Block {")
        sb.appendLine("    val era: String")
        sb.appendLine("    val id: String")
        sb.appendLine("    val ancestor: String")
        sb.appendLine("    val height: Long")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "BlockPraos",
                spec = blockPraosSpec,
                classAnnotations = listOf("@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)"),
                implementsClause = "Block",
                virtualDiscriminatorProperty = "type" to "praos",
                overrideFields = setOf("era", "id", "ancestor", "height"),
                overrides =
                    mapOf(
                        "nonce" to PropertyOverride(kotlinType = "Nonce", includeNonNullAnnotation = true),
                        "height" to PropertyOverride(uint64Long = true),
                        "slot" to PropertyOverride(uint64Long = true),
                        "transactions" to PropertyOverride(defaultEmptyList = true),
                        "protocol" to PropertyOverride(kotlinType = "ProtocolVersion"),
                        "issuer" to PropertyOverride(kotlinType = "IssuerPraos"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "BlockBFT",
                spec = blockBftSpec,
                classAnnotations = listOf("@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)"),
                implementsClause = "Block",
                virtualDiscriminatorProperty = "type" to "bft",
                overrideFields = setOf("era", "id", "ancestor", "height"),
                overrides =
                    mapOf(
                        "height" to PropertyOverride(uint64Long = true),
                        "slot" to PropertyOverride(uint64Long = true),
                        "transactions" to PropertyOverride(defaultEmptyList = true),
                        "operationalCertificates" to PropertyOverride(defaultEmptyList = true),
                        "protocol" to PropertyOverride(kotlinType = "Protocol"),
                        "issuer" to PropertyOverride(kotlinType = "VerificationKey"),
                        "delegate" to PropertyOverride(kotlinType = "VerificationKey"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "BlockEBB",
                spec = blockEbbSpec,
                classAnnotations = listOf("@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)"),
                implementsClause = "Block",
                virtualDiscriminatorProperty = "type" to "ebb",
                overrideFields = setOf("era", "id", "ancestor", "height"),
                overrides = mapOf("height" to PropertyOverride(uint64Long = true)),
            ),
        )
        sb.appendLine()
        sb.appendLine("@JsonSerialize(using = BlockUnknownSerializer::class)")
        sb.appendLine("data class BlockUnknown(")
        sb.appendLine("    val type: String?,")
        sb.appendLine("    override val era: String = \"\",")
        sb.appendLine("    override val id: String = \"\",")
        sb.appendLine("    override val ancestor: String = \"\",")
        sb.appendLine("    override val height: Long = 0L,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : Block")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "OperationalCertificatePraos",
                spec = opCertSpec,
                overrides =
                    mapOf(
                        "count" to PropertyOverride(uint64Long = true),
                        "sigma" to PropertyOverride(includeNonNullAnnotation = true),
                        "kes" to PropertyOverride(kotlinType = "Kes"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "Protocol",
                spec = bftProtocolSpec,
                overrides =
                    mapOf(
                        "id" to PropertyOverride(kotlinType = "Long", forceNullableOptional = true, defaultExpr = "0L"),
                        "update" to PropertyOverride(includeNonNullAnnotation = true),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "Update",
                spec = updateSpec,
                overrides =
                    mapOf(
                        "proposal" to PropertyOverride(kotlinType = "UpdateProposal", includeNonNullAnnotation = true),
                        "votes" to PropertyOverride(defaultEmptyList = true),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "UpdateProposal",
                spec = updateProposalSpec,
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "UpdatableParametersProposal",
                spec = updatableParamsSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
            ),
        )
        sb.appendLine()
        sb.appendLine("internal class BlockDeserializer : StdDeserializer<Block>(Block::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): Block {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, Block::class.java)")
        sb.appendLine("        val discriminator = node.get(\"type\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (discriminator) {")
        blockUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("Missing Block discriminator")
            val targetClass = blockClassByDiscriminator.getValue(disc)
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, $targetClass::class.java)")
        }
        sb.appendLine("            else ->")
        sb.appendLine("                BlockUnknown(")
        sb.appendLine("                    type = discriminator,")
        sb.appendLine("                    era = node.path(\"era\").asText(\"\"),")
        sb.appendLine("                    id = node.path(\"id\").asText(\"\"),")
        sb.appendLine("                    ancestor = node.path(\"ancestor\").asText(\"\"),")
        sb.appendLine("                    height = node.path(\"height\").bigIntegerValue()?.toLong() ?: 0L,")
        sb.appendLine("                    raw = node,")
        sb.appendLine("                )")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("BlockUnknownSerializer", "BlockUnknown"))
        return sb.toString()
    }

    private fun emitScripts(parsed: ParsedOgmiosSchemas): String {
        val scriptUnion = parsed.unions.getValue("Script")
        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/cardano.json#/definitions/Script — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnoreProperties")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine("import io.newm.kogmios.serializers.jsonNodeHashCode")
        sb.appendLine("import io.newm.kogmios.serializers.jsonNodesEqual")
        sb.appendLine()
        sb.appendLine("sealed interface Script")
        sb.appendLine()

        val variantClasses = linkedMapOf<String, String>()
        scriptUnion.variants.forEach { variant ->
            val lang = variant.discriminatorValue ?: throw GradleException("Script variant missing language discriminator")
            val className =
                if (lang == "native") {
                    "ScriptNative"
                } else if (lang.startsWith("plutus:")) {
                    "Script" + wireToPascalIdentifier(lang)
                } else {
                    throw GradleException("Unmapped Script language '$lang' in cardano.json")
                }
            variantClasses[lang] = className
            val variantObjSpec =
                SchemaObjectSpec(
                    name = className,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            val extraLines =
                if (lang == "native") {
                    listOf(
                        "override fun equals(other: Any?): Boolean {",
                        "    if (this === other) return true",
                        "    if (other !is ScriptNative) return false",
                        "    if (cbor != other.cbor) return false",
                        "    return jsonNodesEqual(json, other.json)",
                        "}",
                        "",
                        "override fun hashCode(): Int = 31 * jsonNodeHashCode(json) + (cbor?.hashCode() ?: 0)",
                        "",
                        "override fun toString(): String = \"ScriptNative(json=<omitted>, cbor=${'$'}cbor)\"",
                    )
                } else {
                    emptyList()
                }
            sb.appendLine(
                renderSchemaDataClass(
                    className = className,
                    spec = variantObjSpec,
                    classAnnotations = listOf("@JsonIgnoreProperties(value = [\"language\"], allowGetters = true)"),
                    implementsClause = "Script",
                    virtualDiscriminatorProperty = "language" to lang,
                    overrides =
                        mapOf(
                            "json" to PropertyOverride(deepJsonNode = true),
                            "cbor" to PropertyOverride(includeNonNullAnnotation = true),
                        ),
                    extraBodyLines = extraLines,
                ),
            )
            sb.appendLine()
        }

        sb.appendLine("@JsonSerialize(using = ScriptUnknownSerializer::class)")
        sb.appendLine("data class ScriptUnknown(")
        sb.appendLine("    val language: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : Script")
        sb.appendLine()
        sb.appendLine("internal class ScriptDeserializer : StdDeserializer<Script>(Script::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): Script {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, Script::class.java)")
        sb.appendLine("        val language = node.get(\"language\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (language) {")
        variantClasses.forEach { (lang, className) ->
            sb.appendLine("            \"$lang\" -> context.readTreeAsValue(node, $className::class.java)")
        }
        sb.appendLine("            else -> ScriptUnknown(language = language, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("ScriptUnknownSerializer", "ScriptUnknown"))
        return sb.toString()
    }

    private fun emitTransactions(parsed: ParsedOgmiosSchemas): String {
        val txSpec = parsed.objects.getValue("Transaction")
        val subTxSpec = parsed.objects.getValue("SubTransaction")
        val topLevelGuardSpec = parsed.objects.getValue("TopLevelGuard")
        val treasurySpec =
            OgmiosSchemaParser.parseObject(
                "TxTreasury",
                txSpec.properties.first { it.wireName == "treasury" }.schemaNode,
            )
        val intervalUnion = parsed.unions.getValue("AccountBalanceInterval")

        val sb = StringBuilder()
        sb.appendLine(
            "// GENERATED BY generateOgmiosModels FROM " +
                "schema/v7.0.0/cardano.json#/definitions/{Transaction,SubTransaction,TopLevelGuard,AccountBalanceInterval} — DO NOT EDIT.",
        )
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine("import java.math.BigInteger")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "Tx",
                spec = txSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
                overrides =
                    mapOf(
                        "outputs" to PropertyOverride(defaultEmptyList = true),
                        "treasury" to PropertyOverride(kotlinType = "TxTreasury"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "SubTransaction",
                spec = subTxSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
                overrides =
                    mapOf(
                        "outputs" to PropertyOverride(defaultEmptyList = true),
                        "treasury" to PropertyOverride(kotlinType = "TxTreasury"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "TxTreasury",
                spec = treasurySpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "TopLevelGuard",
                spec = topLevelGuardSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
            ),
        )
        sb.appendLine()
        sb.appendLine("sealed interface AccountBalanceInterval")
        sb.appendLine()

        val expectedIntervalTitles =
            setOf("AccountBalanceIntervalAtLeast", "AccountBalanceIntervalAtMost", "AccountBalanceIntervalWithin")
        intervalUnion.variants.forEach { variant ->
            if (variant.title !in expectedIntervalTitles) {
                throw GradleException("Unmapped AccountBalanceInterval branch '${variant.title}'")
            }
            val variantSpec =
                SchemaObjectSpec(
                    name = variant.title,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            sb.appendLine(
                renderSchemaDataClass(
                    className = variant.title,
                    spec = variantSpec,
                    implementsClause = "AccountBalanceInterval",
                ),
            )
            sb.appendLine()
        }

        sb.appendLine("@JsonSerialize(using = AccountBalanceIntervalUnknownSerializer::class)")
        sb.appendLine("data class AccountBalanceIntervalUnknown(")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : AccountBalanceInterval")
        sb.appendLine()
        sb.appendLine(
            """
            internal class AccountBalanceIntervalDeserializer :
                StdDeserializer<AccountBalanceInterval>(AccountBalanceInterval::class.java) {
                override fun deserialize(
                    parser: JsonParser,
                    context: DeserializationContext,
                ): AccountBalanceInterval {
                    val node = context.readTree(parser)
                    GeneratedUnionSupport.requireObject(node, context, AccountBalanceInterval::class.java)
                    val hasAtLeast = node.has("atLeast")
                    val hasAtMost = node.has("atMost")
                    return when {
                        hasAtLeast && hasAtMost -> context.readTreeAsValue(node, AccountBalanceIntervalWithin::class.java)
                        hasAtLeast -> context.readTreeAsValue(node, AccountBalanceIntervalAtLeast::class.java)
                        hasAtMost -> context.readTreeAsValue(node, AccountBalanceIntervalAtMost::class.java)
                        else -> AccountBalanceIntervalUnknown(raw = node)
                    }
                }
            }
            """.trimIndent(),
        )
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("AccountBalanceIntervalUnknownSerializer", "AccountBalanceIntervalUnknown"))
        return sb.toString()
    }

    private fun emitCertificates(parsed: ParsedOgmiosSchemas): String {
        val certUnion = parsed.unions.getValue("Certificate")
        val ccDelegateUnion = parsed.unions.getValue("ConstitutionalCommitteeDelegate")
        val stakePoolSpec = parsed.objects.getValue("StakePool")
        val anchorSpec = parsed.objects.getValue("Anchor")

        val certClassByDiscriminator =
            linkedMapOf(
                "stakeDelegation" to "StakeDelegationCertificate",
                "stakeCredentialRegistration" to "StakeCredentialRegistrationCertificate",
                "stakeCredentialDeregistration" to "StakeCredentialDeregistrationCertificate",
                "stakePoolRegistration" to "StakePoolRegistrationCertificate",
                "stakePoolRetirement" to "StakePoolRetirementCertificate",
                "genesisDelegation" to "GenesisDelegationCertificate",
                "constitutionalCommitteeDelegation" to "ConstitutionalCommitteeDelegationCertificate",
                "constitutionalCommitteeRetirement" to "ConstitutionalCommitteeRetirementCertificate",
                "delegateRepresentativeRegistration" to "DelegateRepresentativeRegistrationCertificate",
                "delegateRepresentativeUpdate" to "DelegateRepresentativeUpdateCertificate",
                "delegateRepresentativeRetirement" to "DelegateRepresentativeRetirementCertificate",
            )
        val unmappedCerts =
            certUnion.variants.mapNotNull { it.discriminatorValue }.toSet() - certClassByDiscriminator.keys
        if (unmappedCerts.isNotEmpty()) {
            throw GradleException("Unmapped Certificate discriminators in cardano.json: $unmappedCerts")
        }

        val retirementBranch = certUnion.variants.first { it.discriminatorValue == "stakePoolRetirement" }
        val poolRetirementSpec =
            OgmiosSchemaParser.parseObject(
                "PoolRetirement",
                retirementBranch.properties.first { it.wireName == "stakePool" }.schemaNode,
            )

        val sb = StringBuilder()
        sb.appendLine(
            "// GENERATED BY generateOgmiosModels FROM " +
                "schema/v7.0.0/cardano.json#/definitions/{Certificate,ConstitutionalCommitteeDelegate} — DO NOT EDIT.",
        )
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnoreProperties")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonDeserialize")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongSerializer")
        sb.appendLine("import org.apache.commons.numbers.fraction.BigFraction")
        sb.appendLine()
        sb.appendLine("sealed interface Certificate")
        sb.appendLine()

        certUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("Certificate variant missing type discriminator")
            val className = certClassByDiscriminator.getValue(disc)
            val variantSpec =
                SchemaObjectSpec(
                    name = className,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            val hasOptional = variant.properties.any { it.wireName != "type" && (!it.required || isNullableSchemaNode(it.schemaNode)) }
            val anns =
                buildList {
                    add("@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)")
                    if (hasOptional) {
                        add("@JsonInclude(JsonInclude.Include.NON_NULL)")
                    }
                }
            val propOverrides =
                when (disc) {
                    "stakeDelegation" -> {
                        mapOf("stakePool" to PropertyOverride(kotlinType = "StakePool"))
                    }

                    "stakePoolRetirement" -> {
                        mapOf("stakePool" to PropertyOverride(kotlinType = "PoolRetirement"))
                    }

                    "genesisDelegation" -> {
                        mapOf(
                            "delegate" to PropertyOverride(kotlinType = "IdHashWithVrf"),
                            "issuer" to PropertyOverride(kotlinType = "IdHash"),
                        )
                    }

                    "constitutionalCommitteeDelegation", "constitutionalCommitteeRetirement" -> {
                        mapOf("member" to PropertyOverride(kotlinType = "IdHash"))
                    }

                    else -> {
                        emptyMap()
                    }
                }
            sb.appendLine(
                renderSchemaDataClass(
                    className = className,
                    spec = variantSpec,
                    classAnnotations = anns,
                    implementsClause = "Certificate",
                    virtualDiscriminatorProperty = "type" to disc,
                    overrides = propOverrides,
                ),
            )
            sb.appendLine()
        }

        sb.appendLine(
            renderSchemaDataClass(
                className = "StakePoolRegistration",
                spec = stakePoolSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "AnchorMetadata",
                spec = anchorSpec,
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "PoolRetirement",
                spec = poolRetirementSpec,
                overrides = mapOf("retirementEpoch" to PropertyOverride(uint64Long = true)),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            """
            data class GenesisDelegation(
                @param:JsonProperty(value = "delegateKeyHash", required = true)
                @get:JsonProperty("delegateKeyHash")
                val delegateKeyHash: String,
                @param:JsonProperty(value = "verificationKeyHash", required = true)
                @get:JsonProperty("verificationKeyHash")
                val verificationKeyHash: String,
                @param:JsonProperty(value = "vrfVerificationKeyHash", required = true)
                @get:JsonProperty("vrfVerificationKeyHash")
                val vrfVerificationKeyHash: String,
            )
            """.trimIndent(),
        )
        sb.appendLine()
        sb.appendLine("sealed interface ConstitutionalCommitteeDelegate")
        sb.appendLine()

        val ccClassMap =
            linkedMapOf(
                "authorized" to "AuthorizedConstitutionalCommitteeDelegate",
                "resigned" to "ResignedConstitutionalCommitteeDelegate",
                "none" to "NoneConstitutionalCommitteeDelegate",
            )
        val unmappedCc = ccDelegateUnion.variants.mapNotNull { it.discriminatorValue }.toSet() - ccClassMap.keys
        if (unmappedCc.isNotEmpty()) {
            throw GradleException("Unmapped ConstitutionalCommitteeDelegate discriminators: $unmappedCc")
        }
        ccDelegateUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("Missing status discriminator")
            val className = ccClassMap.getValue(disc)
            val nonDiscProps = variant.properties.filterNot { it.wireName == "status" }
            if (nonDiscProps.isEmpty()) {
                sb.appendLine("@JsonSerialize(using = ${className}Serializer::class)")
                sb.appendLine("data object $className : ConstitutionalCommitteeDelegate")
            } else {
                val spec =
                    SchemaObjectSpec(
                        name = className,
                        description = null,
                        properties = variant.properties,
                        requiredSet = variant.requiredSet,
                        rawNode = variant.rawNode,
                    )
                val anns =
                    buildList {
                        add("@JsonIgnoreProperties(value = [\"status\"], allowGetters = true)")
                        if (nonDiscProps.any { !it.required || isNullableSchemaNode(it.schemaNode) }) {
                            add("@JsonInclude(JsonInclude.Include.NON_NULL)")
                        }
                    }
                sb.appendLine(
                    renderSchemaDataClass(
                        className = className,
                        spec = spec,
                        classAnnotations = anns,
                        implementsClause = "ConstitutionalCommitteeDelegate",
                        virtualDiscriminatorProperty = "status" to disc,
                    ),
                )
            }
            sb.appendLine()
        }

        sb.appendLine("@JsonSerialize(using = ConstitutionalCommitteeDelegateUnknownSerializer::class)")
        sb.appendLine("data class ConstitutionalCommitteeDelegateUnknown(")
        sb.appendLine("    val status: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : ConstitutionalCommitteeDelegate")
        sb.appendLine()
        sb.appendLine("@JsonSerialize(using = CertificateUnknownSerializer::class)")
        sb.appendLine("data class CertificateUnknown(")
        sb.appendLine("    val type: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : Certificate")
        sb.appendLine()
        sb.appendLine("internal class CertificateDeserializer : StdDeserializer<Certificate>(Certificate::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): Certificate {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, Certificate::class.java)")
        sb.appendLine("        val type = node.get(\"type\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (type) {")
        certClassByDiscriminator.forEach { (disc, className) ->
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, $className::class.java)")
        }
        sb.appendLine("            else -> CertificateUnknown(type = type, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("CertificateUnknownSerializer", "CertificateUnknown"))
        sb.appendLine()
        sb.appendLine(
            """
            internal class ConstitutionalCommitteeDelegateDeserializer :
                StdDeserializer<ConstitutionalCommitteeDelegate>(ConstitutionalCommitteeDelegate::class.java) {
                private val singletonFields = setOf("status")

                override fun deserialize(
                    parser: JsonParser,
                    context: DeserializationContext,
                ): ConstitutionalCommitteeDelegate {
                    val node = context.readTree(parser)
                    GeneratedUnionSupport.requireObject(node, context, ConstitutionalCommitteeDelegate::class.java)
                    val status = node.get("status")?.takeIf { it.isTextual }?.textValue()
                    return when (status) {
                        "authorized" -> context.readTreeAsValue(node, AuthorizedConstitutionalCommitteeDelegate::class.java)
                        "resigned" -> context.readTreeAsValue(node, ResignedConstitutionalCommitteeDelegate::class.java)
                        "none" -> {
                            GeneratedUnionSupport.assertOnlyKnownFields(
                                node,
                                context,
                                NoneConstitutionalCommitteeDelegate::class.java,
                                singletonFields,
                            )
                            NoneConstitutionalCommitteeDelegate
                        }
                        else -> ConstitutionalCommitteeDelegateUnknown(status = status, raw = node)
                    }
                }
            }
            """.trimIndent(),
        )
        sb.appendLine()
        sb.appendLine(
            renderSingletonSerializer(
                "NoneConstitutionalCommitteeDelegateSerializer",
                "NoneConstitutionalCommitteeDelegate",
                "status",
                "none",
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderUnknownSerializer(
                "ConstitutionalCommitteeDelegateUnknownSerializer",
                "ConstitutionalCommitteeDelegateUnknown",
            ),
        )
        return sb.toString()
    }

    private fun emitGovernance(parsed: ParsedOgmiosSchemas): String {
        val actionUnion = parsed.unions.getValue("GovernanceAction")
        val voterUnion = parsed.unions.getValue("GovernanceVoter")
        val proposalSpec = parsed.objects.getValue("GovernanceProposal")
        val proposalRefSpec = parsed.objects.getValue("GovernanceProposalReference")
        val voteSpec = parsed.objects.getValue("GovernanceVote")
        val mandateSpec = parsed.objects.getValue("Mandate")

        val actionClassByDisc =
            linkedMapOf(
                "protocolParametersUpdate" to "ProtocolParametersUpdateGovernanceAction",
                "hardForkInitiation" to "HardForkInitiationGovernanceAction",
                "treasuryTransfer" to "TreasuryTransferGovernanceAction",
                "treasuryWithdrawals" to "TreasuryWithdrawalsGovernanceAction",
                "constitutionalCommittee" to "ConstitutionalCommitteeGovernanceAction",
                "constitution" to "ConstitutionGovernanceAction",
                "noConfidence" to "NoConfidenceGovernanceAction",
                "information" to "InformationGovernanceAction",
            )
        val unmappedActions = actionUnion.variants.mapNotNull { it.discriminatorValue }.toSet() - actionClassByDisc.keys
        if (unmappedActions.isNotEmpty()) {
            throw GradleException("Unmapped GovernanceAction discriminators in cardano.json: $unmappedActions")
        }

        val ccActionBranch = actionUnion.variants.first { it.discriminatorValue == "constitutionalCommittee" }
        val ccMembersSpec =
            OgmiosSchemaParser.parseObject(
                "ConstitutionalCommitteeMembers",
                ccActionBranch.properties.first { it.wireName == "members" }.schemaNode,
            )
        val addedMemberSpec = parsed.objects.getValue("ConstitutionalCommitteeMemberSummary")

        val voterClassByDisc =
            linkedMapOf(
                "genesisDelegate" to ("GovernanceVoterGenesisDelegate" to "GenesisDelegateVoter"),
                "constitutionalCommittee" to ("GovernanceVoterConstitutionalCommittee" to "ConstitutionalCommitteeVoter"),
                "delegateRepresentative" to ("GovernanceVoterDelegateRepresentative" to "DelegateRepresentativeVoter"),
                "stakePoolOperator" to ("GovernanceVoterStakePoolOperator" to "StakePoolOperatorVoter"),
            )
        val unmappedVoters = voterUnion.variants.mapNotNull { it.discriminatorValue }.toSet() - voterClassByDisc.keys
        if (unmappedVoters.isNotEmpty()) {
            throw GradleException("Unmapped GovernanceVoter discriminators in cardano.json: $unmappedVoters")
        }

        val sb = StringBuilder()
        sb.appendLine(
            "// GENERATED BY generateOgmiosModels FROM " +
                "schema/v7.0.0/cardano.json#/definitions/{GovernanceAction,GovernanceProposal,GovernanceProposalReference,GovernanceVote,GovernanceVoter} — DO NOT EDIT.",
        )
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonAlias")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnore")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnoreProperties")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonDeserialize")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongSerializer")
        sb.appendLine("import org.apache.commons.numbers.fraction.BigFraction")
        sb.appendLine()
        sb.appendLine("sealed interface GovernanceAction")
        sb.appendLine()

        actionUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("Missing GovernanceAction discriminator")
            val className = actionClassByDisc.getValue(disc)
            val nonDiscProps = variant.properties.filterNot { it.wireName == "type" }
            if (nonDiscProps.isEmpty()) {
                sb.appendLine("@JsonSerialize(using = ${className}Serializer::class)")
                sb.appendLine("data object $className : GovernanceAction")
            } else {
                val spec =
                    SchemaObjectSpec(
                        name = className,
                        description = null,
                        properties = variant.properties,
                        requiredSet = variant.requiredSet,
                        rawNode = variant.rawNode,
                    )
                val anns =
                    buildList {
                        add("@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)")
                        if (nonDiscProps.any { !it.required || isNullableSchemaNode(it.schemaNode) }) {
                            add("@JsonInclude(JsonInclude.Include.NON_NULL)")
                        }
                    }
                val overrides =
                    if (disc == "constitutionalCommittee") {
                        mapOf("members" to PropertyOverride(kotlinType = "ConstitutionalCommitteeMembers"))
                    } else {
                        emptyMap()
                    }
                sb.appendLine(
                    renderSchemaDataClass(
                        className = className,
                        spec = spec,
                        classAnnotations = anns,
                        implementsClause = "GovernanceAction",
                        virtualDiscriminatorProperty = "type" to disc,
                        overrides = overrides,
                    ),
                )
            }
            sb.appendLine()
        }

        sb.appendLine(
            renderSchemaDataClass(
                className = "ConstitutionalCommitteeMembers",
                spec = ccMembersSpec,
                overrides =
                    mapOf(
                        "added" to PropertyOverride(kotlinType = "List<AddedConstitutionalCommitteeMember>"),
                        "removed" to PropertyOverride(kotlinType = "List<IdHash>"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "AddedConstitutionalCommitteeMember",
                spec = addedMemberSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "Mandate",
                spec = mandateSpec,
                overrides = mapOf("epoch" to PropertyOverride(uint64Long = true)),
            ),
        )
        sb.appendLine()
        sb.appendLine("@JsonSerialize(using = GovernanceActionUnknownSerializer::class)")
        sb.appendLine("data class GovernanceActionUnknown(")
        sb.appendLine("    val type: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : GovernanceAction")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "GovernanceProposal",
                spec = proposalSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
                overrides = mapOf("metadata" to PropertyOverride(jsonAlias = "anchor")),
                extraBodyLines =
                    listOf(
                        "@get:JsonIgnore",
                        "val anchor: AnchorMetadata?",
                        "    get() = metadata",
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "GovernanceProposalReference",
                spec = proposalRefSpec,
                overrides = mapOf("transaction" to PropertyOverride(kotlinType = "Transaction")),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "GovernanceVote",
                spec = voteSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
                overrides =
                    mapOf(
                        "metadata" to PropertyOverride(jsonAlias = "anchor"),
                        "vote" to PropertyOverride(kotlinType = "Vote"),
                    ),
                extraBodyLines =
                    listOf(
                        "@get:JsonIgnore",
                        "val anchor: AnchorMetadata?",
                        "    get() = metadata",
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine("sealed interface GovernanceVoter")
        sb.appendLine()
        voterUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("Missing voter role")
            val (govVoterClass, _) = voterClassByDisc.getValue(disc)
            val spec =
                SchemaObjectSpec(
                    name = govVoterClass,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            val hasFrom = variant.properties.any { it.wireName == "from" }
            val anns = if (hasFrom) listOf("@JsonInclude(JsonInclude.Include.NON_NULL)") else emptyList()
            val overrides =
                buildMap {
                    put("role", PropertyOverride(defaultExpr = "\"$disc\""))
                    if (hasFrom) {
                        put("from", PropertyOverride(forceNullableOptional = true))
                    }
                }
            sb.appendLine(
                renderSchemaDataClass(
                    className = govVoterClass,
                    spec = spec,
                    classAnnotations = anns,
                    implementsClause = "GovernanceVoter",
                    overrides = overrides,
                ),
            )
            sb.appendLine()
        }
        sb.appendLine("@JsonSerialize(using = GovernanceVoterUnknownSerializer::class)")
        sb.appendLine("data class GovernanceVoterUnknown(")
        sb.appendLine("    val role: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : GovernanceVoter")
        sb.appendLine()
        sb.appendLine("sealed interface Voter")
        sb.appendLine()
        voterUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("Missing voter role")
            val (_, voterClass) = voterClassByDisc.getValue(disc)
            val spec =
                SchemaObjectSpec(
                    name = voterClass,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            val hasFrom = variant.properties.any { it.wireName == "from" }
            val anns =
                buildList {
                    add("@JsonIgnoreProperties(value = [\"role\"], allowGetters = true)")
                    if (hasFrom) {
                        add("@JsonInclude(JsonInclude.Include.NON_NULL)")
                    }
                }
            val overrides = if (hasFrom) mapOf("from" to PropertyOverride(forceNullableOptional = true)) else emptyMap()
            sb.appendLine(
                renderSchemaDataClass(
                    className = voterClass,
                    spec = spec,
                    classAnnotations = anns,
                    implementsClause = "Voter",
                    virtualDiscriminatorProperty = "role" to disc,
                    overrides = overrides,
                ),
            )
            sb.appendLine()
        }
        sb.appendLine("@JsonSerialize(using = VoterUnknownSerializer::class)")
        sb.appendLine("data class VoterUnknown(")
        sb.appendLine("    val role: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : Voter")
        sb.appendLine()
        sb.appendLine("internal class GovernanceActionDeserializer :")
        sb.appendLine("    StdDeserializer<GovernanceAction>(GovernanceAction::class.java) {")
        sb.appendLine("    private val informationFields = setOf(\"type\")")
        sb.appendLine()
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): GovernanceAction {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, GovernanceAction::class.java)")
        sb.appendLine("        val type = node.get(\"type\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (type) {")
        actionClassByDisc.forEach { (disc, className) ->
            if (disc == "information") {
                sb.appendLine("            \"information\" -> {")
                sb.appendLine("                GeneratedUnionSupport.assertOnlyKnownFields(")
                sb.appendLine("                    node,")
                sb.appendLine("                    context,")
                sb.appendLine("                    InformationGovernanceAction::class.java,")
                sb.appendLine("                    informationFields,")
                sb.appendLine("                )")
                sb.appendLine("                InformationGovernanceAction")
                sb.appendLine("            }")
            } else {
                sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, $className::class.java)")
            }
        }
        sb.appendLine("            else -> GovernanceActionUnknown(type = type, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(
            renderSingletonSerializer(
                "InformationGovernanceActionSerializer",
                "InformationGovernanceAction",
                "type",
                "information",
            ),
        )
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("GovernanceActionUnknownSerializer", "GovernanceActionUnknown"))
        sb.appendLine()
        sb.appendLine("internal class GovernanceVoterDeserializer :")
        sb.appendLine("    StdDeserializer<GovernanceVoter>(GovernanceVoter::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): GovernanceVoter {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, GovernanceVoter::class.java)")
        sb.appendLine("        val role = node.get(\"role\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (role) {")
        voterClassByDisc.forEach { (disc, pair) ->
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, ${pair.first}::class.java)")
        }
        sb.appendLine("            else -> GovernanceVoterUnknown(role = role, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("GovernanceVoterUnknownSerializer", "GovernanceVoterUnknown"))
        sb.appendLine()
        sb.appendLine("internal class VoterDeserializer : StdDeserializer<Voter>(Voter::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): Voter {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, Voter::class.java)")
        sb.appendLine("        val role = node.get(\"role\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (role) {")
        voterClassByDisc.forEach { (disc, pair) ->
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, ${pair.second}::class.java)")
        }
        sb.appendLine("            else -> VoterUnknown(role = role, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("VoterUnknownSerializer", "VoterUnknown"))
        return sb.toString()
    }

    private fun emitScriptPurpose(parsed: ParsedOgmiosSchemas): String {
        val purposeUnion = parsed.unions.getValue("ScriptPurpose")
        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/cardano.json#/definitions/ScriptPurpose — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine()
        sb.appendLine("sealed interface ScriptPurpose")
        sb.appendLine()

        val classByPurpose = linkedMapOf<String, String>()
        purposeUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: throw GradleException("ScriptPurpose variant missing purpose")
            val className = "ScriptPurpose" + wireToPascalIdentifier(disc)
            classByPurpose[disc] = className
            val spec =
                SchemaObjectSpec(
                    name = className,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            sb.appendLine(
                renderSchemaDataClass(
                    className = className,
                    spec = spec,
                    implementsClause = "ScriptPurpose",
                    overrides = mapOf("purpose" to PropertyOverride(defaultExpr = "\"$disc\"")),
                ),
            )
            sb.appendLine()
        }

        sb.appendLine("@JsonSerialize(using = ScriptPurposeUnknownSerializer::class)")
        sb.appendLine("data class ScriptPurposeUnknown(")
        sb.appendLine("    val purpose: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : ScriptPurpose")
        sb.appendLine()
        sb.appendLine("internal class ScriptPurposeDeserializer : StdDeserializer<ScriptPurpose>(ScriptPurpose::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): ScriptPurpose {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, ScriptPurpose::class.java)")
        sb.appendLine("        val purpose = node.get(\"purpose\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (purpose) {")
        classByPurpose.forEach { (disc, className) ->
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, $className::class.java)")
        }
        sb.appendLine("            else -> ScriptPurposeUnknown(purpose = purpose, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("ScriptPurposeUnknownSerializer", "ScriptPurposeUnknown"))
        return sb.toString()
    }

    private fun emitDelegateRepresentative(parsed: ParsedOgmiosSchemas): String {
        val drepUnion = parsed.unions.getValue("DelegateRepresentative")
        val summaryUnion = parsed.unions.getValue("DelegateRepresentativeSummary")
        val delegatorSpec =
            OgmiosSchemaParser.parseObject(
                "DelegateRepresentativeDelegator",
                summaryUnion.variants
                    .first { it.discriminatorValue == "registered" }
                    .properties
                    .first { it.wireName == "delegators" }
                    .schemaNode
                    .get("items"),
            )

        val sb = StringBuilder()
        sb.appendLine(
            "// GENERATED BY generateOgmiosModels FROM " +
                "schema/v7.0.0/cardano.json#/definitions/{DelegateRepresentative,DelegateRepresentativeSummary} — DO NOT EDIT.",
        )
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnoreProperties")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine()
        sb.appendLine("sealed interface DelegateRepresentative")
        sb.appendLine()

        val drepSingletons = mutableListOf<Pair<String, String>>()
        val drepDataClasses = linkedMapOf<String, String>()
        drepUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("DelegateRepresentative missing type")
            val className = "DelegateRepresentative" + wireToPascalIdentifier(disc)
            val nonDisc = variant.properties.filterNot { it.wireName == "type" }
            if (nonDisc.isEmpty()) {
                drepSingletons += disc to className
                sb.appendLine("@JsonSerialize(using = ${className}Serializer::class)")
                sb.appendLine("data object $className : DelegateRepresentative")
            } else {
                drepDataClasses[disc] = className
                val spec =
                    SchemaObjectSpec(
                        name = className,
                        description = null,
                        properties = variant.properties,
                        requiredSet = variant.requiredSet,
                        rawNode = variant.rawNode,
                    )
                sb.appendLine(
                    renderSchemaDataClass(
                        className = className,
                        spec = spec,
                        classAnnotations = listOf("@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)"),
                        implementsClause = "DelegateRepresentative",
                        virtualDiscriminatorProperty = "type" to disc,
                    ),
                )
            }
            sb.appendLine()
        }

        sb.appendLine("@JsonSerialize(using = DelegateRepresentativeUnknownSerializer::class)")
        sb.appendLine("data class DelegateRepresentativeUnknown(")
        sb.appendLine("    val type: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : DelegateRepresentative")
        sb.appendLine()
        sb.appendLine("sealed interface DelegateRepresentativeSummary")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "DelegateRepresentativeDelegator",
                spec = delegatorSpec,
            ),
        )
        sb.appendLine()

        val summaryClasses = linkedMapOf<String, String>()
        summaryUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("DelegateRepresentativeSummary missing type")
            val className = "DelegateRepresentativeSummary" + wireToPascalIdentifier(disc)
            summaryClasses[disc] = className
            val spec =
                SchemaObjectSpec(
                    name = className,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            val hasOpt = variant.properties.any { it.wireName != "type" && !it.required }
            val anns =
                buildList {
                    add("@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)")
                    if (hasOpt) {
                        add("@JsonInclude(JsonInclude.Include.NON_NULL)")
                    }
                }
            sb.appendLine(
                renderSchemaDataClass(
                    className = className,
                    spec = spec,
                    classAnnotations = anns,
                    implementsClause = "DelegateRepresentativeSummary",
                    virtualDiscriminatorProperty = "type" to disc,
                    overrides =
                        mapOf(
                            "delegators" to PropertyOverride(kotlinType = "List<DelegateRepresentativeDelegator>"),
                        ),
                ),
            )
            sb.appendLine()
        }

        sb.appendLine("@JsonSerialize(using = DelegateRepresentativeSummaryUnknownSerializer::class)")
        sb.appendLine("data class DelegateRepresentativeSummaryUnknown(")
        sb.appendLine("    val type: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : DelegateRepresentativeSummary")
        sb.appendLine()
        sb.appendLine("internal class DelegateRepresentativeDeserializer :")
        sb.appendLine("    StdDeserializer<DelegateRepresentative>(DelegateRepresentative::class.java) {")
        sb.appendLine("    private val singletonFields = setOf(\"type\")")
        sb.appendLine()
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): DelegateRepresentative {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, DelegateRepresentative::class.java)")
        sb.appendLine("        val type = node.get(\"type\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (type) {")
        drepDataClasses.forEach { (disc, className) ->
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, $className::class.java)")
        }
        drepSingletons.forEach { (disc, className) ->
            sb.appendLine("            \"$disc\" -> {")
            sb.appendLine("                GeneratedUnionSupport.assertOnlyKnownFields(")
            sb.appendLine("                    node,")
            sb.appendLine("                    context,")
            sb.appendLine("                    $className::class.java,")
            sb.appendLine("                    singletonFields,")
            sb.appendLine("                )")
            sb.appendLine("                $className")
            sb.appendLine("            }")
        }
        sb.appendLine("            else -> DelegateRepresentativeUnknown(type = type, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        drepSingletons.forEach { (disc, className) ->
            sb.appendLine(renderSingletonSerializer("${className}Serializer", className, "type", disc))
            sb.appendLine()
        }
        sb.appendLine(renderUnknownSerializer("DelegateRepresentativeUnknownSerializer", "DelegateRepresentativeUnknown"))
        sb.appendLine()
        sb.appendLine("internal class DelegateRepresentativeSummaryDeserializer :")
        sb.appendLine("    StdDeserializer<DelegateRepresentativeSummary>(DelegateRepresentativeSummary::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): DelegateRepresentativeSummary {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, DelegateRepresentativeSummary::class.java)")
        sb.appendLine("        val type = node.get(\"type\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (type) {")
        summaryClasses.forEach { (disc, className) ->
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, $className::class.java)")
        }
        sb.appendLine("            else -> DelegateRepresentativeSummaryUnknown(type = type, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(
            renderUnknownSerializer(
                "DelegateRepresentativeSummaryUnknownSerializer",
                "DelegateRepresentativeSummaryUnknown",
            ),
        )
        return sb.toString()
    }

    private fun emitRelayResult(parsed: ParsedOgmiosSchemas): String {
        val relayUnion = parsed.unions.getValue("Relay")
        val relayClassByDisc =
            linkedMapOf(
                "hostname" to "HostnameRelayResult",
                "ipAddress" to "IpAddressRelayResult",
            )
        val unmapped = relayUnion.variants.mapNotNull { it.discriminatorValue }.toSet() - relayClassByDisc.keys
        if (unmapped.isNotEmpty()) {
            throw GradleException("Unmapped Relay discriminators in cardano.json: $unmapped")
        }

        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/cardano.json#/definitions/Relay — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnoreProperties")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine()
        sb.appendLine("sealed interface RelayResult")
        sb.appendLine()
        relayUnion.variants.forEach { variant ->
            val disc = variant.discriminatorValue ?: error("Relay missing type")
            val className = relayClassByDisc.getValue(disc)
            val spec =
                SchemaObjectSpec(
                    name = className,
                    description = null,
                    properties = variant.properties,
                    requiredSet = variant.requiredSet,
                    rawNode = variant.rawNode,
                )
            sb.appendLine(
                renderSchemaDataClass(
                    className = className,
                    spec = spec,
                    classAnnotations =
                        listOf(
                            "@JsonIgnoreProperties(value = [\"type\"], allowGetters = true)",
                            "@JsonInclude(JsonInclude.Include.NON_NULL)",
                        ),
                    implementsClause = "RelayResult",
                    virtualDiscriminatorProperty = "type" to disc,
                ),
            )
            sb.appendLine()
        }
        sb.appendLine("@JsonSerialize(using = RelayResultUnknownSerializer::class)")
        sb.appendLine("data class RelayResultUnknown(")
        sb.appendLine("    val type: String?,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : RelayResult")
        sb.appendLine()
        sb.appendLine("internal class RelayResultDeserializer : StdDeserializer<RelayResult>(RelayResult::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): RelayResult {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, RelayResult::class.java)")
        sb.appendLine("        val type = node.get(\"type\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (type) {")
        relayClassByDisc.forEach { (disc, className) ->
            sb.appendLine("            \"$disc\" -> context.readTreeAsValue(node, $className::class.java)")
        }
        sb.appendLine("            else -> RelayResultUnknown(type = type, raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("RelayResultUnknownSerializer", "RelayResultUnknown"))
        return sb.toString()
    }

    private fun emitProtocolParameterModels(parsed: ParsedOgmiosSchemas): String {
        val languages = parsed.enums.getValue("Language").values
        val minFeeRefSpec = parsed.objects.getValue("MinFeeReferenceScripts")
        val proposedSpec = parsed.objects.getValue("ProposedProtocolParameters")
        val proposedMinFeeRefSpec =
            OgmiosSchemaParser.parseObject(
                "ProposedMinFeeReferenceScripts",
                proposedSpec.properties.first { it.wireName == "minFeeReferenceScripts" }.schemaNode,
            )
        val dijkstraGenesisSpec = parsed.objects.getValue("Genesis<Dijkstra>")
        val dijkstraMinFeeRefSpec =
            OgmiosSchemaParser.parseObject(
                "DijkstraMinFeeReferenceScripts",
                dijkstraGenesisSpec.properties.first { it.wireName == "minFeeReferenceScripts" }.schemaNode,
            )
        val constitutionSpec = parsed.objects.getValue("Constitution")
        val conwayGenesisSpec = parsed.objects.getValue("Genesis<Conway>")
        val conwayCcSpec =
            OgmiosSchemaParser.parseObject(
                "ConwayConstitutionalCommittee",
                conwayGenesisSpec.properties.first { it.wireName == "constitutionalCommittee" }.schemaNode,
            )
        val conwayMemberSpec = parsed.objects.getValue("ConstitutionalCommitteeMemberSummary")
        val conwayUpdatableSpec =
            OgmiosSchemaParser.parseObject(
                "ConwayGenesisProtocolParameters",
                conwayGenesisSpec.properties.first { it.wireName == "updatableParameters" }.schemaNode,
            )
        val alonzoGenesisSpec = parsed.objects.getValue("Genesis<Alonzo>")
        val alonzoUpdatableSpec =
            OgmiosSchemaParser.parseObject(
                "AlonzoGenesisProtocolParameters",
                alonzoGenesisSpec.properties.first { it.wireName == "updatableParameters" }.schemaNode,
            )

        val sb = StringBuilder()
        sb.appendLine(
            "// GENERATED BY generateOgmiosModels FROM " +
                "schema/v7.0.0/cardano.json#/definitions/{CostModels,MinFeeReferenceScripts,ProposedProtocolParameters,Constitution,Genesis<*>} — DO NOT EDIT.",
        )
        sb.appendLine("package io.newm.kogmios.protocols.model")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonAlias")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnore")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonDeserialize")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import io.newm.kogmios.protocols.model.result.ProtocolParametersResult")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongSerializer")
        sb.appendLine("import java.math.BigInteger")
        sb.appendLine("import org.apache.commons.numbers.fraction.BigFraction")
        sb.appendLine()
        sb.appendLine("@JsonInclude(JsonInclude.Include.NON_NULL)")
        sb.appendLine("data class PlutusCostModels(")
        languages.forEach { lang ->
            val propName = wireToCamelIdentifier(lang)
            sb.appendLine("    @param:JsonProperty(\"$lang\")")
            sb.appendLine("    @get:JsonProperty(\"$lang\")")
            sb.appendLine("    val $propName: List<BigInteger>? = null,")
        }
        sb.appendLine(")")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "MinFeeReferenceScripts",
                spec = minFeeRefSpec,
                overrides = mapOf("range" to PropertyOverride(kotlinType = "Long")),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ProposedMinFeeReferenceScripts",
                spec = proposedMinFeeRefSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
                overrides = mapOf("range" to PropertyOverride(kotlinType = "Long")),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "DijkstraMinFeeReferenceScripts",
                spec = dijkstraMinFeeRefSpec,
                overrides = mapOf("range" to PropertyOverride(kotlinType = "Long")),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ProposedProtocolParameters",
                spec = proposedSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
                overrides =
                    mapOf(
                        "minFeeReferenceScripts" to PropertyOverride(kotlinType = "ProposedMinFeeReferenceScripts"),
                        "maxReferenceScriptsSizePerTransaction" to
                            PropertyOverride(jsonAlias = "maxReferenceScriptsSize"),
                    ),
                extraBodyLines =
                    listOf(
                        "@get:JsonIgnore",
                        "@Deprecated(\"Renamed in Ogmios v7.0.0 to maxReferenceScriptsSizePerTransaction\")",
                        "val maxReferenceScriptsSize: BytesSize?",
                        "    get() = maxReferenceScriptsSizePerTransaction",
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ConwayConstitution",
                spec = constitutionSpec,
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ConwayConstitutionalCommittee",
                spec = conwayCcSpec,
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ConwayConstitutionalCommitteeMember",
                spec = conwayMemberSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ConwayGenesisProtocolParameters",
                spec = conwayUpdatableSpec,
                overrides =
                    mapOf(
                        "constitutionalCommitteeMinSize" to PropertyOverride(uint64Long = true),
                        "constitutionalCommitteeMaxTermLength" to PropertyOverride(uint64Long = true),
                        "governanceActionLifetime" to PropertyOverride(uint64Long = true),
                        "delegateRepresentativeMaxIdleTime" to PropertyOverride(uint64Long = true),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "AlonzoGenesisProtocolParameters",
                spec = alonzoUpdatableSpec,
                overrides =
                    mapOf(
                        "minUtxoDepositCoefficient" to PropertyOverride(uint64Long = true),
                        "collateralPercentage" to PropertyOverride(uint64Long = true),
                        "maxCollateralInputs" to PropertyOverride(uint64Long = true),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine("typealias ShelleyGenesisProtocolParameters = ProtocolParametersResult")
        return sb.toString()
    }

    private fun emitProtocolParametersResult(parsed: ParsedOgmiosSchemas): String {
        val paramsSpec = parsed.objects.getValue("ProtocolParameters")
        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/cardano.json#/definitions/ProtocolParameters — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model.result")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonIgnore")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import io.newm.kogmios.protocols.model.Ada")
        sb.appendLine("import io.newm.kogmios.protocols.model.BytesSize")
        sb.appendLine("import io.newm.kogmios.protocols.model.DelegateRepresentativeVotingThresholds")
        sb.appendLine("import io.newm.kogmios.protocols.model.ExecutionPrices")
        sb.appendLine("import io.newm.kogmios.protocols.model.ExecutionUnits")
        sb.appendLine("import io.newm.kogmios.protocols.model.MinFeeReferenceScripts")
        sb.appendLine("import io.newm.kogmios.protocols.model.PlutusCostModels")
        sb.appendLine("import io.newm.kogmios.protocols.model.StakePoolVotingThresholds")
        sb.appendLine("import io.newm.kogmios.protocols.model.Version")
        sb.appendLine("import java.math.BigInteger")
        sb.appendLine("import org.apache.commons.numbers.fraction.BigFraction")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ProtocolParametersResult",
                spec = paramsSpec,
                classAnnotations = listOf("@JsonInclude(JsonInclude.Include.NON_NULL)"),
                implementsClause = "OgmiosResult",
                extraBodyLines =
                    listOf(
                        "@get:JsonIgnore",
                        "@Deprecated(\"Renamed in Ogmios v7.0.0 to maxReferenceScriptsSizePerTransaction\")",
                        "val maxReferenceScriptsSize: BytesSize?",
                        "    get() = maxReferenceScriptsSizePerTransaction",
                    ),
            ),
        )
        return sb.toString()
    }

    private fun emitGenesisConfigResult(parsed: ParsedOgmiosSchemas): String {
        val genesisUnion = parsed.unions.getValue("GenesisConfiguration")
        val byronSpec = parsed.objects.getValue("Genesis<Byron>")
        val shelleySpec = parsed.objects.getValue("Genesis<Shelley>")
        val alonzoSpec = parsed.objects.getValue("Genesis<Alonzo>")
        val conwaySpec = parsed.objects.getValue("Genesis<Conway>")
        val dijkstraSpec = parsed.objects.getValue("Genesis<Dijkstra>")

        val genesisClassByEra =
            linkedMapOf(
                "byron" to "ByronGenesisConfigResult",
                "shelley" to "ShelleyGenesisConfigResult",
                "alonzo" to "AlonzoGenesisConfigResult",
                "conway" to "ConwayGenesisConfigResult",
                "dijkstra" to "DijkstraGenesisConfigResult",
            )
        val unmappedEras = genesisUnion.variants.mapNotNull { it.discriminatorValue }.toSet() - genesisClassByEra.keys
        if (unmappedEras.isNotEmpty()) {
            throw GradleException("Unmapped GenesisConfiguration eras in ogmios.json: $unmappedEras")
        }
        val expectedByronProps =
            setOf(
                "era",
                "genesisKeyHashes",
                "genesisDelegations",
                "startTime",
                "initialFunds",
                "initialVouchers",
                "securityParameter",
                "networkMagic",
                "updatableParameters",
            )
        val actualByronProps = byronSpec.properties.map { it.wireName }.toSet()
        if (actualByronProps != expectedByronProps) {
            throw GradleException("Genesis<Byron> properties drifted: actual=$actualByronProps expected=$expectedByronProps")
        }

        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/{cardano.json,ogmios.json} Genesis<*> — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model.result")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonDeserialize")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import com.fasterxml.jackson.databind.type.TypeFactory")
        sb.appendLine("import io.newm.kogmios.protocols.model.Ada")
        sb.appendLine("import io.newm.kogmios.protocols.model.AlonzoGenesisProtocolParameters")
        sb.appendLine("import io.newm.kogmios.protocols.model.BytesSize")
        sb.appendLine("import io.newm.kogmios.protocols.model.ConwayConstitution")
        sb.appendLine("import io.newm.kogmios.protocols.model.ConwayConstitutionalCommittee")
        sb.appendLine("import io.newm.kogmios.protocols.model.ConwayGenesisProtocolParameters")
        sb.appendLine("import io.newm.kogmios.protocols.model.DijkstraMinFeeReferenceScripts")
        sb.appendLine("import io.newm.kogmios.protocols.model.GenesisDelegate")
        sb.appendLine("import io.newm.kogmios.protocols.model.GenesisDelegationConfig")
        sb.appendLine("import io.newm.kogmios.protocols.model.Milliseconds")
        sb.appendLine("import io.newm.kogmios.protocols.model.ShelleyGenesisStakePools")
        sb.appendLine("import io.newm.kogmios.protocols.model.UpdatableParameters")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongDeserializer")
        sb.appendLine("import io.newm.kogmios.serializers.UInt64LongSerializer")
        sb.appendLine("import java.math.BigInteger")
        sb.appendLine("import kotlin.time.Instant")
        sb.appendLine("import org.apache.commons.numbers.fraction.BigFraction")
        sb.appendLine()
        sb.appendLine("sealed interface GenesisConfigResult : OgmiosResult {")
        sb.appendLine("    val era: String")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine("@JsonDeserialize(using = ByronGenesisConfigResultDeserializer::class)")
        sb.appendLine("@JsonInclude(JsonInclude.Include.NON_NULL)")
        sb.appendLine("data class ByronGenesisConfigResult(")
        sb.appendLine("    @get:JsonProperty(\"era\")")
        sb.appendLine("    override val era: String = \"byron\",")
        sb.appendLine("    @get:JsonProperty(\"genesisKeyHashes\")")
        sb.appendLine("    val genesisKeyHashes: List<String>,")
        sb.appendLine("    @get:JsonProperty(\"genesisDelegations\")")
        sb.appendLine("    val genesisDelegations: Map<String, GenesisDelegationConfig>,")
        sb.appendLine("    @get:JsonProperty(\"startTime\")")
        sb.appendLine("    val startTime: Instant,")
        sb.appendLine("    @get:JsonProperty(\"initialFunds\")")
        sb.appendLine("    val initialFunds: Map<String, Ada>,")
        sb.appendLine("    @get:JsonProperty(\"initialVouchers\")")
        sb.appendLine("    val initialVouchers: Map<String, Ada>,")
        sb.appendLine("    @get:JsonProperty(\"securityParameter\")")
        sb.appendLine("    val securityParameter: BigInteger,")
        sb.appendLine("    @get:JsonProperty(\"networkMagic\")")
        sb.appendLine("    val networkMagic: Long,")
        sb.appendLine("    @get:JsonProperty(\"updatableParameters\")")
        sb.appendLine("    val updatableParameters: UpdatableParameters? = null,")
        sb.appendLine("    @get:JsonProperty(\"protocolParameters\")")
        sb.appendLine("    val protocolParameters: ProtocolParametersResult? = null,")
        sb.appendLine(") : GenesisConfigResult")
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ShelleyGenesisConfigResult",
                spec = shelleySpec,
                implementsClause = "GenesisConfigResult",
                overrideFields = setOf("era"),
                overrides =
                    mapOf(
                        "era" to PropertyOverride(defaultExpr = "\"shelley\""),
                        "epochLength" to PropertyOverride(uint64Long = true),
                        "slotsPerKesPeriod" to PropertyOverride(uint64Long = true),
                        "maxKesEvolutions" to PropertyOverride(uint64Long = true),
                        "updateQuorum" to PropertyOverride(uint64Long = true),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "AlonzoGenesisConfigResult",
                spec = alonzoSpec,
                implementsClause = "GenesisConfigResult",
                overrideFields = setOf("era"),
                overrides =
                    mapOf(
                        "era" to PropertyOverride(defaultExpr = "\"alonzo\""),
                        "updatableParameters" to PropertyOverride(kotlinType = "AlonzoGenesisProtocolParameters"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "ConwayGenesisConfigResult",
                spec = conwaySpec,
                implementsClause = "GenesisConfigResult",
                overrideFields = setOf("era"),
                overrides =
                    mapOf(
                        "era" to PropertyOverride(defaultExpr = "\"conway\""),
                        "constitutionalCommittee" to PropertyOverride(kotlinType = "ConwayConstitutionalCommittee"),
                        "updatableParameters" to PropertyOverride(kotlinType = "ConwayGenesisProtocolParameters"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine(
            renderSchemaDataClass(
                className = "DijkstraGenesisConfigResult",
                spec = dijkstraSpec,
                implementsClause = "GenesisConfigResult",
                overrideFields = setOf("era"),
                overrides =
                    mapOf(
                        "era" to PropertyOverride(defaultExpr = "\"dijkstra\""),
                        "minFeeReferenceScripts" to PropertyOverride(kotlinType = "DijkstraMinFeeReferenceScripts"),
                    ),
            ),
        )
        sb.appendLine()
        sb.appendLine("@JsonSerialize(using = GenesisConfigResultUnknownSerializer::class)")
        sb.appendLine("data class UnknownGenesisConfigResult(")
        sb.appendLine("    override val era: String,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val raw: JsonNode,")
        sb.appendLine(") : GenesisConfigResult")
        sb.appendLine()
        sb.appendLine("internal class GenesisConfigResultDeserializer :")
        sb.appendLine("    StdDeserializer<GenesisConfigResult>(GenesisConfigResult::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): GenesisConfigResult {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, GenesisConfigResult::class.java)")
        sb.appendLine("        val era = node.get(\"era\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("        return when (era) {")
        genesisClassByEra.forEach { (era, className) ->
            sb.appendLine("            \"$era\" -> context.readTreeAsValue(node, $className::class.java)")
        }
        sb.appendLine("            else -> UnknownGenesisConfigResult(era = era ?: \"\", raw = node)")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(
            """
            internal class ByronGenesisConfigResultDeserializer :
                StdDeserializer<ByronGenesisConfigResult>(ByronGenesisConfigResult::class.java) {
                private val allowedFields =
                    setOf(
                        "era",
                        "genesisKeyHashes",
                        "genesisDelegations",
                        "startTime",
                        "initialFunds",
                        "initialVouchers",
                        "securityParameter",
                        "networkMagic",
                        "updatableParameters",
                        "protocolParameters",
                    )

                override fun deserialize(
                    parser: JsonParser,
                    context: DeserializationContext,
                ): ByronGenesisConfigResult {
                    val node = context.readTree(parser)
                    GeneratedUnionSupport.requireObject(node, context, ByronGenesisConfigResult::class.java)
                    GeneratedUnionSupport.assertOnlyKnownFields(node, context, ByronGenesisConfigResult::class.java, allowedFields)
                    val tf: TypeFactory = context.typeFactory
                    val stringListType = tf.constructCollectionType(List::class.java, String::class.java)
                    val delegationMapType =
                        tf.constructMapType(Map::class.java, String::class.java, GenesisDelegationConfig::class.java)
                    val adaMapType = tf.constructMapType(Map::class.java, String::class.java, Ada::class.java)

                    val era =
                        node.get("era")?.textValue()
                            ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'era'")
                    val genesisKeyHashes: List<String> =
                        context.readTreeAsValue(
                            node.get("genesisKeyHashes")
                                ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'genesisKeyHashes'"),
                            stringListType,
                        )
                    val genesisDelegations: Map<String, GenesisDelegationConfig> =
                        context.readTreeAsValue(
                            node.get("genesisDelegations")
                                ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'genesisDelegations'"),
                            delegationMapType,
                        )
                    val startTime: Instant =
                        context.readTreeAsValue(
                            node.get("startTime")
                                ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'startTime'"),
                            Instant::class.java,
                        )
                    val initialFunds: Map<String, Ada> =
                        context.readTreeAsValue(
                            node.get("initialFunds")
                                ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'initialFunds'"),
                            adaMapType,
                        )
                    val initialVouchers: Map<String, Ada> =
                        context.readTreeAsValue(
                            node.get("initialVouchers")
                                ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'initialVouchers'"),
                            adaMapType,
                        )
                    val securityParameter =
                        node.get("securityParameter")?.bigIntegerValue()
                            ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'securityParameter'")
                    val networkMagic =
                        node.get("networkMagic")?.longValue()
                            ?: return context.reportInputMismatch(ByronGenesisConfigResult::class.java, "Missing 'networkMagic'")

                    var updatableParameters: UpdatableParameters? = null
                    var protocolParameters: ProtocolParametersResult? = null
                    val updatableNode = node.get("updatableParameters")
                    if (updatableNode != null && !updatableNode.isNull) {
                        if (updatableNode.has("scriptVersion")) {
                            updatableParameters = context.readTreeAsValue(updatableNode, UpdatableParameters::class.java)
                        } else {
                            protocolParameters = context.readTreeAsValue(updatableNode, ProtocolParametersResult::class.java)
                        }
                    }
                    val protocolNode = node.get("protocolParameters")
                    if (protocolNode != null && !protocolNode.isNull) {
                        protocolParameters = context.readTreeAsValue(protocolNode, ProtocolParametersResult::class.java)
                    }
                    if (updatableParameters == null && protocolParameters == null) {
                        return context.reportInputMismatch(
                            ByronGenesisConfigResult::class.java,
                            "ByronGenesisConfigResult requires either 'updatableParameters' or 'protocolParameters'",
                        )
                    }

                    return ByronGenesisConfigResult(
                        era = era,
                        genesisKeyHashes = genesisKeyHashes,
                        genesisDelegations = genesisDelegations,
                        startTime = startTime,
                        initialFunds = initialFunds,
                        initialVouchers = initialVouchers,
                        securityParameter = securityParameter,
                        networkMagic = networkMagic,
                        updatableParameters = updatableParameters,
                        protocolParameters = protocolParameters,
                    )
                }
            }
            """.trimIndent(),
        )
        sb.appendLine()
        sb.appendLine(renderUnknownSerializer("GenesisConfigResultUnknownSerializer", "UnknownGenesisConfigResult"))
        return sb.toString()
    }

    private fun emitFaults(parsed: ParsedOgmiosSchemas): String {
        val deserFailuresSpec = parsed.objects.getValue("ogmios:DeserialisationFailures")
        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/ogmios.json — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.model.fault")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonCreator")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonValue")
        sb.appendLine("import com.fasterxml.jackson.core.JsonGenerator")
        sb.appendLine("import com.fasterxml.jackson.core.JsonParser")
        sb.appendLine("import com.fasterxml.jackson.databind.DeserializationContext")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonSerializer")
        sb.appendLine("import com.fasterxml.jackson.databind.SerializerProvider")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import com.fasterxml.jackson.databind.deser.std.StdDeserializer")
        sb.appendLine("import com.fasterxml.jackson.databind.jsontype.TypeDeserializer")
        sb.appendLine("import io.newm.kogmios.protocols.model.BytesSize")
        sb.appendLine("import io.newm.kogmios.protocols.model.ExecutionUnits")
        sb.appendLine("import io.newm.kogmios.protocols.model.GovernanceVoter")
        sb.appendLine("import io.newm.kogmios.protocols.model.UtxoOutput")
        sb.appendLine("import io.newm.kogmios.protocols.model.UtxoOutputReference")
        sb.appendLine("import io.newm.kogmios.protocols.model.Version")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine("import io.newm.kogmios.serializers.GeneratedUnionSupport")
        sb.appendLine("import io.newm.kogmios.serializers.OgmiosJson")
        sb.appendLine()
        sb.appendLine("sealed interface Fault {")
        sb.appendLine("    val code: Long")
        sb.appendLine("    val message: String")
        sb.appendLine("    val data: FaultData?")
        sb.appendLine()
        sb.appendLine("    companion object {")
        sb.appendLine("        const val CODE_INVALID_PARAMS_OR_DESERIALIZATION: Long = -32602L")
        sb.appendLine("        val GENERIC_JSONRPC_ERROR_CODE_RANGE: LongRange = -32700L..-32000L")
        sb.appendLine()
        sb.appendLine("        internal fun faultClassForCode(code: Long): Class<out Fault>? = FaultDeserializer.faultClassForCode(code)")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine("data class EvaluateTransactionDeserializationErrorFault(")
        sb.appendLine("    @param:JsonProperty(value = \"code\", required = true)")
        sb.appendLine("    @get:JsonProperty(\"code\")")
        sb.appendLine("    override val code: Long,")
        sb.appendLine("    @param:JsonProperty(value = \"message\", required = true)")
        sb.appendLine("    @get:JsonProperty(\"message\")")
        sb.appendLine("    override val message: String,")
        sb.appendLine("    @param:JsonProperty(value = \"data\", required = true)")
        sb.appendLine("    @get:JsonProperty(\"data\")")
        sb.appendLine("    override val data: EvaluateTransactionDeserializationError,")
        sb.appendLine(") : Fault")
        sb.appendLine()
        val legacyDeserEras = listOf("shelley", "allegra", "mary")
        val schemaDeserEraNames = deserFailuresSpec.properties.map { it.wireName }.toSet()
        sb.appendLine("@JsonInclude(JsonInclude.Include.NON_NULL)")
        sb.appendLine("data class EvaluateTransactionDeserializationError(")
        legacyDeserEras.filter { it !in schemaDeserEraNames }.forEach { era ->
            sb.appendLine("    val $era: String? = null,")
        }
        deserFailuresSpec.properties.forEach { prop ->
            sb.appendLine("    val ${prop.wireName}: String? = null,")
        }
        sb.appendLine(") : FaultData")
        sb.appendLine()
        sb.appendLine(
            """
            data class IntersectionInterleavedFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                override val data: FaultData? = null,
            ) : Fault

            typealias InterleavedFindIntersectionFault = IntersectionInterleavedFault

            data class QueryLedgerStateEraMismatchFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: EraMismatchFaultData,
            ) : Fault

            data class QueryLedgerStateUnavailableInCurrentEraFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                override val data: FaultData? = null,
            ) : Fault

            data class QueryLedgerStateAcquiredExpiredFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: StringFaultData,
            ) : Fault

            data class QueryNetworkInvalidGenesisFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: StringFaultData,
            ) : Fault

            data class ExecutionBudgetOutOfBoundsFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: ExecutionBudgetOutOfBoundsFaultData,
            ) : Fault

            data class ExecutionBudgetOutOfBoundsFaultData(
                @param:JsonProperty(value = "budgetUsed", required = true)
                @get:JsonProperty("budgetUsed")
                val budgetUsed: ExecutionUnits,
            ) : FaultData

            data class InvalidHardForkVersionBumpFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: InvalidHardForkVersionBumpFaultData,
            ) : Fault

            data class InvalidHardForkVersionBumpFaultData(
                @param:JsonProperty(value = "proposedVersion", required = true)
                @get:JsonProperty("proposedVersion")
                val proposedVersion: Version,
                @param:JsonProperty(value = "currentVersion", required = true)
                @get:JsonProperty("currentVersion")
                val currentVersion: Version,
            ) : FaultData

            data class ConstitutionGuardrailsHashMismatchFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: ConstitutionGuardrailsHashMismatchFaultData,
            ) : Fault

            data class ConstitutionGuardrailsHashMismatchFaultData(
                @param:JsonProperty(value = "providedHash", required = true)
                @get:JsonProperty("providedHash")
                val providedHash: String?,
                @param:JsonProperty(value = "expectedHash", required = true)
                @get:JsonProperty("expectedHash")
                val expectedHash: String?,
            ) : FaultData

            data class ConflictingInputsAndReferencesFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: ConflictingInputsAndReferencesFaultData,
            ) : Fault

            data class ConflictingInputsAndReferencesFaultData(
                @param:JsonProperty(value = "conflictingReferences", required = true)
                @get:JsonProperty("conflictingReferences")
                val conflictingReferences: List<UtxoOutputReference>,
            ) : FaultData

            data class UnauthorizedGovernanceActionFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                override val data: FaultData? = null,
            ) : Fault

            data class ReferenceScriptsTooLargeFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: ReferenceScriptsTooLargeFaultData,
            ) : Fault

            data class ReferenceScriptsTooLargeFaultData(
                @param:JsonProperty(value = "measuredReferenceScriptsSize", required = true)
                @get:JsonProperty("measuredReferenceScriptsSize")
                val measuredReferenceScriptsSize: BytesSize,
                @param:JsonProperty(value = "maximumReferenceScriptsSize", required = true)
                @get:JsonProperty("maximumReferenceScriptsSize")
                val maximumReferenceScriptsSize: BytesSize,
            ) : FaultData

            data class UnknownVotersFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: UnknownVotersFaultData,
            ) : Fault

            data class UnknownVotersFaultData(
                @param:JsonProperty(value = "unknownVoters", required = true)
                @get:JsonProperty("unknownVoters")
                val unknownVoters: List<GovernanceVoter>,
            ) : FaultData

            data class EmptyTreasuryWithdrawalFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                override val data: FaultData? = null,
            ) : Fault

            data class PointerAddressInCollateralReturnFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: PointerAddressInCollateralReturnFaultData,
            ) : Fault

            data class PointerAddressInCollateralReturnFaultData(
                @param:JsonProperty(value = "output", required = true)
                @get:JsonProperty("output")
                val output: UtxoOutput,
            ) : FaultData

            data class StakePoolVrfKeyAlreadyRegisteredFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: StakePoolVrfKeyAlreadyRegisteredFaultData,
            ) : Fault

            data class StakePoolVrfKeyAlreadyRegisteredFaultData(
                @param:JsonProperty(value = "poolId", required = true)
                @get:JsonProperty("poolId")
                val poolId: String,
                @param:JsonProperty(value = "alreadyRegisteredVrfKey", required = true)
                @get:JsonProperty("alreadyRegisteredVrfKey")
                val alreadyRegisteredVrfKey: String,
            ) : FaultData

            data class UnexpectedMempoolErrorFault(
                @param:JsonProperty(value = "code", required = true)
                @get:JsonProperty("code")
                override val code: Long,
                @param:JsonProperty(value = "message", required = true)
                @get:JsonProperty("message")
                override val message: String,
                @param:JsonProperty(value = "data", required = true)
                @get:JsonProperty("data")
                override val data: UnexpectedMempoolErrorFaultData,
            ) : Fault

            data class UnexpectedMempoolErrorFaultData(
                @param:JsonProperty(value = "error", required = true)
                @get:JsonProperty("error")
                val error: String,
            ) : FaultData

            data class JsonFaultData
                @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
                constructor(
                    @get:JsonValue
                    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
                    val value: JsonNode,
                ) : FaultData {
                    override fun toString(): String = "JsonFaultData(value=${'$'}{OgmiosJson.writeJsonNodeAsString(value)})"
                }

            @JsonSerialize(using = UnknownFaultSerializer::class)
            data class UnknownFault(
                override val code: Long,
                override val message: String,
                override val data: JsonFaultData? = null,
                @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
                val raw: JsonNode? = null,
            ) : Fault {
                override fun toString(): String = "UnknownFault(code=${'$'}code, message=${'$'}message, data=${'$'}data)"
            }
            """.trimIndent(),
        )
        sb.appendLine()
        sb.appendLine("internal class FaultDeserializer : StdDeserializer<Fault>(Fault::class.java) {")
        sb.appendLine("    override fun deserialize(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("    ): Fault {")
        sb.appendLine("        val node = context.readTree(parser)")
        sb.appendLine("        GeneratedUnionSupport.requireObject(node, context, Fault::class.java)")
        sb.appendLine("        val codeNode =")
        sb.appendLine("            node.get(\"code\")")
        sb.appendLine("                ?: return context.reportInputMismatch(Fault::class.java, \"Missing required 'code' property on Fault\")")
        sb.appendLine("        val code: Long =")
        sb.appendLine("            when {")
        sb.appendLine("                codeNode.isIntegralNumber -> codeNode.longValue()")
        sb.appendLine("                codeNode.isTextual ->")
        sb.appendLine("                    codeNode.asText().toLongOrNull()")
        sb.appendLine("                        ?: return context.reportInputMismatch(Fault::class.java, \"Invalid Fault 'code' value: ${'$'}{codeNode.asText()}\")")
        sb.appendLine("                else ->")
        sb.appendLine("                    return context.reportInputMismatch(Fault::class.java, \"Expected integer for Fault 'code', got ${'$'}{codeNode.nodeType}\")")
        sb.appendLine("            }")
        sb.appendLine("        val targetClass: Class<out Fault>? =")
        sb.appendLine("            if (code == Fault.CODE_INVALID_PARAMS_OR_DESERIALIZATION) {")
        sb.appendLine("                if (isTransactionDeserializationMap(node.get(\"data\"))) {")
        sb.appendLine("                    EvaluateTransactionDeserializationErrorFault::class.java")
        sb.appendLine("                } else {")
        sb.appendLine("                    null")
        sb.appendLine("                }")
        sb.appendLine("            } else {")
        sb.appendLine("                parsedFaultClasses[code]")
        sb.appendLine("            }")
        sb.appendLine("        if (targetClass != null) {")
        sb.appendLine("            return context.readTreeAsValue(node, targetClass)")
        sb.appendLine("        }")
        sb.appendLine("        val message =")
        sb.appendLine("            node.get(\"message\")?.takeIf { it.isTextual }?.textValue()")
        sb.appendLine("                ?: return context.reportInputMismatch(Fault::class.java, \"Missing required 'message' property on Fault\")")
        sb.appendLine("        val dataNode = node.get(\"data\")")
        sb.appendLine("        val faultData =")
        sb.appendLine("            if (dataNode == null || dataNode.isNull) {")
        sb.appendLine("                null")
        sb.appendLine("            } else {")
        sb.appendLine("                JsonFaultData(dataNode)")
        sb.appendLine("            }")
        sb.appendLine("        return UnknownFault(")
        sb.appendLine("            code = code,")
        sb.appendLine("            message = message,")
        sb.appendLine("            data = faultData,")
        sb.appendLine("            raw = node,")
        sb.appendLine("        )")
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    override fun deserializeWithType(")
        sb.appendLine("        parser: JsonParser,")
        sb.appendLine("        context: DeserializationContext,")
        sb.appendLine("        typeDeserializer: TypeDeserializer,")
        sb.appendLine("    ): Fault = deserialize(parser, context)")
        sb.appendLine()
        sb.appendLine("    companion object {")
        val eraKeyLiterals = deserFailuresSpec.properties.joinToString(", ") { "\"${it.wireName}\"" }
        sb.appendLine("        private val deserializationEraKeys: Set<String> = setOf($eraKeyLiterals)")
        sb.appendLine()
        sb.appendLine("        private val parsedFaultClasses: Map<Long, Class<out Fault>> =")
        sb.appendLine("            mapOf(")
        val allFaultCodes = (KNOWN_FAULT_CLASSES.keys + parsed.faults.keys).toSortedSet()
        allFaultCodes.forEach { code ->
            val className = KNOWN_FAULT_CLASSES.getValue(code)
            sb.appendLine("                ${code}L to $className::class.java,")
        }
        sb.appendLine("            )")
        sb.appendLine()
        sb.appendLine("        internal fun faultClassForCode(code: Long): Class<out Fault>? = parsedFaultClasses[code]")
        sb.appendLine()
        sb.appendLine("        internal fun isTransactionDeserializationMap(dataNode: JsonNode?): Boolean {")
        sb.appendLine("            if (dataNode == null || !dataNode.isObject || dataNode.isEmpty) {")
        sb.appendLine("                return false")
        sb.appendLine("            }")
        sb.appendLine("            for (property in dataNode.properties()) {")
        sb.appendLine("                if (property.key !in deserializationEraKeys || !property.value.isTextual) {")
        sb.appendLine("                    return false")
        sb.appendLine("                }")
        sb.appendLine("            }")
        sb.appendLine("            return true")
        sb.appendLine("        }")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine()
        sb.appendLine(
            """
            internal class UnknownFaultSerializer : JsonSerializer<UnknownFault>() {
                override fun serialize(
                    value: UnknownFault,
                    generator: JsonGenerator,
                    serializers: SerializerProvider,
                ) {
                    if (value.raw != null) {
                        DeepJsonNodeSerializer().serialize(value.raw, generator, serializers)
                        return
                    }
                    generator.writeStartObject()
                    generator.writeNumberField("code", value.code)
                    generator.writeStringField("message", value.message)
                    if (value.data != null) {
                        generator.writeFieldName("data")
                        DeepJsonNodeSerializer().serialize(value.data.value, generator, serializers)
                    }
                    generator.writeEndObject()
                }
            }
            """.trimIndent(),
        )
        return sb.toString()
    }

    private fun emitSchemaMetadata(parsed: ParsedOgmiosSchemas): String {
        val sb = StringBuilder()
        sb.appendLine("// GENERATED BY generateOgmiosModels FROM schema/v7.0.0/{cardano.json,ogmios.json} — DO NOT EDIT.")
        sb.appendLine("package io.newm.kogmios.protocols.messages")
        sb.appendLine()
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonInclude")
        sb.appendLine("import com.fasterxml.jackson.annotation.JsonProperty")
        sb.appendLine("import com.fasterxml.jackson.databind.JsonNode")
        sb.appendLine("import com.fasterxml.jackson.databind.annotation.JsonSerialize")
        sb.appendLine("import io.newm.kogmios.protocols.model.fault.Fault")
        sb.appendLine("import io.newm.kogmios.serializers.DeepJsonNodeSerializer")
        sb.appendLine()
        sb.appendLine("@JsonInclude(JsonInclude.Include.NON_NULL)")
        sb.appendLine("data class OgmiosWireEnvelope(")
        sb.appendLine("    @param:JsonProperty(value = \"jsonrpc\", required = true)")
        sb.appendLine("    @get:JsonProperty(\"jsonrpc\")")
        sb.appendLine("    val jsonrpc: String,")
        sb.appendLine("    val method: String? = null,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val result: JsonNode? = null,")
        sb.appendLine("    val error: Fault? = null,")
        sb.appendLine("    @get:JsonSerialize(using = DeepJsonNodeSerializer::class)")
        sb.appendLine("    val id: JsonNode? = null,")
        sb.appendLine(")")
        sb.appendLine()
        sb.appendLine("object OgmiosSchemaMetadata {")
        sb.appendLine("    const val OGMIOS_VERSION: String = \"7.0.0\"")
        sb.appendLine()
        sb.appendLine("    val CARDANO_DEFINITIONS: Set<String> =")
        sb.appendLine("        linkedSetOf(")
        parsed.cardanoDefinitions.keys.forEach { def ->
            sb.appendLine("            \"$def\",")
        }
        sb.appendLine("        )")
        sb.appendLine()
        sb.appendLine("    val OGMIOS_DEFINITIONS: Set<String> =")
        sb.appendLine("        linkedSetOf(")
        parsed.ogmiosDefinitions.keys.forEach { def ->
            sb.appendLine("            \"$def\",")
        }
        sb.appendLine("        )")
        sb.appendLine()
        sb.appendLine("    val OGMIOS_RPC_MESSAGES: Set<String> =")
        sb.appendLine("        linkedSetOf(")
        parsed.ogmiosProperties.keys.forEach { prop ->
            sb.appendLine("            \"$prop\",")
        }
        sb.appendLine("        )")
        sb.appendLine()
        sb.appendLine("    val FAULT_CODES: Set<Long> =")
        sb.appendLine("        linkedSetOf(")
        parsed.faults.keys.sorted().forEach { code ->
            sb.appendLine("            ${code}L,")
        }
        sb.appendLine("        )")
        sb.appendLine("}")
        return sb.toString()
    }

    private val KNOWN_FAULT_CLASSES: Map<Long, String> =
        linkedMapOf(
            -32602L to "EvaluateTransactionDeserializationErrorFault",
            -1L to "InternalErrorFault",
            1000L to "IntersectionNotFoundFault",
            1001L to "IntersectionInterleavedFault",
            2000L to "FailedToAcquirePointFault",
            2001L to "QueryLedgerStateEraMismatchFault",
            2002L to "QueryLedgerStateUnavailableInCurrentEraFault",
            2003L to "QueryLedgerStateAcquiredExpiredFault",
            2004L to "QueryNetworkInvalidGenesisFault",
            3000L to "IncompatibleEraFault",
            3001L to "UnsupportedEraFault",
            3002L to "OverlappingAdditionalUtxoFault",
            3003L to "NodeTipTooOldFault",
            3004L to "CannotCreateEvaluationContextFault",
            3005L to "EraMismatchFault",
            3010L to "ScriptExecutionFailureFault",
            3011L to "MissingScripts2Fault",
            3012L to "ValidationFailureFault",
            3013L to "UnsuitableOutputReferenceFault",
            3100L to "InvalidSignatoriesFault",
            3101L to "MissingSignatoriesFault",
            3102L to "MissingScriptsFault",
            3103L to "FailingNativeScriptsFault",
            3104L to "ExtraneousScriptsFault",
            3105L to "MissingMetadataHashFault",
            3106L to "MissingMetadataFault",
            3107L to "MetadataHashMismatchFault",
            3108L to "InvalidMetadataFault",
            3109L to "MissingRedeemersFault",
            3110L to "ExtraneousRedeemersFault",
            3111L to "MissingDatumsFault",
            3112L to "ExtraneousDatumsFault",
            3113L to "ScriptIntegrityHashMismatchFault",
            3114L to "OrphanScriptInputsFault",
            3115L to "MissingCostModelsFault",
            3116L to "MalformedScriptsFault",
            3117L to "UnknownOutputReferencesFault",
            3118L to "OutsideOfValidityIntervalFault",
            3119L to "TransactionTooLargeFault",
            3120L to "ValueTooLargeFault",
            3121L to "EmptyInputSetFault",
            3122L to "TransactionFeeTooSmallFault",
            3123L to "ValueNotConservedFault",
            3124L to "NetworkMismatchFault",
            3125L to "InsufficientlyFundedOutputsFault",
            3126L to "BootstrapAttributesTooLargeFault",
            3127L to "MintingOrBurningAdaFault",
            3128L to "InsufficientCollateralFault",
            3129L to "CollateralLockedByScriptFault",
            3130L to "UnforseeableSlotFault",
            3131L to "TooManyCollateralInputsFault",
            3132L to "MissingCollateralInputsFault",
            3133L to "NonAdaCollateralFault",
            3134L to "ExecutionUnitsTooLargeFault",
            3135L to "TotalCollateralMismatchFault",
            3136L to "SpendsMismatchFault",
            3137L to "UnauthorizedVotesFault",
            3138L to "UnknownGovernanceProposalsFault",
            3139L to "InvalidProtocolParametersUpdateFault",
            3140L to "UnknownStakePoolFault",
            3141L to "IncompleteWithdrawalsFault",
            3142L to "RetirementTooLateFault",
            3143L to "StakePoolCostTooLowFault",
            3144L to "MetadataHashTooLargeFault",
            3145L to "CredentialAlreadyRegisteredFault",
            3146L to "UnknownCredentialFault",
            3147L to "NonEmptyRewardAccountFault",
            3148L to "InvalidGenesisDelegationFault",
            3149L to "InvalidMIRTransferFault",
            3150L to "ForbiddenWithdrawalFault",
            3151L to "CredentialDepositMismatchFault",
            3152L to "DRepAlreadyRegisteredFault",
            3153L to "DRepNotRegisteredFault",
            3154L to "UnknownConstitutionalCommitteeMemberFault",
            3155L to "GovernanceProposalDepositMismatchFault",
            3156L to "ConflictingCommitteeUpdateFault",
            3157L to "InvalidCommitteeUpdateFault",
            3158L to "TreasuryWithdrawalMismatchFault",
            3159L to "InvalidOrMissingPreviousProposalsFault",
            3160L to "VotingOnExpiredActionsFault",
            3161L to "ExecutionBudgetOutOfBoundsFault",
            3162L to "InvalidHardForkVersionBumpFault",
            3163L to "ConstitutionGuardrailsHashMismatchFault",
            3164L to "ConflictingInputsAndReferencesFault",
            3165L to "UnauthorizedGovernanceActionFault",
            3166L to "ReferenceScriptsTooLargeFault",
            3167L to "UnknownVotersFault",
            3168L to "EmptyTreasuryWithdrawalFault",
            3169L to "PointerAddressInCollateralReturnFault",
            3170L to "StakePoolVrfKeyAlreadyRegisteredFault",
            3997L to "UnexpectedMempoolErrorFault",
            3998L to "UnrecognizedCertificateTypeFault",
            3999L to "InternalLedgerTypeConversionErrorFault",
            4000L to "MustAcquireMempoolFirstFault",
        )
}
