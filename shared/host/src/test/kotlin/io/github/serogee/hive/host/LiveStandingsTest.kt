package io.github.serogee.hive.host

import io.github.serogee.hive.core.api.Account
import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.JoinRoomRequest
import io.github.serogee.hive.core.api.PlayerCommand
import io.github.serogee.hive.core.api.SubmitAnswerRequest
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.ChoiceId
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.RevealPolicy
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.sample.SampleStacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class LiveStandingsTest {
    private val hostAccount = Account(AccountId("account-host"), "Host")
    private val q1 = QuestionId("nf-q1")
    private val q2 = QuestionId("nf-q2")
    private val rightQ1 = Answer.SelectedChoice(ChoiceId("nf-q1-c3"))
    private val wrongQ1 = Answer.SelectedChoice(ChoiceId("nf-q1-c1"))
    private val rightQ2 = Answer.TrueFalse(true)
    private val wrongQ2 = Answer.TrueFalse(false)

    @Test
    fun discussionStandingsComputeRanksDeltasAndGateByRevealPolicy() = runTest {
        val service = RoomService(InMemoryRoomStore(), clock = { 5_000L }, requireAccountToHost = true)
        val host = service.createRoom(
            hostAccount,
            CreateRoomRequest(
                stack = SampleStacks.networkingFundamentals,
                mode = RoomMode.DISCUSSION,
                revealPolicy = RevealPolicy.AFTER_EACH_QUESTION,
                showLeaderboardBetweenQuestions = true,
            ),
        )
        val ada = service.join(host.room.id, null, JoinRoomRequest("Ada", asGuest = true), null)
        val lin = service.join(host.room.id, null, JoinRoomRequest("Lin", asGuest = true), null)

        // Open Q1: standings stay hidden while question accepts answers.
        val openHost = service.command(host.room.id, hostAccount, null, HostCommand.Start)
        val openPlayer = service.state(host.room.id, null, ada.participantToken)
        assertTrue(openHost.live!!.standings.isEmpty())
        assertTrue(openPlayer.live!!.standings.isEmpty())

        service.submitAnswer(host.room.id, null, ada.participantToken, SubmitAnswerRequest(q1, wrongQ1, "ada-1"))
        service.submitAnswer(host.room.id, null, lin.participantToken, SubmitAnswerRequest(q1, rightQ1, "lin-1"))

        // Close Q1: both Host and Player see standings. Lin is #1, Ada is #2.
        val closedQ1Host = service.command(host.room.id, hostAccount, null, HostCommand.CloseQuestion)
        val closedQ1Player = service.state(host.room.id, null, ada.participantToken)
        assertEquals(2, closedQ1Host.live!!.standings.size)
        assertEquals(closedQ1Host.live!!.standings, closedQ1Player.live!!.standings)
        assertEquals("Lin", closedQ1Host.live!!.standings[0].displayName)
        assertEquals(1, closedQ1Host.live!!.standings[0].rank)
        assertNull(closedQ1Host.live!!.standings[0].previousRank)
        assertEquals(20, closedQ1Host.live!!.standings[0].lastPointsTenths)
        assertEquals("Ada", closedQ1Host.live!!.standings[1].displayName)
        assertEquals(2, closedQ1Host.live!!.standings[1].rank)
        assertEquals(0, closedQ1Host.live!!.standings[1].lastPointsTenths)

        // Move to Q2: Ada answers right, Lin answers wrong.
        service.command(host.room.id, hostAccount, null, HostCommand.NextQuestion)
        service.submitAnswer(host.room.id, null, ada.participantToken, SubmitAnswerRequest(q2, rightQ2, "ada-2"))
        service.submitAnswer(host.room.id, null, lin.participantToken, SubmitAnswerRequest(q2, wrongQ2, "lin-2"))
        val closedQ2 = service.command(host.room.id, hostAccount, null, HostCommand.CloseQuestion)
        val byName = closedQ2.live!!.standings.associateBy { it.displayName }
        assertEquals(2, byName.getValue("Ada").previousRank)
        assertEquals(1, byName.getValue("Lin").previousRank)
        assertTrue(byName.getValue("Ada").lastPointsTenths > 0)
        assertEquals(0, byName.getValue("Lin").lastPointsTenths)
        assertEquals(2, byName.getValue("Ada").answeredCount)
        assertEquals(1, byName.getValue("Ada").correctCount)
    }

    @Test
    fun discussionPlayersNeverSeeStandingsWhenRevealAtEndOrDisabled() = runTest {
        val service = RoomService(InMemoryRoomStore(), clock = { 5_000L }, requireAccountToHost = true)

        // RevealPolicy.AT_END with showLeaderboardBetweenQuestions = true -> Players must NOT see standings.
        val atEndRoom = service.createRoom(
            hostAccount,
            CreateRoomRequest(
                stack = SampleStacks.networkingFundamentals,
                mode = RoomMode.DISCUSSION,
                revealPolicy = RevealPolicy.AT_END,
                showLeaderboardBetweenQuestions = true,
            ),
        )
        val playerA = service.join(atEndRoom.room.id, null, JoinRoomRequest("Ada", asGuest = true), null)
        service.command(atEndRoom.room.id, hostAccount, null, HostCommand.Start)
        service.submitAnswer(atEndRoom.room.id, null, playerA.participantToken, SubmitAnswerRequest(q1, rightQ1, "a-1"))
        val hostAtEnd = service.command(atEndRoom.room.id, hostAccount, null, HostCommand.CloseQuestion)
        val playerAtEnd = service.state(atEndRoom.room.id, null, playerA.participantToken)
        assertEquals(1, hostAtEnd.live!!.standings.size)
        assertTrue(playerAtEnd.live!!.standings.isEmpty())

        // RevealPolicy.AFTER_EACH_QUESTION with showLeaderboardBetweenQuestions = false -> Players must NOT see standings.
        val disabledRoom = service.createRoom(
            hostAccount,
            CreateRoomRequest(
                stack = SampleStacks.networkingFundamentals,
                mode = RoomMode.DISCUSSION,
                revealPolicy = RevealPolicy.AFTER_EACH_QUESTION,
                showLeaderboardBetweenQuestions = false,
            ),
        )
        val playerB = service.join(disabledRoom.room.id, null, JoinRoomRequest("Lin", asGuest = true), null)
        service.command(disabledRoom.room.id, hostAccount, null, HostCommand.Start)
        service.submitAnswer(disabledRoom.room.id, null, playerB.participantToken, SubmitAnswerRequest(q1, rightQ1, "b-1"))
        val hostDisabled = service.command(disabledRoom.room.id, hostAccount, null, HostCommand.CloseQuestion)
        val playerDisabled = service.state(disabledRoom.room.id, null, playerB.participantToken)
        assertEquals(1, hostDisabled.live!!.standings.size)
        assertTrue(playerDisabled.live!!.standings.isEmpty())
    }

    @Test
    fun asyncHostProgressIncludesLiveScoresAndRanks() = runTest {
        val service = RoomService(InMemoryRoomStore(), clock = { 5_000L }, requireAccountToHost = true)
        val host = service.createRoom(
            hostAccount,
            CreateRoomRequest(
                stack = SampleStacks.networkingFundamentals,
                mode = RoomMode.ASYNCHRONOUS,
            ),
        )
        val ada = service.join(host.room.id, null, JoinRoomRequest("Ada", asGuest = true), null)
        val lin = service.join(host.room.id, null, JoinRoomRequest("Lin", asGuest = true), null)
        service.command(host.room.id, hostAccount, null, HostCommand.Start)

        service.attempt(host.room.id, null, ada.participantToken, PlayerCommand.StartAttempt)
        service.attempt(host.room.id, null, lin.participantToken, PlayerCommand.StartAttempt)
        service.submitAnswer(host.room.id, null, ada.participantToken, SubmitAnswerRequest(q1, rightQ1, "ada-async-1"))
        service.submitAnswer(host.room.id, null, lin.participantToken, SubmitAnswerRequest(q1, wrongQ1, "lin-async-1"))

        val hostState = service.state(host.room.id, hostAccount, null)
        val playerState = service.state(host.room.id, null, ada.participantToken)
        assertTrue(playerState.progress.isEmpty())

        val byName = hostState.progress.associateBy { it.displayName }
        assertEquals(1, byName.getValue("Ada").rank)
        assertEquals(1, byName.getValue("Ada").correctCount)
        assertEquals(2, byName.getValue("Ada").score)
        assertEquals(20, byName.getValue("Ada").totalTenths)
        assertEquals(2, byName.getValue("Lin").rank)
        assertEquals(0, byName.getValue("Lin").correctCount)
        assertEquals(0, byName.getValue("Lin").score)
    }
}
