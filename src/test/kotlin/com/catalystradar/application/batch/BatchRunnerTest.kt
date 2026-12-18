package com.catalystradar.application.batch

import com.catalystradar.application.catalyst.DailySnapshotResult
import com.catalystradar.application.catalyst.DailySnapshotService
import com.catalystradar.application.catalyst.DailySnapshotStatus
import com.catalystradar.application.operations.OperationTrigger
import com.catalystradar.application.pipeline.PipelineResult
import com.catalystradar.application.pipeline.PipelineService
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.bean.override.mockito.MockitoBean
import kotlin.test.assertEquals

/** Batch mode runs one pipeline cycle and one snapshot pass; the exit code reports failure. */
@SpringBootTest(
    classes = [BatchRunner::class],
    properties = ["catalyst.batch.enabled=true"],
)
class BatchRunnerTest {

    @MockitoBean
    private lateinit var pipeline: PipelineService

    @MockitoBean
    private lateinit var snapshots: DailySnapshotService

    @Autowired
    private lateinit var runner: BatchRunner

    @Test
    fun `one cycle then snapshots, exit 0 on success or partial`() = runTest {
        whenever(pipeline.runCycle(any(), eq(OperationTrigger.SCHEDULED))).thenReturn(PipelineResult("PARTIAL", 1, 1, 1))
        whenever(snapshots.recalculateActive(any(), eq(OperationTrigger.SCHEDULED)))
            .thenReturn(DailySnapshotResult(DailySnapshotStatus.SUCCESS, 2, 2, 0))

        assertEquals(0, runner.runOnce())

        verify(pipeline, times(1)).runCycle(any(), eq(OperationTrigger.SCHEDULED))
        verify(snapshots, times(1)).recalculateActive(any(), eq(OperationTrigger.SCHEDULED))
    }

    @Test
    fun `failed pipeline gives exit code 1`() = runTest {
        whenever(pipeline.runCycle(any(), eq(OperationTrigger.SCHEDULED))).thenReturn(PipelineResult("FAILED", 0, 0, 0))
        whenever(snapshots.recalculateActive(any(), eq(OperationTrigger.SCHEDULED)))
            .thenReturn(DailySnapshotResult(DailySnapshotStatus.SUCCESS, 0, 0, 0))

        assertEquals(1, runner.runOnce())
    }

    @Test
    fun `snapshot failure gives exit code 1`() = runTest {
        whenever(pipeline.runCycle(any(), eq(OperationTrigger.SCHEDULED))).thenReturn(PipelineResult("SUCCESS", 0, 0, 0))
        whenever(snapshots.recalculateActive(any(), eq(OperationTrigger.SCHEDULED))).thenThrow(IllegalStateException("db"))

        assertEquals(1, runner.runOnce())
    }
}
