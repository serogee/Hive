package io.github.serogee.hive.core.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SessionOrderTest {
    @Test
    fun theSameSeedGivesTheSameOrder() {
        val seed = SessionOrder.seed("room-1", "player-1")
        assertEquals(SessionOrder.permutation(20, seed), SessionOrder.permutation(20, seed))
        assertEquals(seed, SessionOrder.seed("room-1", "player-1"))
    }

    @Test
    fun everyIndexAppearsExactlyOnce() {
        for (size in 0..40) {
            for (seed in listOf(0L, 1L, -1L, Long.MAX_VALUE, SessionOrder.seed("room", size.toString()))) {
                val order = SessionOrder.permutation(size, seed)
                assertEquals((0 until size).toList(), order.sorted(), "size $size, seed $seed")
            }
        }
    }

    @Test
    fun differentSeedsGiveDifferentOrders() {
        val orders = (1..20).map { SessionOrder.permutation(10, SessionOrder.seed("room-1", "player-$it")) }.toSet()
        assertTrue(orders.size > 15, "Only ${orders.size} different orders for 20 Players")
    }

    @Test
    fun theSeedKeepsItsPartsApart() {
        assertNotEquals(SessionOrder.seed("ab", "c"), SessionOrder.seed("a", "bc"))
        assertNotEquals(SessionOrder.seed("room"), SessionOrder.seed("room", ""))
    }

    /** These values must never change, or a session in progress would change its order after an update. */
    @Test
    fun theOrderIsStableAcrossVersions() {
        assertEquals(listOf(2, 1, 3, 4, 0), SessionOrder.permutation(5, SessionOrder.seed("room-1")))
    }

    @Test
    fun shuffleUsesThePermutation() {
        val seed = SessionOrder.seed("room-1")
        val items = listOf("a", "b", "c", "d", "e")
        assertEquals(SessionOrder.permutation(5, seed).map { items[it] }, SessionOrder.shuffle(items, seed))
    }
}
