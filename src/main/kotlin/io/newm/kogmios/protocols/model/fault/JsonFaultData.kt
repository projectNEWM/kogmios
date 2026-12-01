package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonValue
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import io.newm.kogmios.serializers.DeepJsonNodeSerializer
import io.newm.kogmios.serializers.OgmiosJson

/**
 * Preserves arbitrary JSON `data` payloads on generic JSON-RPC or unrecognized server faults.
 */
data class JsonFaultData
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    constructor(
        @get:JsonValue
        @get:JsonSerialize(using = DeepJsonNodeSerializer::class)
        val value: JsonNode,
    ) : FaultData {
        override fun toString(): String = "JsonFaultData(value=${OgmiosJson.writeJsonNodeAsString(value)})"
    }
