package io.github.serogee.hive.host

import io.github.serogee.hive.core.api.Account
import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.HiveJson
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.JoinRoomRequest
import io.github.serogee.hive.core.api.Membership
import io.github.serogee.hive.core.api.PlayerCommand
import io.github.serogee.hive.core.api.PlayerQuestion
import io.github.serogee.hive.core.api.SubmitAnswerRequest
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.Choice
import io.github.serogee.hive.core.model.ChoiceId
import io.github.serogee.hive.core.model.Question
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.StackId
import io.github.serogee.hive.core.model.StackSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class SessionShuffleTest {
    private val sam = Account(AccountId("account-sam"), "Sam Cruz")

    /** Ten multiple-choice questions with five choices each, then two true or false questions. */
    private val stack = StackSnapshot(
        id = StackId("shuffle-stack"),
        title = "Shuffle stack",
        questions = (1..10).map { number ->
            Question.MultipleChoice(
                id = QuestionId("mc-$number"),
                prompt = "Question $number",
                choices = (1..5).map { Choice(ChoiceId("mc-$number-c$it"), "Choice $it") },
                correctChoiceId = ChoiceId("mc-$number-c1"),
            )
        } + listOf(
            Question.TrueFalse(QuestionId("tf-1"), "True or false 1", answer = true),
            Question.TrueFalse(QuestionId("tf-2"), "True or false 2", answer = false),
        ),
    )

    private fun TestScope.service(store: RoomStore = InMemoryRoomStore()) = RoomService(
        store = store,
        clock = { testScheduler.currentTime },
        requireAccountToHost = true,
        timers = backgroundScope,
    )

    private suspend fun RoomService.room(mode: RoomMode, questions: Boolean = true, choices: Boolean = false) =
        createRoom(sam, CreateRoomRequest(stack, mode, shuffleQuestions = questions, shuffleChoices = choices))

    private suspend fun RoomService.join(host: Membership, name: String) =
        join(host.room.id, null, JoinRoomRequest(name, asGuest = true), null)

    private suspend fun RoomService.current(host: Membership, player: Membership) =
        state(host.room.id, null, player.participantToken).live?.question

    /** Every question of an Asynchronous attempt, in the order that [player] gets them. */
    private suspend fun RoomService.attemptOrder(host: Membership, player: Membership): List<QuestionId> {
        val order = mutableListOf<QuestionId>()
        var state = attempt(host.room.id, null, player.participantToken, PlayerCommand.StartAttempt)
        while (state.live != null) {
            order += state.live!!.question.id
            state = attempt(host.room.id, null, player.participantToken, PlayerCommand.NextQuestion)
        }
        return order
    }

    @Test
    fun discussionPlayersGetTheSameQuestionAtTheSameTime() = runTest {
        val service = service()
        val host = service.room(RoomMode.DISCUSSION)
        val jamie = service.join(host, "Jamie")
        val riley = service.join(host, "Riley")
        service.command(host.room.id, sam, null, HostCommand.Start)

        val order = mutableListOf<QuestionId>()
        repeat(stack.questions.size) { position ->
            if (position > 0) {
                service.command(host.room.id, sam, null, HostCommand.CloseQuestion)
                service.command(host.room.id, sam, null, HostCommand.NextQuestion)
            }
            val forJamie = service.current(host, jamie)!!
            assertEquals(forJamie.id, service.current(host, riley)!!.id)
            assertEquals(forJamie.id, service.current(host, host)!!.id)
            assertEquals(position + 1, forJamie.number)
            order += forJamie.id
        }

        assertEquals(stack.questions.map { it.id }.toSet(), order.toSet())
        assertEquals(stack.questions.size, order.size)
        assertNotEquals(stack.questions.map { it.id }, order)
    }

    @Test
    fun discussionUsesOneOrderFromTheRoomId() = runTest {
        val store = InMemoryRoomStore()
        val service = service(store)
        val host = service.room(RoomMode.DISCUSSION)
        val jamie = service.join(host, "Jamie")
        service.command(host.room.id, sam, null, HostCommand.Start)
        val first = service.current(host, jamie)

        assertEquals(first, service(store).current(host, jamie))
    }

    @Test
    fun asynchronousPlayersGetTheirOwnOrder() = runTest {
        val service = service()
        val host = service.room(RoomMode.ASYNCHRONOUS)
        service.command(host.room.id, sam, null, HostCommand.Start)

        val orders = listOf("Jamie", "Riley", "Kai", "Noor").map { service.attemptOrder(host, service.join(host, it)) }

        orders.forEach { assertEquals(stack.questions.map { question -> question.id.value }.sorted(), it.map { id -> id.value }.sorted()) }
        assertTrue(orders.toSet().size > 1, "Every Player got the same order")
    }

    @Test
    fun anAsynchronousOrderSurvivesRejoinAndRestart() = runTest {
        val store = InMemoryRoomStore()
        val service = service(store)
        val host = service.room(RoomMode.ASYNCHRONOUS)
        service.command(host.room.id, sam, null, HostCommand.Start)
        val jamie = service.join(host, "Jamie")
        service.attempt(host.room.id, null, jamie.participantToken, PlayerCommand.StartAttempt)
        val third = (1..2).map { service.attempt(host.room.id, null, jamie.participantToken, PlayerCommand.NextQuestion) }.last().live!!.question

        service.leave(host.room.id, null, jamie.participantToken)
        service.join(host.room.id, null, JoinRoomRequest("Jamie", asGuest = true), jamie.participantToken)
        assertEquals(third, service.current(host, jamie))

        val restarted = service(store)
        assertEquals(third, restarted.current(host, jamie))
        assertEquals(3, third.number)
    }

    @Test
    fun answersCountByIdInAShuffledOrder() = runTest {
        val service = service()
        val host = service.room(RoomMode.ASYNCHRONOUS, choices = true)
        service.command(host.room.id, sam, null, HostCommand.Start)
        val jamie = service.join(host, "Jamie")

        var state = service.attempt(host.room.id, null, jamie.participantToken, PlayerCommand.StartAttempt)
        while (state.live != null) {
            val question = state.live!!.question
            val answer = when (question) {
                is PlayerQuestion.MultipleChoice -> Answer.SelectedChoice(ChoiceId("${question.id.value}-c1"))
                is PlayerQuestion.TrueFalse -> Answer.TrueFalse(question.id.value == "tf-1")
                is PlayerQuestion.Identification -> Answer.Text("")
            }
            service.submitAnswer(host.room.id, null, jamie.participantToken, SubmitAnswerRequest(question.id, answer, question.id.value))
            state = service.attempt(host.room.id, null, jamie.participantToken, PlayerCommand.NextQuestion)
        }
        service.command(host.room.id, sam, null, HostCommand.EndRoom)

        val results = service.results(host.room.id, null, jamie.participantToken)
        assertEquals(stack.questions.size, results.leaderboard.single().score)
        // Results keep the order of the stack.
        assertEquals(stack.questions.map { it.id }, results.questions.map { it.questionId })
        assertEquals((1..stack.questions.size).toList(), results.questions.map { it.number })
        assertEquals(stack.questions.map { it.id }, results.yourAnswers.map { it.questionId })
    }

    @Test
    fun eachPlayerGetsTheChoicesInTheirOwnOrder() = runTest {
        val service = service()
        val host = service.room(RoomMode.DISCUSSION, questions = false, choices = true)
        val players = listOf("Jamie", "Riley", "Kai", "Noor").map { service.join(host, it) }
        service.command(host.room.id, sam, null, HostCommand.Start)

        val original = (stack.questions.first() as Question.MultipleChoice).choices
        val seen = players.map { assertIs<PlayerQuestion.MultipleChoice>(service.current(host, it)).choices }
        seen.forEach { assertEquals(original.toSet(), it.toSet()) }
        assertTrue(seen.toSet().size > 1, "Every Player got the same choice order")
        assertEquals(seen.first(), assertIs<PlayerQuestion.MultipleChoice>(service.current(host, players.first())).choices)
        // The Host sees the choices as the stack has them.
        assertEquals(original, assertIs<PlayerQuestion.MultipleChoice>(service.current(host, host)).choices)
    }

    @Test
    fun trueOrFalseQuestionsAreNeverReordered() = runTest {
        val service = service()
        val host = service.room(RoomMode.DISCUSSION, questions = false, choices = true)
        val jamie = service.join(host, "Jamie")
        service.command(host.room.id, sam, null, HostCommand.Start)
        repeat(10) {
            service.command(host.room.id, sam, null, HostCommand.CloseQuestion)
            service.command(host.room.id, sam, null, HostCommand.NextQuestion)
        }

        val question = assertIs<PlayerQuestion.TrueFalse>(service.current(host, jamie))
        assertEquals(QuestionId("tf-1"), question.id)
        assertEquals(11, question.number)
    }

    @Test
    fun choicesKeepTheirOrderWithoutTheSetting() = runTest {
        val service = service()
        val host = service.room(RoomMode.DISCUSSION, questions = false, choices = false)
        val jamie = service.join(host, "Jamie")
        service.command(host.room.id, sam, null, HostCommand.Start)

        val question = assertIs<PlayerQuestion.MultipleChoice>(service.current(host, jamie))
        assertEquals(QuestionId("mc-1"), question.id)
        assertEquals((stack.questions.first() as Question.MultipleChoice).choices, question.choices)
    }

    @Test
    fun settingsWithoutTheShuffleFieldsKeepThem() = runTest {
        val service = service()
        val host = service.room(RoomMode.DISCUSSION, questions = true, choices = true)
        // A 0.1.3 Host app sends the settings without the shuffle fields.
        val old = """{"type":"update_settings","title":"Friday quiz","admission":"everyone","speedScoring":false,"timeTiebreak":true}"""
        val command = HiveJson.decodeFromString(HostCommand.serializer(), old)
        assertNull((command as HostCommand.UpdateSettings).shuffleQuestions)

        val state = service.command(host.room.id, sam, null, command)

        assertEquals("Friday quiz", state.room.title)
        assertTrue(state.room.shuffleQuestions)
        assertTrue(state.room.shuffleChoices)
    }

    @Test
    fun theHostCanChangeTheShuffleInTheLobby() = runTest {
        val service = service()
        val host = service.room(RoomMode.DISCUSSION, questions = false, choices = false)
        val settings = HostCommand.UpdateSettings(
            title = "Shuffle stack",
            admission = AdmissionPolicy.EVERYONE,
            speedScoring = false,
            timeTiebreak = true,
            shuffleQuestions = true,
            shuffleChoices = true,
        )

        val state = service.command(host.room.id, sam, null, settings)
        assertTrue(state.room.shuffleQuestions)
        assertTrue(state.room.shuffleChoices)
        assertTrue(service.lookup(host.room.code).shuffleQuestions)

        service.command(host.room.id, sam, null, HostCommand.Start)
        val late = runCatching { service.command(host.room.id, sam, null, settings.copy(shuffleQuestions = false)) }
        assertIs<HiveException>(late.exceptionOrNull())
        assertTrue(service.lookup(host.room.code).shuffleQuestions)
    }
}
