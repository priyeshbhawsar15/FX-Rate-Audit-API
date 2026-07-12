package com.yuno.fxaudit.audit.ingest

import com.yuno.fxaudit.audit.domain.FxCalculation
import com.yuno.fxaudit.audit.domain.Severity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant

@Repository
class AuditRepository(
    private val jdbc: JdbcClient,
    private val clock: Clock,
) {
    fun find(transactionId: String): StoredAudit? =
        jdbc
            .sql("SELECT * FROM audit_results WHERE transaction_id = :id")
            .param("id", transactionId)
            .query(::map)
            .optional()
            .orElse(null)

    fun insert(
        request: CreateAuditRequest,
        fingerprint: String,
        marketRate: MarketRateSnapshot,
        calculation: FxCalculation,
    ): StoredAudit {
        val auditedAt = clock.instant()
        jdbc
            .sql(
                """INSERT INTO audit_results
            (transaction_id,payload_fingerprint,psp,source_currency,target_currency,source_amount,target_amount,
             transaction_timestamp,market_rate,applied_rate,spread_percent,flagged,severity,estimated_loss,audited_at)
            VALUES (:id,:fingerprint,:psp,:source,:target,:sourceAmount,:targetAmount,:timestamp,:marketRate,
             :appliedRate,:spread,:flagged,:severity,:loss,:auditedAt)
            ON CONFLICT (transaction_id) DO NOTHING""",
            ).param("id", request.transactionId)
            .param("fingerprint", fingerprint)
            .param("psp", request.psp)
            .param("source", request.sourceCurrency)
            .param("target", request.targetCurrency)
            .param("sourceAmount", request.sourceAmount)
            .param("targetAmount", request.targetAmount)
            .param("timestamp", Timestamp.from(request.transactionTimestamp))
            .param("marketRate", marketRate.rate)
            .param("appliedRate", calculation.appliedRate)
            .param("spread", calculation.spreadPercent)
            .param("flagged", calculation.flagged)
            .param("severity", calculation.severity.name)
            .param("loss", calculation.estimatedLoss)
            .param("auditedAt", Timestamp.from(auditedAt))
            .update()
        return find(request.transactionId)!!
    }

    private fun map(
        rs: java.sql.ResultSet,
        row: Int,
    ) = StoredAudit(
        transactionId = rs.getString("transaction_id"),
        fingerprint = rs.getString("payload_fingerprint"),
        psp = rs.getString("psp"),
        sourceCurrency = rs.getString("source_currency"),
        targetCurrency = rs.getString("target_currency"),
        sourceAmount = rs.getBigDecimal("source_amount"),
        targetAmount = rs.getBigDecimal("target_amount"),
        transactionTimestamp = rs.getTimestamp("transaction_timestamp").toInstant(),
        marketRate = rs.getBigDecimal("market_rate"),
        appliedRate = rs.getBigDecimal("applied_rate"),
        spreadPercent = rs.getBigDecimal("spread_percent"),
        flagged = rs.getBoolean("flagged"),
        severity = Severity.valueOf(rs.getString("severity")),
        estimatedLoss = rs.getBigDecimal("estimated_loss"),
        auditedAt = rs.getTimestamp("audited_at").toInstant(),
    )
}

data class MarketRateSnapshot(
    val rate: java.math.BigDecimal,
)

data class StoredAudit(
    val transactionId: String,
    val fingerprint: String,
    val psp: String,
    val sourceCurrency: String,
    val targetCurrency: String,
    val sourceAmount: java.math.BigDecimal,
    val targetAmount: java.math.BigDecimal,
    val transactionTimestamp: Instant,
    val marketRate: java.math.BigDecimal,
    val appliedRate: java.math.BigDecimal,
    val spreadPercent: java.math.BigDecimal,
    val flagged: Boolean,
    val severity: Severity,
    val estimatedLoss: java.math.BigDecimal,
    val auditedAt: Instant,
) {
    fun response() =
        AuditResponse(
            transactionId,
            psp,
            sourceCurrency,
            targetCurrency,
            sourceAmount,
            targetAmount,
            transactionTimestamp,
            marketRate,
            appliedRate,
            spreadPercent,
            flagged,
            severity,
            estimatedLoss,
            auditedAt,
        )
}
