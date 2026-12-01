package io.newm.kogmios.protocols.model.result

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonValue
import io.newm.kogmios.protocols.Const
import io.newm.kogmios.protocols.model.PointDetail

sealed class LedgerTipResult : OgmiosResult

data class LedgerTipPoint(
    @param:JsonProperty(value = "slot", required = true)
    @get:JsonProperty("slot")
    val slot: Long,
    @param:JsonProperty(value = "id", required = true)
    @get:JsonProperty("id")
    val id: String,
) : LedgerTipResult() {
    fun toPointDetail(): PointDetail = PointDetail(slot, id)
}

data class LedgerTipOrigin
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    constructor(
        @get:JsonValue val origin: String = Const.ORIGIN,
    ) : LedgerTipResult()
