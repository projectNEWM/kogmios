package io.newm.kogmios.protocols.model.result

import java.math.BigInteger

class OperationalCertificatesResult :
    LinkedHashMap<String, BigInteger>(),
    OgmiosResult {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OperationalCertificatesResult) return false
        return super.equals(other)
    }

    override fun hashCode(): Int = super.hashCode()
}
