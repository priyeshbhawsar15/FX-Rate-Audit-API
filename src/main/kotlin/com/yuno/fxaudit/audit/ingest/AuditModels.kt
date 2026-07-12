package com.yuno.fxaudit.audit.ingest

import com.yuno.fxaudit.audit.domain.Severity
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.Instant

data class CreateAuditRequest(
    @field:NotBlank @field:Size(max = 100) val transactionId: String,
    @field:NotBlank @field:Size(max = 100) val psp: String,
    @field:Pattern(regexp = "[A-Z]{3}") val sourceCurrency: String,
    @field:Pattern(regexp = "[A-Z]{3}") val targetCurrency: String,
    @field:DecimalMin(value = "0", inclusive = false) val sourceAmount: BigDecimal,
    @field:DecimalMin(value = "0", inclusive = false) val targetAmount: BigDecimal,
    val transactionTimestamp: Instant,
)

data class AuditResponse(
    val transactionId: String,
    val psp: String,
    val sourceCurrency: String,
    val targetCurrency: String,
    val sourceAmount: BigDecimal,
    val targetAmount: BigDecimal,
    val transactionTimestamp: Instant,
    val marketRate: BigDecimal,
    val appliedRate: BigDecimal,
    val spreadPercent: BigDecimal,
    val flagged: Boolean,
    val severity: Severity,
    val estimatedLoss: BigDecimal,
    val auditedAt: Instant,
)

data class IngestionResult(
    val audit: AuditResponse,
    val created: Boolean,
)

class ConflictingTransactionException(
    transactionId: String,
) : RuntimeException("Transaction '$transactionId' already exists with different data")

class MarketRateUnavailableException(
    source: String,
    target: String,
    timestamp: Instant,
) : RuntimeException("No $source/$target market rate is available at or before $timestamp")
