package com.catalystradar.persistence

import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlywayMigrationTest : PostgresIntegrationTest() {

    @Autowired
    private lateinit var flyway: Flyway

    @Autowired
    private lateinit var jdbc: JdbcClient

    @Test
    fun `applies all POC schema migrations from an empty database`() {
        val applied = flyway.info().applied()

        assertTrue(applied.any { it.version.version == "1" }, "V1 migration not applied: $applied")
        assertTrue(applied.any { it.version.version == "2" }, "V2 migration not applied: $applied")
        assertTrue(applied.any { it.version.version == "3" }, "V3 migration not applied: $applied")
        assertTrue(applied.any { it.version.version == "4" }, "V4 migration not applied: $applied")
        assertTrue(applied.any { it.version.version == "5" }, "V5 migration not applied: $applied")
    }

    @Test
    fun `creates expected POC tables`() {
        val tables = jdbc.sql(
            "SELECT tablename FROM pg_tables WHERE schemaname = 'public'",
        ).query(String::class.java).list().toSet()

        assertEquals(
            setOf(
                "companies",
                "company_aliases",
                "source_documents",
                "source_document_companies",
                "document_processing",
                "operation_runs",
                "document_processing_attempts",
                "operation_run_issues",
                "document_processing_steps",
                "company_valuation_records",
                "company_valuation_event_contributions",
                "company_valuation_contribution_sources",
                "event_clusters",
                "events",
                "catalyst_snapshots",
                "extraction_results",
                "state_transitions",
                "model_runs",
                "ingestion_runs",
                "api_clients",
                "score_versions",
                "source_document_unresolved_tickers",
                "pipeline_lease",
                "flyway_schema_history",
            ),
            tables,
        )
    }

    @Test
    fun `enables vector extension`() {
        val extensions = jdbc.sql(
            "SELECT extname FROM pg_extension WHERE extname IN ('vector', 'pgcrypto')",
        ).query(String::class.java).list().toSet()

        assertEquals(setOf("vector", "pgcrypto"), extensions)
    }
}
