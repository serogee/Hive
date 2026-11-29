package io.github.serogee.hive.ui.rooms

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerLimitInputTest {
    @Test
    fun noLimitIgnoresTheNumber() {
        assertEquals(PlayerLimitInput.None, PlayerLimitInput.of(limited = false, typed = "1"))
    }

    @Test
    fun aLimitIsFromTwoToFiveHundred() {
        assertEquals(PlayerLimitInput.Limit(2), PlayerLimitInput.of(limited = true, typed = "2"))
        assertEquals(PlayerLimitInput.Limit(500), PlayerLimitInput.of(limited = true, typed = "500"))
        listOf("", "0", "1", "501").forEach { assertEquals(PlayerLimitInput.Invalid, PlayerLimitInput.of(limited = true, typed = it)) }
    }

    @Test
    fun theCountShowsTheLimitWhenThereIsOne() {
        assertEquals("8 of 30 Players", playerCountLabel(8, 30))
        assertEquals("8 Players", playerCountLabel(8, null))
        assertEquals("1 Player", playerCountLabel(1, null))
        assertEquals("0 Players", playerCountLabel(0, null))
    }
}
