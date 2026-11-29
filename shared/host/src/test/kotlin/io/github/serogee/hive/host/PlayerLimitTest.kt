package io.github.serogee.hive.host

import io.github.serogee.hive.core.api.Account
import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.ErrorCode
import io.github.serogee.hive.core.api.HiveJson
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.JoinRoomRequest
import io.github.serogee.hive.core.api.Membership
import io.github.serogee.hive.core.engine.PlayerLimit
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.sample.SampleStacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class PlayerLimitTest {
    private val sam = Account(AccountId("account-sam"), "Sam Cruz")
    private val jamie = Account(AccountId("account-jamie"), "Jamie Lee")

    private fun TestScope.service() = RoomService(
        store = InMemoryRoomStore(),
        clock = { testScheduler.currentTime },
        requireAccountToHost = true,
        timers = backgroundScope,
    )

    private suspend fun RoomService.room(maxPlayers: Int?, mode: RoomMode = RoomMode.DISCUSSION) =
        createRoom(sam, CreateRoomRequest(SampleStacks.networkingFundamentals, mode, maxPlayers = maxPlayers))

    private suspend fun RoomService.guest(host: Membership, name: String, token: String? = null) =
        join(host.room.id, null, JoinRoomRequest(name, asGuest = true), token)

    private fun settings(maxPlayers: Int? = null, clear: Boolean = false) = HostCommand.UpdateSettings(
        title = "Networking Fundamentals",
        admission = AdmissionPolicy.EVERYONE,
        speedScoring = false,
        timeTiebreak = true,
        maxPlayers = maxPlayers,
        clearMaxPlayers = clear,
    )

    @Test
    fun aFullSessionRefusesANewPlayer() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 2)
        service.guest(host, "Jamie")
        service.guest(host, "Riley")

        val refused = assertFailsWith<HiveException> { service.guest(host, "Kai") }

        assertEquals(ErrorCode.FORBIDDEN, refused.code)
        assertEquals("This session is full (2 Players). Ask the Host to raise the limit.", refused.message)
        assertTrue(PlayerLimit.isFullMessage(refused.message))
        assertEquals(2, service.lookup(host.room.code).maxPlayers)
    }

    @Test
    fun theHostDoesNotCount() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 2)

        service.guest(host, "Jamie")
        service.guest(host, "Riley")

        assertEquals(3, service.state(host.room.id, sam, null).participants.size)
    }

    @Test
    fun twoJoinsForTheLastPlaceAdmitOnlyOne() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 3)
        service.guest(host, "Jamie")
        service.guest(host, "Riley")

        // Joins on several threads at once, as on the server.
        val results = (1..8).map { async(Dispatchers.Default) { runCatching { service.guest(host, "Late $it") } } }.awaitAll()

        assertEquals(1, results.count { it.isSuccess })
        results.filter { it.isFailure }.forEach { assertEquals(ErrorCode.FORBIDDEN, (it.exceptionOrNull() as HiveException).code) }
        assertEquals(3, service.state(host.room.id, sam, null).participants.count { !it.left } - 1)
    }

    @Test
    fun aRejoinWithItsTokenWorksWhenFull() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 2)
        val first = service.guest(host, "Jamie")
        service.guest(host, "Riley")

        // The same device asks again, for example after a lost response.
        assertEquals(first.participant.id, service.guest(host, "Jamie", first.participantToken).participant.id)

        service.leave(host.room.id, null, first.participantToken)
        service.guest(host, "Kai")
        // Jamie left, and Kai took the place. Jamie can still come back with the token.
        assertEquals(first.participant.id, service.guest(host, "Jamie", first.participantToken).participant.id)
    }

    @Test
    fun anAccountThatWasInTheSessionComesBackWhenFull() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 2)
        val first = service.join(host.room.id, jamie, JoinRoomRequest(asGuest = false), null)
        service.guest(host, "Riley")

        val again = service.join(host.room.id, jamie, JoinRoomRequest(asGuest = false), null)

        assertEquals(first.participant.id, again.participant.id)
    }

    @Test
    fun leavingFreesAPlace() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 2)
        val first = service.guest(host, "Jamie")
        service.guest(host, "Riley")
        assertFailsWith<HiveException> { service.guest(host, "Kai") }

        service.leave(host.room.id, null, first.participantToken)

        assertEquals("Kai", service.guest(host, "Kai").participant.displayName)
    }

    @Test
    fun theLimitCannotGoBelowThePlayersInTheSession() = runTest {
        val service = service()
        val host = service.room(maxPlayers = null)
        repeat(3) { service.guest(host, "Player $it") }

        val refused = assertFailsWith<HiveException> { service.command(host.room.id, sam, null, settings(maxPlayers = 2)) }
        assertEquals(ErrorCode.INVALID_REQUEST, refused.code)

        assertEquals(3, service.command(host.room.id, sam, null, settings(maxPlayers = 3)).room.maxPlayers)
    }

    @Test
    fun theLimitMustBeBetweenTwoAndFiveHundred() = runTest {
        val service = service()
        listOf(0, 1, 501).forEach { limit ->
            assertEquals(ErrorCode.INVALID_REQUEST, assertFailsWith<HiveException> { service.room(maxPlayers = limit) }.code)
        }
        val host = service.room(maxPlayers = 500)
        assertEquals(500, host.room.maxPlayers)
        assertFailsWith<HiveException> { service.command(host.room.id, sam, null, settings(maxPlayers = 1)) }
    }

    @Test
    fun noLimitAdmitsEveryone() = runTest {
        val service = service()
        val host = service.room(maxPlayers = null)

        repeat(30) { service.guest(host, "Player $it") }

        assertNull(service.lookup(host.room.code).maxPlayers)
    }

    @Test
    fun theHostCanRaiseOrRemoveTheLimit() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 2)
        repeat(2) { service.guest(host, "Player $it") }

        // Settings without a limit keep it, as a 0.1.3 Host app sends them.
        val old = """{"type":"update_settings","title":"Quiz","admission":"everyone","speedScoring":false,"timeTiebreak":true}"""
        val kept = service.command(host.room.id, sam, null, HiveJson.decodeFromString(HostCommand.serializer(), old))
        assertEquals(2, kept.room.maxPlayers)

        assertEquals(4, service.command(host.room.id, sam, null, settings(maxPlayers = 4)).room.maxPlayers)
        service.guest(host, "Player 3")
        assertNull(service.command(host.room.id, sam, null, settings(clear = true)).room.maxPlayers)
        repeat(5) { service.guest(host, "More $it") }
    }

    @Test
    fun anAsynchronousSessionKeepsTheLimitAfterItOpens() = runTest {
        val service = service()
        val host = service.room(maxPlayers = 2, mode = RoomMode.ASYNCHRONOUS)
        service.command(host.room.id, sam, null, HostCommand.Start)
        service.guest(host, "Jamie")
        service.guest(host, "Riley")

        assertEquals(ErrorCode.FORBIDDEN, assertFailsWith<HiveException> { service.guest(host, "Kai") }.code)
    }
}
