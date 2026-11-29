package io.github.serogee.hive.core.engine

/**
 * Repeatable shuffles for hosted sessions.
 *
 * The order comes only from a seed, such as the room ID, so every server and phone finds the same
 * order again after a reconnect or a restart. Nothing random is stored. The hash and the generator
 * are written here, so that a library update can never change an order in the middle of a session.
 */
object SessionOrder {
    /** A seed from [parts], such as a room ID and a participant ID. Equal parts always give the same seed. */
    fun seed(vararg parts: String): Long {
        var hash = FNV_OFFSET
        parts.forEachIndexed { index, part ->
            // A separator keeps ("ab", "c") and ("a", "bc") apart.
            if (index > 0) hash = (hash xor 0x1F) * FNV_PRIME
            part.encodeToByteArray().forEach { byte -> hash = (hash xor (byte.toLong() and 0xFF)) * FNV_PRIME }
        }
        return hash
    }

    /** The numbers 0 until [size] in an order that depends only on [seed]. Each number appears once. */
    fun permutation(size: Int, seed: Long): List<Int> {
        require(size >= 0) { "The size cannot be negative." }
        val order = MutableList(size) { it }
        var state = seed
        for (last in size - 1 downTo 1) {
            state += GOLDEN_GAMMA
            val pick = ((mix(state) ushr 1) % (last + 1)).toInt()
            val kept = order[last]
            order[last] = order[pick]
            order[pick] = kept
        }
        return order
    }

    /** [items] in the order of [permutation] for [seed]. */
    fun <T> shuffle(items: List<T>, seed: Long): List<T> = permutation(items.size, seed).map { items[it] }

    /** The SplitMix64 output function. */
    private fun mix(value: Long): Long {
        var z = value
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    private const val FNV_OFFSET = -0x340d631b7bdddcdbL
    private const val FNV_PRIME = 0x100000001b3L
    private const val GOLDEN_GAMMA = -0x61c8864680b583ebL
}
