package com.yuno.fxaudit.audit.ingest

import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
@RequestMapping("/api/v1/audits")
class AuditController(
    private val service: AuditIngestionService,
) {
    @PostMapping
    fun create(
        @Valid @RequestBody request: CreateAuditRequest,
    ): ResponseEntity<AuditResponse> {
        val result = service.ingest(request)
        return if (result.created) {
            ResponseEntity.created(URI.create("/api/v1/audits/${request.transactionId}")).body(result.audit)
        } else {
            ResponseEntity.ok(result.audit)
        }
    }
}
