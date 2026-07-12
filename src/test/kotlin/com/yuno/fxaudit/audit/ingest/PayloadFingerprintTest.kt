package com.yuno.fxaudit.audit.ingest

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant

class PayloadFingerprintTest {
    private val fingerprint = PayloadFingerprint()

    @Test
    fun `normalizes numerically equal decimal amounts`() {
        assertThat(fingerprint.create(request("450.00", "100.0")))
            .isEqualTo(fingerprint.create(request("450", "100.000")))
            .hasSize(64)
    }

    @Test
    fun `changes when canonical data changes`() {
        assertThat(fingerprint.create(request("450", "100"))).isNotEqualTo(fingerprint.create(request("451", "100")))
    }

    private fun request(
        source: String,
        target: String,
    ) = CreateAuditRequest(
        "tx-1",
        "NorthPay",
        "PLN",
        "EUR",
        BigDecimal(source),
        BigDecimal(target),
        Instant.parse("2026-06-01T00:00:00Z"),
    )
}
