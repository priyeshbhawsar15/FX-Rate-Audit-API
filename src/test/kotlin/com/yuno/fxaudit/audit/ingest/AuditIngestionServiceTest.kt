package com.yuno.fxaudit.audit.ingest

import com.yuno.fxaudit.audit.domain.FxCalculator
import com.yuno.fxaudit.audit.domain.Severity
import com.yuno.fxaudit.marketrate.CurrencyPair
import com.yuno.fxaudit.marketrate.MarketRateProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant

class AuditIngestionServiceTest {
    private val rates = mockk<MarketRateProvider>()
    private val repository = mockk<AuditRepository>()
    private val fingerprints = PayloadFingerprint()
    private val service = AuditIngestionService(rates, FxCalculator(), repository, fingerprints)
    private val request =
        CreateAuditRequest("tx-1", "NorthPay", "PLN", "EUR", BigDecimal("460"), BigDecimal("100"), Instant.parse("2026-06-01T00:00:00Z"))

    @Test
    fun `identical replay returns existing audit without rate lookup`() {
        val existing = stored(fingerprints.create(request))
        every { repository.find("tx-1") } returns existing
        val result = service.ingest(request)
        assertThat(result.created).isFalse()
        assertThat(result.audit).isEqualTo(existing.response())
        verify(exactly = 0) { rates.latestAtOrBefore(any(), any()) }
    }

    @Test
    fun `changed replay is rejected as conflict`() {
        every { repository.find("tx-1") } returns stored("0".repeat(64))
        assertThatThrownBy { service.ingest(request) }.isInstanceOf(ConflictingTransactionException::class.java)
    }

    @Test
    fun `missing exact orientation rate is rejected`() {
        every { repository.find("tx-1") } returns null
        every { rates.latestAtOrBefore(CurrencyPair("PLN", "EUR"), request.transactionTimestamp) } returns null
        assertThatThrownBy { service.ingest(request) }.isInstanceOf(MarketRateUnavailableException::class.java)
    }

    private fun stored(fingerprint: String) =
        StoredAudit(
            "tx-1",
            fingerprint,
            "NorthPay",
            "PLN",
            "EUR",
            BigDecimal("460"),
            BigDecimal("100"),
            request.transactionTimestamp,
            BigDecimal("4.5"),
            BigDecimal("4.6"),
            BigDecimal("2.2"),
            false,
            Severity.YELLOW,
            BigDecimal("2.2"),
            Instant.parse("2026-06-01T00:01:00Z"),
        )
}
