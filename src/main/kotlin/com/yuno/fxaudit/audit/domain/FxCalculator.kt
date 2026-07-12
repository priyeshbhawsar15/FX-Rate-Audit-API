package com.yuno.fxaudit.audit.domain

import java.math.BigDecimal
import java.math.RoundingMode

class FxCalculator(
    private val calculationScale: Int = DEFAULT_CALCULATION_SCALE,
    private val roundingMode: RoundingMode = RoundingMode.HALF_EVEN,
) {
    init {
        require(calculationScale >= 0) { "calculationScale must not be negative" }
    }

    fun calculate(
        sourceAmount: BigDecimal,
        targetAmount: BigDecimal,
        marketRate: BigDecimal,
    ): FxCalculation {
        requirePositive(sourceAmount, "sourceAmount")
        requirePositive(targetAmount, "targetAmount")
        requirePositive(marketRate, "marketRate")

        val appliedRate = divide(sourceAmount, targetAmount)
        val spreadPercent =
            divide(appliedRate.subtract(marketRate), marketRate)
                .multiply(ONE_HUNDRED)
                .setScale(calculationScale, roundingMode)
        val marketTargetAmount = divide(sourceAmount, marketRate)
        val estimatedLoss =
            marketTargetAmount
                .subtract(targetAmount)
                .max(BigDecimal.ZERO)
                .setScale(calculationScale, roundingMode)

        return FxCalculation(
            appliedRate = appliedRate,
            spreadPercent = spreadPercent,
            flagged = spreadPercent > FLAG_THRESHOLD_PERCENT,
            severity = classify(spreadPercent),
            estimatedLoss = estimatedLoss,
        )
    }

    fun deriveAppliedRate(
        sourceAmount: BigDecimal,
        targetAmount: BigDecimal,
    ): BigDecimal {
        requirePositive(sourceAmount, "sourceAmount")
        requirePositive(targetAmount, "targetAmount")
        return divide(sourceAmount, targetAmount)
    }

    fun classify(spreadPercent: BigDecimal): Severity =
        when {
            spreadPercent > FLAG_THRESHOLD_PERCENT -> Severity.RED
            spreadPercent > GREEN_THRESHOLD_PERCENT -> Severity.YELLOW
            else -> Severity.GREEN
        }

    private fun divide(
        dividend: BigDecimal,
        divisor: BigDecimal,
    ): BigDecimal = dividend.divide(divisor, calculationScale, roundingMode)

    private fun requirePositive(
        value: BigDecimal,
        name: String,
    ) {
        require(value.signum() > 0) { "$name must be greater than zero" }
    }

    companion object {
        const val DEFAULT_CALCULATION_SCALE = 18
        val GREEN_THRESHOLD_PERCENT: BigDecimal = BigDecimal("1.5")
        val FLAG_THRESHOLD_PERCENT: BigDecimal = BigDecimal("2.5")
        private val ONE_HUNDRED = BigDecimal("100")
    }
}
