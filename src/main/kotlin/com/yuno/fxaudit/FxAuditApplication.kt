package com.yuno.fxaudit

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class FxAuditApplication

@Suppress("SpreadOperator")
fun main(args: Array<String>) {
    runApplication<FxAuditApplication>(*args)
}
