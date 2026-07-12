package com.yuno.fxaudit.audit.query

import com.yuno.fxaudit.audit.domain.Severity
import com.yuno.fxaudit.audit.ingest.AuditResponse
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/audits")
class AuditQueryController(
    private val repository: AuditQueryRepository,
) {
    @GetMapping("/flagged")
    fun flagged(
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "50") @Min(1) @Max(200) size: Int,
        @RequestParam(required = false) severity: Severity?,
    ) = repository.flagged(page, size, severity)

    @GetMapping("/trends")
    fun trends(
        @RequestParam(defaultValue = "daily") period: String,
        @RequestParam(required = false) psp: String?,
    ) = repository.trends(period, psp)

    @GetMapping("/summary")
    fun summary() = repository.summary()

    @GetMapping("/{transactionId}")
    fun detail(
        @PathVariable transactionId: String,
    ): AuditResponse = repository.detail(transactionId) ?: throw AuditNotFoundException(transactionId)
}

@ResponseStatus(HttpStatus.NOT_FOUND)
class AuditNotFoundException(
    id: String,
) : RuntimeException("Audit '$id' was not found")
