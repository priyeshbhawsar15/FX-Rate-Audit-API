package com.yuno.fxaudit.audit.ingest

import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@Component
class PayloadFingerprint {
    fun create(request: CreateAuditRequest): String {
        val canonical =
            listOf(
                request.transactionId,
                request.psp,
                request.sourceCurrency,
                request.targetCurrency,
                request.sourceAmount.stripTrailingZeros().toPlainString(),
                request.targetAmount.stripTrailingZeros().toPlainString(),
                request.transactionTimestamp.toString(),
            ).joinToString("\u001f")
        return MessageDigest
            .getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
