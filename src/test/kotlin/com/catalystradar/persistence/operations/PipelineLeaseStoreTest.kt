package com.catalystradar.persistence.operations

import com.catalystradar.application.pipeline.PipelineService
import com.catalystradar.persistence.PostgresIntegrationTest
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Transactional
class PipelineLeaseStoreTest : PostgresIntegrationTest() {

    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var pipeline: PipelineService

    private fun holders(): List<String> =
        jdbc.sql("SELECT holder FROM pipeline_lease").query { rs, _ -> rs.getString("holder") }.list()

    @Test
    fun `one holder at a time, released by its owner only`() {
        val local = PipelineLeaseStore(jdbc, Duration.ofMinutes(10))
        val batch = PipelineLeaseStore(jdbc, Duration.ofMinutes(10))
        assertTrue(local.tryAcquire())
        assertTrue(local.tryAcquire(), "re-entrant for the same holder")
        assertFalse(batch.tryAcquire())
        batch.release()
        assertEquals(listOf(local.holder), holders())
        local.release()
        assertTrue(batch.tryAcquire())
        batch.release()
        assertEquals(emptyList(), holders())
    }

    @Test
    fun `an expired lease of a crashed holder is taken over`() {
        val crashed = PipelineLeaseStore(jdbc, Duration.ofMinutes(10))
        assertTrue(crashed.tryAcquire())
        jdbc.sql("UPDATE pipeline_lease SET expires_at = now() - interval '1 second'").update()
        val next = PipelineLeaseStore(jdbc, Duration.ofMinutes(10))
        assertTrue(next.tryAcquire())
        assertEquals(listOf(next.holder), holders())
        next.release()
        crashed.release()
    }

    @Test
    fun `a pipeline run is skipped while another process holds the lease`() = runTest {
        jdbc.sql(
            "INSERT INTO pipeline_lease (name, holder, acquired_at, expires_at) " +
                "VALUES ('pipeline', 'other-process', now(), now() + interval '10 minutes')",
        ).update()
        val result = pipeline.runCycle()
        assertTrue(result.alreadyRunning)
        assertEquals("SKIPPED", result.status)
        assertEquals(listOf("other-process"), holders())
    }
}
