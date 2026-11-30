package io.github.serogee.hive.ui.accounts

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryDateTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val today = LocalDate.of(2026, 11, 24)
    private val defaultLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.US)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(defaultLocale)

    private fun label(date: LocalDate, hour: Int) =
        historyDate(date.atTime(hour, 30).atZone(zone).toInstant().toEpochMilli(), zone, today)

    @Test
    fun `days follow the phone's time zone`() {
        assertEquals("today", label(today, hour = 0))
        assertEquals("today", label(today, hour = 23))
        assertEquals("yesterday", label(today.minusDays(1), hour = 23))
    }

    @Test
    fun `older reviews show their date`() {
        assertEquals("Nov 22, 2026", label(today.minusDays(2), hour = 12))
    }

    @Test
    fun `session dates include time for today and capitalized labels for older days`() {
        val time = LocalTime.of(16, 15)
        val todayAt = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
        val yesterdayAt = today.minusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val olderAt = today.minusDays(3).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val expectedTime = time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

        assertEquals("Today, $expectedTime", sessionDate(todayAt, zone, today))
        assertEquals("Yesterday", sessionDate(yesterdayAt, zone, today))
        assertEquals("Nov 21, 2026", sessionDate(olderAt, zone, today))
    }
}
