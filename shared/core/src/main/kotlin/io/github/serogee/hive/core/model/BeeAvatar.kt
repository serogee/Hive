package io.github.serogee.hive.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Body silhouette variation for a customizable Hive bee avatar. */
@Serializable
enum class BeeBody(val label: String) {
    @SerialName("plush")
    PLUSH("Plush"),

    @SerialName("hexa")
    HEXA("Hexa"),

    @SerialName("fluffy")
    FLUFFY("Fluffy"),

    @SerialName("riso")
    RISO("Riso"),
}

/** Belly stripe variation compatible with every [BeeBody]. */
@Serializable
enum class BeeStripes(val label: String) {
    @SerialName("classic")
    CLASSIC("Classic"),

    @SerialName("bold")
    BOLD("Bold"),

    @SerialName("chevron")
    CHEVRON("Chevron"),

    @SerialName("patch")
    PATCH("Patch"),
}

/** Wing silhouette variation compatible with every [BeeBody]. */
@Serializable
enum class BeeWings(val label: String) {
    @SerialName("classic")
    CLASSIC("Classic"),

    @SerialName("flutter")
    FLUTTER("Flutter"),

    @SerialName("sharp")
    SHARP("Sharp"),

    @SerialName("hex")
    HEX("Hex"),

    @SerialName("clover")
    CLOVER("Clover"),
}

/** Eye expression variation. */
@Serializable
enum class BeeEyes(val label: String) {
    @SerialName("sparkle")
    SPARKLE("Sparkle"),

    @SerialName("happy")
    HAPPY("Happy"),

    @SerialName("wink")
    WINK("Wink"),

    @SerialName("cool")
    COOL("Cool"),

    @SerialName("sleepy")
    SLEEPY("Sleepy"),

    @SerialName("fierce")
    FIERCE("Fierce"),
}

/** Mouth expression variation. */
@Serializable
enum class BeeMouth(val label: String) {
    @SerialName("smile")
    SMILE("Smile"),

    @SerialName("grin")
    GRIN("Grin"),

    @SerialName("cat")
    CAT("Cat"),

    @SerialName("tiny_o")
    TINY_O("Tiny o"),

    @SerialName("calm")
    CALM("Calm"),
}

/** Headgear anchored to the top or sides of the head. */
@Serializable
enum class BeeHeadgear(val label: String) {
    @SerialName("antennae")
    ANTENNAE("Antennae"),

    @SerialName("crown")
    CROWN("Crown"),

    @SerialName("sprout")
    SPROUT("Sprout"),

    @SerialName("beanie")
    BEANIE("Beanie"),

    @SerialName("flower")
    FLOWER("Flower"),

    @SerialName("headphones")
    HEADPHONES("Phones"),

    @SerialName("cap")
    CAP("Cap"),

    @SerialName("beret")
    BERET("Beret"),

    @SerialName("halo")
    HALO("Halo"),

    @SerialName("bow")
    BOW("Bow"),

    @SerialName("wizard")
    WIZARD("Wizard"),
}

/** Eyewear anchored strictly to the eye line so it stacks cleanly with every [BeeHeadgear]. */
@Serializable
enum class BeeEyewear(val label: String) {
    @SerialName("none")
    NONE("None"),

    @SerialName("round")
    ROUND("Round"),

    @SerialName("square")
    SQUARE("Square"),

    @SerialName("shades")
    SHADES("Shades"),

    @SerialName("freckles")
    FRECKLES("Freckles"),
}

/** Subtle background pattern drawn inside the hexagon frame. */
@Serializable
enum class BeePattern(val label: String) {
    @SerialName("clean")
    CLEAN("Clean"),

    @SerialName("honeycomb")
    HONEYCOMB("Honeycomb"),

    @SerialName("dots")
    DOTS("Dots"),

    @SerialName("rays")
    RAYS("Rays"),
}

/**
 * Composable profile avatar configuration. Every field is independent and compatible with every
 * other trait via per-body anchor coordinates.
 */
