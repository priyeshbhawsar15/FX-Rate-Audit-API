package com.yuno.fxaudit.audit.domain

import java.math.BigDecimal

data class FxCalculation(
    val appliedRate: BigDecimal,
    val spreadPercent: BigDecimal,
    val flagged: Boolean,
    val severity: Severity,
    val estimatedLoss: BigDecimal,
)
