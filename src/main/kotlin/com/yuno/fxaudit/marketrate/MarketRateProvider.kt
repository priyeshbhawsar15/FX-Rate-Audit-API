package com.yuno.fxaudit.marketrate

import java.math.BigDecimal
import java.time.Instant

data class CurrencyPair(
    val sourceCurrency: String,
    val targetCurrency: String,
) {
    init {
        require(sourceCurrency.matches(Regex("[A-Z]{3}")))
        require(targetCurrency.matches(Regex("[A-Z]{3}")))
        require(sourceCurrency != targetCurrency)
    }
}

data class MarketRate(
    val pair: CurrencyPair,
    val rate: BigDecimal,
    val effectiveAt: Instant,
)

fun interface MarketRateProvider {
    fun latestAtOrBefore(
        pair: CurrencyPair,
        timestamp: Instant,
    ): MarketRate?
}
