package com.solerunner26.zeusreader.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

class ReadingRemindersTest {
    private val today = LocalDate.of(2026, 12, 4)

    @Test
    fun `next run is today if the time is ahead, else tomorrow`() {
        val now = LocalDateTime.of(2026, 12, 4, 18, 0)
        assertEquals(Duration.ofHours(2), ReadingReminders.delayUntil(now, 20 * 60))
        assertEquals(Duration.ofHours(22), ReadingReminders.delayUntil(now, 16 * 60))
    }

    @Test
    fun `daily nudge stays quiet once the goal is met`() {
        assertNull(ReadingReminders.message("daily", todayMinutes = 25, goalMinutes = 20, streak = 3, owlName = "Bolt"))
        assertNotNull(ReadingReminders.message("daily", todayMinutes = 5, goalMinutes = 20, streak = 3, owlName = "Bolt"))
    }

    @Test
    fun `streak saver only fires when a streak is at risk`() {
        assertNull(ReadingReminders.message("streak", todayMinutes = 0, goalMinutes = 20, streak = 0, owlName = "Bolt"))
        assertNull(ReadingReminders.message("streak", todayMinutes = 3, goalMinutes = 20, streak = 4, owlName = "Bolt"))
        val msg = ReadingReminders.message("streak", todayMinutes = 0, goalMinutes = 20, streak = 4, owlName = "Hoot")!!
        assertTrue(msg.first.contains("4-day"))
        assertTrue(msg.second.contains("Hoot"))
    }

    @Test
    fun `streak counts back from yesterday when today is not read yet`() {
        val days = mapOf(today.minusDays(1) to 600L, today.minusDays(2) to 120L, today.minusDays(4) to 900L)
        assertEquals(2, ReadingReminders.streakFrom(days, today))
        assertEquals(3, ReadingReminders.streakFrom(days + (today to 61L), today))
        assertEquals(0, ReadingReminders.streakFrom(mapOf(today.minusDays(1) to 30L), today))
    }
}
