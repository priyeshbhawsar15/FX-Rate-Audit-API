package com.yuno.fxaudit

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.SpringBootApplication

class FxAuditApplicationTest {
    @Test
    fun `application entry point is a Spring Boot application`() {
        assertThat(FxAuditApplication::class.java.isAnnotationPresent(SpringBootApplication::class.java)).isTrue()
    }
}
