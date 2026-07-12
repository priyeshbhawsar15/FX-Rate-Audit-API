package com.yuno.fxaudit.shared.api

import com.yuno.fxaudit.audit.ingest.ConflictingTransactionException
import com.yuno.fxaudit.audit.ingest.MarketRateUnavailableException
import com.yuno.fxaudit.audit.query.AuditNotFoundException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.time.Instant

data class ApiError(
    val timestamp: Instant,
    val status: Int,
    val code: String,
    val message: String,
    val path: String,
    val fieldErrors: Map<String, String> = emptyMap(),
)

@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(ConflictingTransactionException::class)
    fun conflict(
        ex: ConflictingTransactionException,
        req: HttpServletRequest,
    ) = error(HttpStatus.CONFLICT, "TRANSACTION_CONFLICT", ex.message!!, req)

    @ExceptionHandler(MarketRateUnavailableException::class)
    fun noRate(
        ex: MarketRateUnavailableException,
        req: HttpServletRequest,
    ) = error(HttpStatus.UNPROCESSABLE_ENTITY, "MARKET_RATE_UNAVAILABLE", ex.message!!, req)

    @ExceptionHandler(AuditNotFoundException::class)
    fun notFound(
        ex: AuditNotFoundException,
        req: HttpServletRequest,
    ) = error(HttpStatus.NOT_FOUND, "AUDIT_NOT_FOUND", ex.message!!, req)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun validation(
        ex: MethodArgumentNotValidException,
        req: HttpServletRequest,
    ): ResponseEntity<ApiError> {
        val fields = ex.bindingResult.fieldErrors.associate { it.field to (it.defaultMessage ?: "invalid") }
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed", req, fields)
    }

    @ExceptionHandler(IllegalArgumentException::class, HttpMessageNotReadableException::class)
    fun badRequest(
        ex: Exception,
        req: HttpServletRequest,
    ) = error(
        HttpStatus.BAD_REQUEST,
        "INVALID_REQUEST",
        ex.message ?: "Invalid request",
        req,
    )

    private fun error(
        status: HttpStatus,
        code: String,
        message: String,
        req: HttpServletRequest,
        fields: Map<String, String> = emptyMap(),
    ) = ResponseEntity.status(status).body(ApiError(Instant.now(), status.value(), code, message, req.requestURI, fields))
}
