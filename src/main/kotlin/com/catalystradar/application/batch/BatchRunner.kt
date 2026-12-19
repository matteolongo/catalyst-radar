package com.catalystradar.application.batch

import com.catalystradar.application.catalyst.DailySnapshotService
import com.catalystradar.application.operations.OperationTrigger
import com.catalystradar.application.pipeline.PipelineService
import java.time.Duration
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.ExitCodeGenerator
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * One-shot mode for hosts without an always-on process (cron, CI runners):
 * one full pipeline cycle, then the daily snapshot pass, then the process exits.
 * Exit code 0 when both finish (PARTIAL included), 1 when either fails or throws.
 * Enabled with catalyst.batch.enabled=true; the schedulers stay off.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@ConditionalOnProperty(name = ["catalyst.batch.enabled"], havingValue = "true")
class BatchRunner(
    private val pipeline: PipelineService,
    private val snapshots: DailySnapshotService,
    @Value("\${catalyst.batch.lease-wait:PT20M}") private val leaseWait: Duration = Duration.ofMinutes(20),
    @Value("\${catalyst.batch.lease-poll:PT30S}") private val leasePoll: Duration = Duration.ofSeconds(30),
) : ApplicationRunner, ExitCodeGenerator {

    private val log = LoggerFactory.getLogger(BatchRunner::class.java)

    @Volatile
    private var exitCode = 0

    override fun run(args: ApplicationArguments) {
        exitCode = runOnce()
    }

    fun runOnce(): Int {
        var failed = false
        try {
            var cycle = runBlocking { pipeline.runCycle(trigger = OperationTrigger.SCHEDULED) }
            // Another process on this database (an operator's local instance) holds the pipeline lease:
            // wait for its run to end instead of skipping the day's cycle.
            val deadline = System.nanoTime() + leaseWait.toNanos()
            while (cycle.alreadyRunning && System.nanoTime() < deadline) {
                log.info("batch pipeline cycle waiting: another run holds the pipeline lease")
                Thread.sleep(leasePoll.toMillis())
                cycle = runBlocking { pipeline.runCycle(trigger = OperationTrigger.SCHEDULED) }
            }
            log.info(
                "batch pipeline cycle finished status={} processed={} events={} rescored={}",
                cycle.status,
                cycle.documentsProcessed,
                cycle.eventsExtracted,
                cycle.companiesRescored,
            )
            failed = cycle.status == "FAILED" || cycle.alreadyRunning
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.error("batch pipeline cycle failed", e)
            failed = true
        }
        // Snapshots run even after a failed cycle: they need no provider and keep the daily history continuous.
        try {
            val daily = snapshots.recalculateActive(trigger = OperationTrigger.SCHEDULED)
            log.info(
                "batch daily snapshots finished status={} considered={} recalculated={} failures={}",
                daily.status,
                daily.companiesConsidered,
                daily.companiesRecalculated,
                daily.failures,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.error("batch daily snapshots failed", e)
            failed = true
        }
        return if (failed) 1 else 0
    }

    override fun getExitCode(): Int = exitCode
}
