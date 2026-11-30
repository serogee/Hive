package io.github.serogee.hive.core.model

import io.github.serogee.hive.core.api.HiveJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BeeAvatarTest {
    @Test
    fun fromNameIsDeterministicAndCaseTrimInsensitive() {
        val first = BeeAvatar.fromName("Sero")
        val second = BeeAvatar.fromName("  sero  ")
        assertEquals(first, second)
        assertEquals(BeeAvatar.fromName(""), BeeAvatar.fromName("   "))
    }

    @Test
    fun fromNameProducesVariedAvatarsForDifferentNames() {
        val names = listOf("Maya", "Kai", "Nadia", "Toby", "Zara", "Leo", "Mina", "Sero", "Devon", "Rina")
        val avatars = names.map { BeeAvatar.fromName(it) }.toSet()
        assertEquals(names.size, avatars.size)
    }

    @Test
    fun fromNameAvoidsSameHueBackdropAndCoatCollisions() {
        val sampleNames = (1..200).map { "Player_$it" } + listOf("Guest", "Alex", "日本語", "José")
        for (name in sampleNames) {
            val avatar = BeeAvatar.fromName(name)
            assertTrue(avatar.backdrop in 0 until BeeAvatar.BACKDROP_COUNT)
            assertTrue(avatar.coat in 0 until BeeAvatar.COAT_COUNT)
            assertNotEquals(
                BeeAvatar.BACKDROP_HUE_GROUPS[avatar.backdrop],
                BeeAvatar.COAT_HUE_GROUPS[avatar.coat],
                "Backdrop and coat hue matched for $name: $avatar",
            )
        }
    }

    @Test
    fun sanitizedClampsOutOfRangePaletteIndices() {
        val dirty = BeeAvatar(coat = -4, accent = 99, wingTint = 12, backdrop = -1)
        val clean = dirty.sanitized()
        assertEquals(0, clean.coat)
        assertEquals(BeeAvatar.ACCENT_COUNT - 1, clean.accent)
        assertEquals(BeeAvatar.WING_TINT_COUNT - 1, clean.wingTint)
        assertEquals(0, clean.backdrop)
    }

    @Test
    fun serializesAndDeserializesCleanly() {
        val original = BeeAvatar(
            body = BeeBody.RISO,
            stripes = BeeStripes.CHEVRON,
            coat = 2,
            accent = 5,
            wings = BeeWings.HEX,
            wingTint = 1,
            eyes = BeeEyes.WINK,
            mouth = BeeMouth.CAT,
            headgear = BeeHeadgear.WIZARD,
            eyewear = BeeEyewear.SHADES,
            backdrop = 6,
            pattern = BeePattern.HONEYCOMB,
        )
        val encoded = HiveJson.encodeToString(BeeAvatar.serializer(), original)
        val decoded = HiveJson.decodeFromString(BeeAvatar.serializer(), encoded)
        assertEquals(original, decoded)
    }
}
