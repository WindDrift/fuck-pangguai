package io.github.winddrift.fuckpangguai.diagnostics

import io.github.winddrift.fuckpangguai.diagnostics.model.DiagEvent
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.diagnostics.model.TraceOutcome
import io.github.winddrift.fuckpangguai.diagnostics.model.WaterTrace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportTest {

    private val trace = WaterTrace(
        traceId = "trace-crash",
        startedAt = 1_000,
        outcome = TraceOutcome.Running,
    )

    @Test
    fun `crash entry captures exception stack and current trace`() {
        val recorder = CrashRecorder(
            appVersion = "1.14.0-abc1234",
            buildType = "diagnostic",
            traceProvider = { trace },
            onCrash = {},
            clock = { 42L },
        )

        val entry = recorder.buildEntry(Thread.currentThread(), IllegalStateException("boom"))

        assertEquals(42L, entry.at)
        assertTrue(entry.exception.contains("IllegalStateException"))
        assertTrue(entry.exception.contains("boom"))
        assertTrue(entry.stack.contains("CrashReportTest"))
        assertEquals("trace-crash", entry.traceId)
        assertEquals(trace, entry.trace)
        assertEquals("diagnostic", entry.buildType)
    }

    @Test
    fun `crash without a current trace still records the stack`() {
        val recorder = CrashRecorder(
            appVersion = "1.14.0-abc1234",
            buildType = "release",
            traceProvider = { null },
            onCrash = {},
        )

        val entry = recorder.buildEntry(Thread.currentThread(), RuntimeException("oops"))

        assertEquals("", entry.traceId)
        assertEquals(null, entry.trace)
        assertTrue(entry.stack.isNotBlank())
    }

    @Test
    fun `version filter selects matching diagnostic records`() {
        val snapshot = DiagnosticsSnapshot(
            events = listOf(
                DiagEvent("e1", 1L, DiagLevel.Info, DiagFlow.App, "one", appVersion = "1.0"),
                DiagEvent("e2", 2L, DiagLevel.Info, DiagFlow.App, "two", appVersion = "2.0"),
            ),
            traces = listOf(trace.copy(appVersion = "1.0"), trace.copy(traceId = "other", appVersion = "2.0")),
            crashes = listOf(
                io.github.winddrift.fuckpangguai.diagnostics.model.CrashEntry(
                    "c1", 1L, "main", "error", "stack", appVersion = "1.0",
                ),
                io.github.winddrift.fuckpangguai.diagnostics.model.CrashEntry(
                    "c2", 2L, "main", "error", "stack", appVersion = "2.0",
                ),
            ),
        )

        val filtered = snapshot.filterByAppVersion("1.0")

        assertEquals(listOf("e1"), filtered.events.map { it.id })
        assertEquals(listOf("trace-crash"), filtered.traces.map { it.traceId })
        assertEquals(listOf("c1"), filtered.crashes.map { it.id })
        assertEquals(snapshot, snapshot.filterByAppVersion(null))
    }

    @Test
    fun `handle delivers the crash entry once`() {
        val delivered = mutableListOf<String>()
        val recorder = CrashRecorder(
            appVersion = "v",
            buildType = "release",
            traceProvider = { null },
            onCrash = { delivered += it.exception },
        )

        recorder.handle(Thread.currentThread(), IllegalStateException("handled"))

        assertEquals(1, delivered.size)
        assertTrue(delivered.single().contains("handled"))
    }
}
