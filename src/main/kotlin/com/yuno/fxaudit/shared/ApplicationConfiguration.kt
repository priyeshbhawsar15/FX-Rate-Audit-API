package com.yuno.fxaudit.shared

import com.yuno.fxaudit.audit.domain.FxCalculator
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
class ApplicationConfiguration {
    @Bean fun fxCalculator() = FxCalculator()

    @Bean fun clock(): Clock = Clock.systemUTC()
}
