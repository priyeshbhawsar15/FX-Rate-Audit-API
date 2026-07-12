package com.yuno.fxaudit.marketrate

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

@Repository
class PostgresMarketRateProvider(
    private val jdbc: JdbcClient,
) : MarketRateProvider {
    override fun latestAtOrBefore(
        pair: CurrencyPair,
        timestamp: Instant,
    ): MarketRate? =
        jdbc
            .sql(
                """
                SELECT rate, effective_at
                FROM market_rates
                WHERE source_currency = :source AND target_currency = :target
                  AND effective_at <= :timestamp
                ORDER BY effective_at DESC
                LIMIT 1
                """.trimIndent(),
            ).param("source", pair.sourceCurrency)
            .param("target", pair.targetCurrency)
            .param("timestamp", Timestamp.from(timestamp))
            .query { rs, _ -> MarketRate(pair, rs.getBigDecimal("rate"), rs.getTimestamp("effective_at").toInstant()) }
            .optional()
            .orElse(null)
}
