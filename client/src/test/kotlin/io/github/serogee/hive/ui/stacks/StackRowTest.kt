package io.github.serogee.hive.ui.stacks

import io.github.serogee.hive.core.model.StackId
import io.github.serogee.hive.data.stacks.StackSummary
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class StackRowTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val today = LocalDate.of(2026, 11, 30)
    private val defaultLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.US)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(defaultLocale)

    @Test
    fun `fanned stack layer count scales from zero to two with question count`() {
        assertEquals(0, stackLayerCount(0))
        assertEquals(0, stackLayerCount(1))
        assertEquals(1, stackLayerCount(2))
        assertEquals(1, stackLayerCount(5))
        assertEquals(2, stackLayerCount(6))
        assertEquals(2, stackLayerCount(24))
    }

    @Test
    fun `stack subtitle always shows last opened date from lastOpenedAt`() {
        val editedAt = today.minusDays(5).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val openedToday = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        val openedYesterday = today.minusDays(1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val openedEarlier = today.minusDays(2).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val base = StackSummary(
            id = StackId("s1"),
            title = "Networking",
            description = "OSI layers and DNS",
            questionCount = 6,
            updatedAt = editedAt,
            lastOpenedAt = openedToday,
        )

        assertEquals("Last opened today", stackSubtitle(base, zone, today))
        assertEquals("Last opened yesterday", stackSubtitle(base.copy(lastOpenedAt = openedYesterday), zone, today))
        assertEquals("Last opened Nov 28, 2026", stackSubtitle(base.copy(lastOpenedAt = openedEarlier), zone, today))
    }
}
