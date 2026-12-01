package io.newm.kogmios.protocols.model.fault

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import io.newm.kogmios.protocols.model.ExecutionUnits

/**
 * The transaction ran out of execution budget.
 */
@JsonTypeName("3161")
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
