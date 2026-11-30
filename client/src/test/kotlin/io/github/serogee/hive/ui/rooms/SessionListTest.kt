package io.github.serogee.hive.ui.rooms

import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.RoomStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionListTest {
    private fun room(
        id: String,
        title: String,
        status: RoomStatus,
        createdAt: Long?,
        online: Boolean,
    ) = RoomSummary(
        id = RoomId(id),
        code = id.uppercase().padEnd(6, 'X').take(6),
        title = title,
        hostName = "Host",
        mode = RoomMode.DISCUSSION,
        admission = AdmissionPolicy.EVERYONE,
        status = status,
        questionCount = 8,
        acceptsAccounts = online,
        createdAt = createdAt,
    )

    @Test
    fun `separates active and ended sessions sorted newest first`() {
        val localLobby = room("l1", "Local Lobby", RoomStatus.LOBBY, createdAt = 2_000L, online = false)
        val onlineLive = room("o1", "Online Live", RoomStatus.LIVE, createdAt = 3_000L, online = true)
        val localEnded = room("l2", "Local Ended", RoomStatus.ENDED, createdAt = 1_000L, online = false)
        val onlineEndedOld = room("o2", "Online Ended No Date", RoomStatus.ENDED, createdAt = null, online = true)
        val onlineEndedNew = room("o3", "Online Ended New", RoomStatus.ENDED, createdAt = 2_500L, online = true)

        val sections = organizeSessions(
            local = listOf(localEnded, localLobby),
            online = listOf(onlineEndedOld, onlineLive, onlineEndedNew),
            filter = SessionFilter.ALL,
        )

        assertEquals(listOf(RoomId("o1"), RoomId("l1")), sections.active.map { it.room.id })
        assertTrue(sections.active[0].isOnline)
        assertFalse(sections.active[1].isOnline)
        assertEquals(listOf(RoomId("o3"), RoomId("l2"), RoomId("o2")), sections.ended.map { it.room.id })
    }

    @Test
    fun `filters online and local sessions independently`() {
        val localActive = room("l1", "Local Active", RoomStatus.LIVE, createdAt = 1_000L, online = false)
        val onlineEnded = room("o1", "Online Ended", RoomStatus.ENDED, createdAt = 2_000L, online = true)

        val onlineOnly = organizeSessions(listOf(localActive), listOf(onlineEnded), SessionFilter.ONLINE)
        assertTrue(onlineOnly.active.isEmpty())
        assertEquals(listOf(RoomId("o1")), onlineOnly.ended.map { it.room.id })

        val localOnly = organizeSessions(listOf(localActive), listOf(onlineEnded), SessionFilter.LOCAL)
        assertEquals(listOf(RoomId("l1")), localOnly.active.map { it.room.id })
        assertTrue(localOnly.ended.isEmpty())
    }

    @Test
    fun `deduplicates identical room ids preferring online entry`() {
        val localCopy = room("r1", "Shared Room", RoomStatus.LIVE, createdAt = 1_000L, online = false)
        val onlineCopy = room("r1", "Shared Room", RoomStatus.LIVE, createdAt = 1_000L, online = true)

        val sections = organizeSessions(listOf(localCopy), listOf(onlineCopy), SessionFilter.ALL)

        assertEquals(1, sections.active.size)
        assertTrue(sections.active.single().isOnline)
    }
}
