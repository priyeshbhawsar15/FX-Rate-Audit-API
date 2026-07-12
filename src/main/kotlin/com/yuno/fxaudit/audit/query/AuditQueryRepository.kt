package com.yuno.fxaudit.audit.query

import com.yuno.fxaudit.audit.domain.Severity
import com.yuno.fxaudit.audit.ingest.AuditResponse
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.math.BigDecimal

@Repository
class AuditQueryRepository(
    private val jdbc: JdbcClient,
) {
    fun detail(id: String): AuditResponse? =
        jdbc
            .sql("SELECT * FROM audit_results WHERE transaction_id=:id")
            .param("id", id)
            .query(::audit)
            .optional()
            .orElse(null)

    fun flagged(
        page: Int,
        size: Int,
        severity: Severity? = null,
    ): FlaggedPage {
        val countSql = if (severity != null) "SELECT count(*) FROM audit_results WHERE severity = :severity" else "SELECT count(*) FROM audit_results WHERE flagged"
        val total = jdbc.sql(countSql)
            .apply { if (severity != null) param("severity", severity.name) }
            .query(Long::class.java).single()
            
        val dataSql = if (severity != null) {
            "SELECT * FROM audit_results WHERE severity = :severity ORDER BY transaction_timestamp DESC, transaction_id ASC LIMIT :size OFFSET :offset"
        } else {
            "SELECT * FROM audit_results WHERE flagged ORDER BY transaction_timestamp DESC, transaction_id ASC LIMIT :size OFFSET :offset"
        }
        val content =
            jdbc
                .sql(dataSql)
                .param("size", size)
                .param("offset", page * size)
                .apply { if (severity != null) param("severity", severity.name) }
                .query(::audit)
                .list()
        return FlaggedPage(content, page, size, total)
    }

    fun summary(): AuditSummary {
        val totals =
            jdbc
                .sql(
                    """SELECT count(*) total, count(*) FILTER (WHERE flagged) flagged,
               COALESCE(avg(spread_percent),0) average_spread FROM audit_results""",
                ).query { rs, _ -> Triple(rs.getLong("total"), rs.getLong("flagged"), rs.getBigDecimal("average_spread")) }
                .single()
        val pairs =
            jdbc
                .sql(
                    """SELECT source_currency,target_currency,count(*) total,count(*) FILTER (WHERE flagged) flagged,
               COALESCE(avg(spread_percent),0) average_spread FROM audit_results
               GROUP BY source_currency,target_currency ORDER BY source_currency,target_currency""",
                ).query {
                    rs,
                    _,
                    ->
                    CurrencyPairSummary(
                        rs.getString("source_currency"),
                        rs.getString("target_currency"),
                        rs.getLong("total"),
                        rs.getLong("flagged"),
                        rs.getBigDecimal("average_spread"),
                    )
                }.list()
        val losses =
            jdbc
                .sql(
                    """SELECT target_currency,COALESCE(sum(estimated_loss),0) estimated_loss FROM audit_results
               GROUP BY target_currency ORDER BY target_currency""",
                ).query { rs, _ -> CurrencyLossSummary(rs.getString("target_currency"), rs.getBigDecimal("estimated_loss")) }
                .list()
        val psps =
            jdbc
                .sql(
                    """SELECT psp,count(*) total,count(*) FILTER (WHERE flagged) flagged,
               COALESCE(avg(spread_percent),0) average_spread FROM audit_results
               GROUP BY psp ORDER BY psp""",
                ).query { rs, _, ->
                    PspSummary(
                        rs.getString("psp"),
                        rs.getLong("total"),
                        rs.getLong("flagged"),
                        rs.getBigDecimal("average_spread"),
                    )
                }.list()
        val percentage =
            if (totals.first == 0L) {
                BigDecimal.ZERO
            } else {
                BigDecimal
                    .valueOf(totals.second)
                    .multiply(BigDecimal(100))
                    .divide(BigDecimal.valueOf(totals.first), 6, java.math.RoundingMode.HALF_UP)
            }
        return AuditSummary(totals.first, totals.second, percentage, totals.third, pairs, losses, psps)
    }

    fun trends(periodType: String = "daily", psp: String? = null): List<TrendSummary> {
        val truncStr = if (periodType.equals("weekly", ignoreCase = true)) "week" else "day"
        val pspFilter = if (psp != null) "WHERE psp = :psp" else ""
        return jdbc
            .sql(
                """SELECT to_char(date_trunc('$truncStr', transaction_timestamp), 'YYYY-MM-DD') as period_date,
                          COALESCE(avg(spread_percent),0) average_spread 
                   FROM audit_results 
                   $pspFilter
                   GROUP BY date_trunc('$truncStr', transaction_timestamp)
                   ORDER BY date_trunc('$truncStr', transaction_timestamp)"""
            )
            .apply { if (psp != null) param("psp", psp) }
            .query { rs, _ -> TrendSummary(rs.getString("period_date"), rs.getBigDecimal("average_spread")) }
            .list()
    }

    private fun audit(
        rs: java.sql.ResultSet,
        row: Int,
    ) = AuditResponse(
        rs.getString("transaction_id"),
        rs.getString("psp"),
        rs.getString("source_currency"),
        rs.getString("target_currency"),
        rs.getBigDecimal("source_amount"),
        rs.getBigDecimal("target_amount"),
        rs.getTimestamp("transaction_timestamp").toInstant(),
        rs.getBigDecimal("market_rate"),
        rs.getBigDecimal("applied_rate"),
        rs.getBigDecimal("spread_percent"),
        rs.getBoolean("flagged"),
        Severity.valueOf(rs.getString("severity")),
        rs.getBigDecimal("estimated_loss"),
        rs.getTimestamp("audited_at").toInstant(),
    )
}

data class FlaggedPage(
    val content: List<AuditResponse>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
) {
    val totalPages: Long = if (totalElements == 0L) 0 else (totalElements + size - 1) / size
}

data class CurrencyPairSummary(
    val sourceCurrency: String,
    val targetCurrency: String,
    val total: Long,
    val flagged: Long,
    val averageSpreadPercent: BigDecimal,
)

data class CurrencyLossSummary(
    val targetCurrency: String,
    val estimatedLoss: BigDecimal,
)

data class PspSummary(
    val psp: String,
    val total: Long,
    val flagged: Long,
    val averageSpreadPercent: BigDecimal,
)

data class TrendSummary(
    val period: String,
    val averageSpreadPercent: BigDecimal,
)

data class AuditSummary(
    val totalAuditedTransactions: Long,
    val flaggedCount: Long,
    val flaggedPercentage: BigDecimal,
    val averageSpreadPercent: BigDecimal,
    val currencyPairs: List<CurrencyPairSummary>,
    val estimatedLossByTargetCurrency: List<CurrencyLossSummary>,
    val psps: List<PspSummary>,
)
