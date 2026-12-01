package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName

/**
 * An era mismatch between a client request and the era the ledger is in.
 */
@JsonTypeName("2001")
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
