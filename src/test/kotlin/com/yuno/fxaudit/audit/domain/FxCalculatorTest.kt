package com.yuno.fxaudit.audit.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.RoundingMode

class FxCalculatorTest {
    private val calculator = FxCalculator()

    @Test
    fun `derives applied rate from source and target amounts`() {
        assertThat(calculator.deriveAppliedRate(bd("450"), bd("100")))
            .isEqualByComparingTo("4.500000000000000000")
    }

    @Test
    fun `calculates spread and target-currency loss`() {
        val result = calculator.calculate(bd("460"), bd("100"), bd("4.5"))

        assertThat(result.appliedRate).isEqualByComparingTo("4.600000000000000000")
        assertThat(result.spreadPercent).isEqualByComparingTo("2.222222222222222200")
        assertThat(result.estimatedLoss).isEqualByComparingTo("2.222222222222222222")
        assertThat(result.flagged).isFalse()
        assertThat(result.severity).isEqualTo(Severity.YELLOW)
    }

    @Test
    fun `spread exactly at strict flag threshold is yellow and not flagged`() {
        val result = calculator.calculate(bd("102.5"), bd("100"), BigDecimal.ONE)

        assertThat(result.spreadPercent).isEqualByComparingTo("2.5")
        assertThat(result.flagged).isFalse()
        assertThat(result.severity).isEqualTo(Severity.YELLOW)
    }

    @Test
    fun `spread immediately above flag threshold is red and flagged`() {
        val result = calculator.calculate(bd("102.5000000000000001"), bd("100"), BigDecimal.ONE)

        assertThat(result.spreadPercent).isGreaterThan(bd("2.5"))
        assertThat(result.flagged).isTrue()
        assertThat(result.severity).isEqualTo(Severity.RED)
    }

    @Test
    fun `severity boundaries are inclusive at green and yellow upper limits`() {
        assertThat(calculator.classify(bd("1.5"))).isEqualTo(Severity.GREEN)
        assertThat(calculator.classify(bd("1.5000000001"))).isEqualTo(Severity.YELLOW)
        assertThat(calculator.classify(bd("2.5"))).isEqualTo(Severity.YELLOW)
        assertThat(calculator.classify(bd("2.5000000001"))).isEqualTo(Severity.RED)
    }

    @Test
    fun `favorable conversion is green with zero estimated loss`() {
        val result = calculator.calculate(bd("440"), bd("100"), bd("4.5"))

        assertThat(result.spreadPercent).isNegative()
        assertThat(result.severity).isEqualTo(Severity.GREEN)
        assertThat(result.flagged).isFalse()
        assertThat(result.estimatedLoss).isEqualByComparingTo(BigDecimal.ZERO)
    }

    @Test
    fun `non-terminating divisions use configured scale and rounding`() {
        val result = calculator.calculate(BigDecimal.ONE, bd("3"), bd("0.3"))

        assertThat(result.appliedRate.scale()).isEqualTo(18)
        assertThat(result.appliedRate).isEqualByComparingTo("0.333333333333333333")
        assertThat(result.spreadPercent).isEqualByComparingTo("11.111111111111111000")
    }

    @Test
    fun `supports explicit precision policy`() {
        val lowPrecision = FxCalculator(calculationScale = 4, roundingMode = RoundingMode.HALF_UP)

        assertThat(lowPrecision.deriveAppliedRate(BigDecimal.ONE, bd("6")))
            .isEqualByComparingTo("0.1667")
    }

    @Test
    fun `rejects nonpositive inputs and invalid scale`() {
        listOf(BigDecimal.ZERO, bd("-1")).forEach { invalid ->
            assertThatIllegalArgumentException()
                .isThrownBy { calculator.calculate(invalid, BigDecimal.ONE, BigDecimal.ONE) }
                .withMessageContaining("sourceAmount")
            assertThatIllegalArgumentException()
                .isThrownBy { calculator.calculate(BigDecimal.ONE, invalid, BigDecimal.ONE) }
                .withMessageContaining("targetAmount")
            assertThatIllegalArgumentException()
                .isThrownBy { calculator.calculate(BigDecimal.ONE, BigDecimal.ONE, invalid) }
                .withMessageContaining("marketRate")
        }
        assertThatIllegalArgumentException().isThrownBy { FxCalculator(calculationScale = -1) }
    }

    private fun bd(value: String) = BigDecimal(value)
}
