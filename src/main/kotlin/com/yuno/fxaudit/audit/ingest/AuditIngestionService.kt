package com.yuno.fxaudit.audit.ingest

import com.yuno.fxaudit.audit.domain.FxCalculator
import com.yuno.fxaudit.marketrate.CurrencyPair
import com.yuno.fxaudit.marketrate.MarketRateProvider
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AuditIngestionService(
    private val rates: MarketRateProvider,
    private val calculator: FxCalculator,
    private val repository: AuditRepository,
    private val fingerprints: PayloadFingerprint,
) {
    @Transactional
    fun ingest(request: CreateAuditRequest): IngestionResult {
        require(request.sourceCurrency != request.targetCurrency) { "Source and target currencies must differ" }
        val fingerprint = fingerprints.create(request)
        repository.find(request.transactionId)?.let { return replay(it, fingerprint) }
        val rate =
            rates.latestAtOrBefore(CurrencyPair(request.sourceCurrency, request.targetCurrency), request.transactionTimestamp)
                ?: throw MarketRateUnavailableException(request.sourceCurrency, request.targetCurrency, request.transactionTimestamp)
        val calculation = calculator.calculate(request.sourceAmount, request.targetAmount, rate.rate)
        val saved = repository.insert(request, fingerprint, MarketRateSnapshot(rate.rate), calculation)
        if (saved.fingerprint != fingerprint) throw ConflictingTransactionException(request.transactionId)
        return IngestionResult(saved.response(), true)
    }

    private fun replay(
        existing: StoredAudit,
        fingerprint: String,
    ): IngestionResult {
        if (existing.fingerprint != fingerprint) throw ConflictingTransactionException(existing.transactionId)
        return IngestionResult(existing.response(), false)
    }
}