@Serializable
data class BeeAvatar(
    val body: BeeBody = BeeBody.PLUSH,
    val stripes: BeeStripes = BeeStripes.CLASSIC,
    val coat: Int = 0,
    val accent: Int = 0,
    val wings: BeeWings = BeeWings.CLASSIC,
    val wingTint: Int = 0,
    val eyes: BeeEyes = BeeEyes.SPARKLE,
    val mouth: BeeMouth = BeeMouth.SMILE,
    val headgear: BeeHeadgear = BeeHeadgear.ANTENNAE,
    val eyewear: BeeEyewear = BeeEyewear.NONE,
    val backdrop: Int = 0,
    val pattern: BeePattern = BeePattern.CLEAN,
) {
    /** Clamps palette indices into valid ranges so untrusted JSON cannot crash rendering. */
    fun sanitized(): BeeAvatar = copy(
        coat = coat.coerceIn(0, COAT_COUNT - 1),
        accent = accent.coerceIn(0, ACCENT_COUNT - 1),
        wingTint = wingTint.coerceIn(0, WING_TINT_COUNT - 1),
        backdrop = backdrop.coerceIn(0, BACKDROP_COUNT - 1),
    )

    companion object {
        const val BACKDROP_COUNT = 10
        const val COAT_COUNT = 8
        const val ACCENT_COUNT = 8
        const val WING_TINT_COUNT = 4

        /** Hue family for each light/pastel backdrop index to keep outlines and coats high-contrast. */
        val BACKDROP_HUE_GROUPS: List<String> = listOf(
            "yellow", // 0 Honey Soft
            "neutral", // 1 Warm Wax
            "orange", // 2 Apricot
            "green", // 3 Sage Mist
            "blue", // 4 Sky Wash
            "coral", // 5 Blush Clay
            "purple", // 6 Lilac
            "green", // 7 Mint
            "blue", // 8 Periwinkle
            "yellow", // 9 Butter
        )

        /** Hue family for each bee coat index. */
        val COAT_HUE_GROUPS: List<String> = listOf(
            "yellow", // 0 Hive Honey
            "yellow", // 1 Sunbeam
            "orange", // 2 Amber
            "coral", // 3 Peach
            "neutral", // 4 Cream
            "green", // 5 Sage
            "blue", // 6 Sky
            "purple", // 7 Lavender
        )

        /** Deterministically generates a high-contrast bee avatar from the characters of [name]. */
        fun fromName(name: String): BeeAvatar {
            val prng = Mulberry32(fnv1a32(name))
            return generate(prng)
        }

        /** Generates a random high-contrast bee avatar using [seed]. */
        fun random(seed: Int): BeeAvatar = generate(Mulberry32(seed.toUInt()))

        private fun generate(prng: Mulberry32): BeeAvatar {
            val backdrop = prng.nextInt(BACKDROP_COUNT)
            val bgGroup = BACKDROP_HUE_GROUPS[backdrop]
            val contrastingCoats = (0 until COAT_COUNT).filter { COAT_HUE_GROUPS[it] != bgGroup }
            val warmCoats = contrastingCoats.filter { it <= 2 }
            val coatPool = if (warmCoats.isNotEmpty() && prng.nextFloat() < 0.35f) warmCoats else contrastingCoats
            val coat = coatPool[prng.nextInt(coatPool.size)]

            val body = BeeBody.entries[prng.nextInt(BeeBody.entries.size)]
            val stripes = BeeStripes.entries[prng.nextInt(BeeStripes.entries.size)]
            val accent = prng.nextInt(ACCENT_COUNT)
            val wings = BeeWings.entries[prng.nextInt(BeeWings.entries.size)]
            val wingTint = prng.nextInt(WING_TINT_COUNT)
            val eyes = BeeEyes.entries[prng.nextInt(BeeEyes.entries.size)]
            val mouth = BeeMouth.entries[prng.nextInt(BeeMouth.entries.size)]
            val headgear = BeeHeadgear.entries[prng.nextInt(BeeHeadgear.entries.size)]
            val eyewear = if (prng.nextFloat() < 0.55f) {
                BeeEyewear.NONE
            } else {
                BeeEyewear.entries[1 + prng.nextInt(BeeEyewear.entries.size - 1)]
            }
            val pattern = BeePattern.entries[prng.nextInt(BeePattern.entries.size)]

            return BeeAvatar(
                body = body,
                stripes = stripes,
                coat = coat,
                accent = accent,
                wings = wings,
                wingTint = wingTint,
                eyes = eyes,
                mouth = mouth,
                headgear = headgear,
                eyewear = eyewear,
                backdrop = backdrop,
                pattern = pattern,
            )
        }

        private fun fnv1a32(raw: String): UInt {
            val normalized = raw.trim().lowercase().ifEmpty { "guest" }
            var hash = 2166136261u
            for (byte in normalized.encodeToByteArray()) {
                hash = hash xor (byte.toInt() and 0xFF).toUInt()
                hash *= 16777619u
            }
            return hash
        }

        private class Mulberry32(private var state: UInt) {
            fun nextFloat(): Float {
                state += 0x6D2B79F5u
                var t = state
                t = (t xor (t shr 15)) * (t or 1u)
                t = t xor (t + ((t xor (t shr 7)) * (t or 61u)))
                val out = t xor (t shr 14)
                return out.toDouble().div(4294967296.0).toFloat()
            }

            fun nextInt(bound: Int): Int = (nextFloat() * bound).toInt().coerceIn(0, bound - 1)
        }
    }
}
