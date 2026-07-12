package com.yuno.fxaudit.db

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.sql.Connection
import java.sql.SQLException
import java.time.Instant

@Testcontainers(disabledWithoutDocker = true)
class FlywayMigrationTest {
    @Test
    fun `migration creates expected columns types constraints and indexes`() {
        connection().use { connection ->
            val columns =
                connection
                    .prepareStatement(
                        """
                        SELECT table_name, column_name, data_type, numeric_precision, numeric_scale
                        FROM information_schema.columns
                        WHERE table_schema = 'public' AND table_name IN ('market_rates', 'audit_results')
                        """.trimIndent(),
                    ).use { statement ->
                        statement.executeQuery().use { results ->
                            buildSet {
                                while (results.next()) {
                                    add("${results.getString("table_name")}.${results.getString("column_name")}")
                                    if (results.getString("data_type") == "numeric") {
                                        assertThat(results.getInt("numeric_precision")).isEqualTo(38)
                                        assertThat(results.getInt("numeric_scale")).isEqualTo(18)
                                    }
                                }
                            }
                        }
                    }

            assertThat(columns).contains(
                "market_rates.source_currency",
                "market_rates.effective_at",
                "audit_results.transaction_id",
                "audit_results.spread_percent",
                "audit_results.audited_at",
            )
            assertThat(indexNames(connection)).contains(
                "idx_market_rates_pair_effective_desc",
                "idx_audit_results_flagged_timestamp",
                "idx_audit_results_pair",
                "idx_audit_results_target_currency",
            )
        }
    }

    @Test
    fun `market rates preserve precision and timezone instants`() {
        val timestamp = Instant.parse("2025-01-02T03:04:05.123456Z")
        val rate = BigDecimal("4.123456789012345678")
        connection().use { connection ->
            connection
                .prepareStatement(
                    "INSERT INTO market_rates(source_currency,target_currency,rate,effective_at) VALUES (?,?,?,?)",
                ).use { statement ->
                    statement.setString(1, "PLN")
                    statement.setString(2, "EUR")
                    statement.setBigDecimal(3, rate)
                    statement.setObject(4, timestamp)
                    statement.executeUpdate()
                }
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT rate, effective_at FROM market_rates").use { results ->
                    assertThat(results.next()).isTrue()
                    assertThat(results.getBigDecimal("rate")).isEqualByComparingTo(rate)
                    assertThat(results.getObject("effective_at", java.time.OffsetDateTime::class.java).toInstant())
                        .isEqualTo(timestamp)
                }
            }
        }
    }

    @Test
    fun `schema rejects duplicate rates and invalid values`() {
        connection().use { connection ->
            insertRate(connection, "SEK", "EUR", "10.0", "2025-01-01T00:00:00Z")
            assertThatThrownBy {
                insertRate(connection, "SEK", "EUR", "10.1", "2025-01-01T00:00:00Z")
            }.isInstanceOf(SQLException::class.java)
        }
        connection().use { connection ->
            assertThatThrownBy {
                insertRate(connection, "EUR", "EUR", "1", "2025-01-01T00:00:00Z")
            }.isInstanceOf(SQLException::class.java)
            assertThatThrownBy {
                insertRate(connection, "EUR", "PLN", "0", "2025-01-01T00:00:00Z")
            }.isInstanceOf(SQLException::class.java)
        }
    }

    private fun connection(): Connection = postgres.createConnection("")

    private fun indexNames(connection: Connection): Set<String> =
        connection
            .prepareStatement(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'",
            ).use { statement ->
                statement.executeQuery().use { results ->
                    buildSet {
                        while (results.next()) add(results.getString(1))
                    }
                }
            }

    private fun insertRate(
        connection: Connection,
        source: String,
        target: String,
        rate: String,
        at: String,
    ) {
        connection
            .prepareStatement(
                "INSERT INTO market_rates(source_currency,target_currency,rate,effective_at) VALUES (?,?,?,?)",
            ).use { statement ->
                statement.setString(1, source)
                statement.setString(2, target)
                statement.setBigDecimal(3, BigDecimal(rate))
                statement.setObject(4, Instant.parse(at))
                statement.executeUpdate()
            }
    }

    companion object {
        @Container
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:16.4-alpine")

        @BeforeAll
        @JvmStatic
        fun migrate() {
            postgres.start()
            Flyway
                .configure()
                .dataSource(postgres.jdbcUrl, postgres.username, postgres.password)
                .load()
                .migrate()
        }

        @AfterAll
        @JvmStatic
        fun stop() {
            postgres.stop()
        }
    }
}
