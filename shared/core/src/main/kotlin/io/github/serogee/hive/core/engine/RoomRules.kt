package io.github.serogee.hive.core.engine

import kotlin.random.Random

/** Supplies the current time, so that rules can be tested without waiting. */
fun interface Clock {
    fun nowMillis(): Long

    companion object {
        val System = Clock { java.lang.System.currentTimeMillis() }
    }
}

object DisplayNames {
    const val MAX_LENGTH = 30

    /** Trims and collapses spaces. Returns null when the result is empty or too long. */
    fun normalize(raw: String?): String? {
        val name = raw?.trim()?.replace(Regex("\\s+"), " ") ?: return null
        return name.takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH }
    }
}

/** How many Players a Host can allow in one session. */
object PlayerLimit {
    const val MIN = 2
    const val MAX = 500

    private const val FULL = "This session is full"

    /** The message when the session has [limit] Players. Hive 0.1.3 shows it as it is. */
    fun fullMessage(limit: Int) = "$FULL ($limit Players). Ask the Host to raise the limit."

    /** Whether a refused join says that the session is full. The error code is FORBIDDEN, which other refusals also use. */
    fun isFullMessage(message: String) = message.startsWith(FULL)
}

object RoomCodes {
    const val LENGTH = 6

    /** Letters and digits that are hard to confuse when read aloud or typed. */
    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun generate(random: Random): String =
        buildString { repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** Uppercases a typed code and removes spaces and dashes. */
    fun normalize(raw: String): String = raw.uppercase().filter { it.isLetterOrDigit() }
}
