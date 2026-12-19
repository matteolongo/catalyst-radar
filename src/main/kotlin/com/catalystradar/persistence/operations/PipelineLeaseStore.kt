package com.catalystradar.persistence.operations

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.lang.management.ManagementFactory
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Database lease that keeps pipeline runs of different processes on the same
 * database from overlapping (V12). Held for the length of one run, renewed in
 * the background at a third of its time to live, released at the end.
 */
@Repository
class PipelineLeaseStore(
    private val jdbc: JdbcClient,
    @Value("\${catalyst.pipeline.lease-ttl:PT10M}") private val ttl: Duration = Duration.ofMinutes(10),
) {
    private val log = LoggerFactory.getLogger(PipelineLeaseStore::class.java)
    val holder: String = "${ManagementFactory.getRuntimeMXBean().name}-${UUID.randomUUID().toString().take(8)}".take(128)
    private val heartbeat: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "pipeline-lease").apply { isDaemon = true }
    }
    @Volatile private var renewal: ScheduledFuture<*>? = null

    /** True when this process now holds the lease; false while another live process does. */
    fun tryAcquire(): Boolean {
        val taken = jdbc.sql(
            """
            INSERT INTO pipeline_lease (name, holder, acquired_at, expires_at)
            VALUES (:name, :holder, now(), now() + make_interval(secs => :ttl))
            ON CONFLICT (name) DO UPDATE
                SET holder = EXCLUDED.holder, acquired_at = EXCLUDED.acquired_at, expires_at = EXCLUDED.expires_at
                WHERE pipeline_lease.expires_at < now() OR pipeline_lease.holder = EXCLUDED.holder
            """.trimIndent(),
        ).param("name", NAME).param("holder", holder).param("ttl", ttl.toMillis() / 1000.0).update() == 1
        if (taken) {
            val every = (ttl.toMillis() / 3).coerceAtLeast(1000)
            renewal = heartbeat.scheduleAtFixedRate(::renew, every, every, TimeUnit.MILLISECONDS)
        }
        return taken
    }

    private fun renew() {
        try {
            val kept = jdbc.sql(
                "UPDATE pipeline_lease SET expires_at = now() + make_interval(secs => :ttl) WHERE name = :name AND holder = :holder",
            ).param("ttl", ttl.toMillis() / 1000.0).param("name", NAME).param("holder", holder).update() == 1
            if (!kept) log.warn("pipeline lease lost by {}", holder)
        } catch (e: RuntimeException) {
            log.warn("pipeline lease renewal failed: {}", e.message)
        }
    }

    /** Idempotent: deletes only this process's own lease. */
    fun release() {
        renewal?.cancel(false)
        renewal = null
        jdbc.sql("DELETE FROM pipeline_lease WHERE name = :name AND holder = :holder")
            .param("name", NAME).param("holder", holder).update()
    }

    private companion object {
        const val NAME = "pipeline"
    }
}
