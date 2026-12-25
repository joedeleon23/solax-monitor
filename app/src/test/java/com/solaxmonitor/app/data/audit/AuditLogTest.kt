package com.solaxmonitor.app.data.audit

import com.solaxmonitor.app.data.FakeAuditDao
import com.solaxmonitor.app.data.NOW
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditLogTest {
    /** Moves on one second per reading, so every entry has its own time. */
    private val clock = object : Clock() {
        var readings = 0L
        override fun instant(): Instant = NOW.plusSeconds(readings++)
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val log = AuditLog(FakeAuditDao(), clock)

    @Test
    fun `only the newest 1,000 entries are kept`() = runBlocking {
        repeat(1_005) { log.record(AuditEvent.TokenRefresh) }

        val entries = log.entries.first()
        assertEquals(1_000, entries.size)
        assertEquals(NOW.plusSeconds(1_004).toEpochMilli(), entries.first().timestampMillis)
        assertEquals(NOW.plusSeconds(5).toEpochMilli(), entries.last().timestampMillis)
    }

    @Test
    fun `clear leaves exactly one LogCleared entry`() = runBlocking {
        repeat(3) { log.record(AuditEvent.ApiError, AuditResult.Server) }

        log.clear()

        val entry = log.entries.first().single()
        assertEquals(AuditEvent.LogCleared to AuditResult.Success, entry.event to entry.result)
        assertEquals(NOW.plusSeconds(3).toEpochMilli(), entry.timestampMillis)
    }

    @Test
    fun `CSV has a header and one row per entry, newest first, in UTC`() = runBlocking {
        log.record(AuditEvent.SignIn)
        log.record(AuditEvent.RateLimit, AuditResult.RateLimited)

        assertEquals(
            "timestamp_utc,event,result\n" +
                "2026-01-02T03:04:06Z,RateLimit,RateLimited\n" +
                "2026-01-02T03:04:05Z,SignIn,Success\n",
            log.exportCsv(),
        )
    }

    @Test
    fun `an entry has no text column that could hold a secret`() {
        val types = AuditEntry::class.java.declaredFields.map { it.type }
        assertTrue(types.isNotEmpty())
        assertTrue(types.all { it.isPrimitive || it.isEnum })
    }
}
