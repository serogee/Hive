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
    fun `stack subtitle prefers trimmed description and falls back to edited date`() {
        val updatedAt = today.minusDays(2).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val withDesc = StackSummary(
            id = StackId("s1"),
            title = "Networking",
            description = "  OSI layers and DNS  ",
            questionCount = 6,
            updatedAt = updatedAt,
        )
        val withoutDesc = withDesc.copy(id = StackId("s2"), description = "   ")

        assertEquals("OSI layers and DNS", stackSubtitle(withDesc, zone, today))
        assertEquals("Edited Nov 28, 2026", stackSubtitle(withoutDesc, zone, today))
    }
}
