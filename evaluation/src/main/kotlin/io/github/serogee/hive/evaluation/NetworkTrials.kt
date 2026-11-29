package io.github.serogee.hive.evaluation

import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.Membership
import io.github.serogee.hive.core.api.RoomEvent
import io.github.serogee.hive.core.api.SubmitAnswerRequest
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.Choice
import io.github.serogee.hive.core.model.ChoiceId
import io.github.serogee.hive.core.model.Question
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.StackId
import io.github.serogee.hive.core.model.StackSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/** A server to measure: the room server on a Host's phone, or the online server. */
data class Target(
    /** "phone host" or "Cloud Run", as the report names it. */
    val mode: String,
    val baseUrl: String,
    /** The signed-in Host's access token. Null for a phone, where anyone can host. */
    val token: String?,
)

/** One timed attempt. Attempt 0 is the warm-up, which the summary leaves out. */
data class Measurement(
    val mode: String,
    val test: String,
    val attempt: Int,
    val millis: Long?,
    val ok: Boolean,
    val error: String? = null,
    /** For question delivery: each Player's time, in Player order. */
    val playerMillis: List<Long?> = emptyList(),
) {
    val warmUp: Boolean get() = attempt == 0
}

/** One answer of the answer recording test, and what the session results say about it. */
data class AnswerRow(
    val mode: String,
    val number: Int,
    val player: Int,
    val question: Int,
    val sentChoice: String,
    val acknowledged: Boolean,
    val millis: Long?,
    val recordedChoice: String?,
    val expectedCorrect: Boolean,
    val recordedCorrect: Boolean?,
    val error: String? = null,
) {
    val recordedCorrectly: Boolean get() = acknowledged && recordedChoice == sentChoice && recordedCorrect == expectedCorrect
}

/**
 * The network tests against one [target]. Each test makes its own session, plays the Host and the
 * Players, and ends the session afterwards, also after an error. A failed attempt is recorded and
 * the next one runs.
 */
class NetworkTrials(
    private val target: Target,
    private val drop: ConnectionDrop,
    private val log: (String) -> Unit = ::println,
) {
    val measurements = mutableListOf<Measurement>()
    val answers = mutableListOf<AnswerRow>()

    private val host = HiveClient(target.baseUrl, target.token)
    private val opened = mutableListOf<Pair<RoomId, String>>()

    suspend fun runAll() {
        try {
            for ((name, test) in listOf<Pair<String, suspend () -> Unit>>(
                JOINS to ::joins,
                DELIVERY to ::delivery,
                RECORDING to ::recording,
                RECONNECTS to ::reconnects,
            )) {
                log("  ${target.mode}: $name")
                runCatching { test() }.onFailure { error ->
                    log("  ${target.mode}: $name stopped: ${error.describe()}")
                    measurements += Measurement(target.mode, name, -1, null, false, "test stopped: ${error.describe()}")
                }
            }
        } finally {
            endSessions()
            host.close()
        }
    }

    private fun stack(questions: Int) = StackSnapshot(
        id = StackId("evaluation-$questions"),
        title = "Evaluation",
        questions = (1..questions).map { number ->
            Question.MultipleChoice(
                QuestionId("q$number"),
                "Evaluation question $number",
                listOf(Choice(ChoiceId("q$number-a"), "Right"), Choice(ChoiceId("q$number-b"), "Wrong")),
                correctChoiceId = ChoiceId("q$number-a"),
            )
        },
    )

    private suspend fun session(title: String, questions: Int): Membership {
        val created = host.createRoom(
            CreateRoomRequest(
                stack(questions),
                RoomMode.DISCUSSION,
                title = title,
                hostDisplayName = if (target.token == null) "Evaluation Host" else null,
            ),
        )
        opened += created.room.id to created.participantToken
        return created
    }

    private suspend fun Membership.command(command: HostCommand) = host.command(room.id, participantToken, command)

    private fun elapsedMillis(start: Long) = (System.nanoTime() - start) / 1_000_000

    /** R1: 10 guest joins, timed from the request to the membership. */
    private suspend fun joins() {
        val lobby = session("Evaluation joins", 1)
        HiveClient(target.baseUrl).use { players ->
            for (attempt in 0..10) {
                val start = System.nanoTime()
                val result = runCatching { withTimeout(HiveClient.TIMEOUT_MILLIS) { players.join(lobby.room.id, "Join $attempt") } }
                measurements += Measurement(target.mode, JOINS, attempt, elapsedMillis(start), result.isSuccess, result.exceptionOrNull()?.describe())
            }
        }
    }

    /**
     * R2: in a Discussion session with five Players, the Host closes each question and opens the
     * next, 100 times. Each change is timed from sending Next until every Player has the event and
     * the state that shows the new question.
     */
    private suspend fun delivery() = coroutineScope {
        val quiz = session("Evaluation question delivery", 101)
        HiveClient(target.baseUrl).use { players ->
            val members = (1..PLAYERS).map { players.join(quiz.room.id, "Player $it") }
            val streams = members.map { EventStream.open(this, players, quiz.room.id, it.participantToken) }
            try {
                for (attempt in 0..100) {
                    val number = attempt + 1
                    if (attempt > 0) runCatching { quiz.command(HostCommand.CloseQuestion) }
                    val start = System.nanoTime()
                    val waits = members.indices.map { index ->
                        async {
                            runCatching {
                                withTimeout(HiveClient.TIMEOUT_MILLIS) {
                                    streams[index].await { event -> (event as? RoomEvent.QuestionOpened)?.takeIf { it.questionNumber == number } }
                                    val state = players.state(quiz.room.id, members[index].participantToken)
                                    if (state.live?.question?.number != number) throw TrialException("the state shows another question")
                                    elapsedMillis(start)
                                }
                            }
                        }
                    }
                    val sent = runCatching { quiz.command(if (attempt == 0) HostCommand.Start else HostCommand.NextQuestion) }
                    val times = waits.awaitAll()
                    val failure = sent.exceptionOrNull() ?: times.firstNotNullOfOrNull { it.exceptionOrNull() }
                    measurements += Measurement(
                        target.mode,
                        DELIVERY,
                        attempt,
                        if (failure == null) times.maxOf { it.getOrThrow() } else null,
                        failure == null,
                        failure?.describe(),
                        times.map { it.getOrNull() },
                    )
                }
            } finally {
                streams.forEach { it.drop() }
            }
        }
    }

    /** R3: five Players answer 20 questions, 100 answers, and the session results must hold each one. */
    private suspend fun recording() {
        val quiz = session("Evaluation answer recording", 20)
        HiveClient(target.baseUrl).use { players ->
            val members = (1..PLAYERS).map { players.join(quiz.room.id, "Answer Player $it") }
            val sent = mutableListOf<AnswerRow>()
            quiz.command(HostCommand.Start)
            for (question in 1..20) {
                members.forEachIndexed { index, member ->
                    val player = index + 1
                    val correct = (player + question) % 4 != 0
                    val choice = "q$question-${if (correct) "a" else "b"}"
                    val start = System.nanoTime()
                    val result = runCatching {
                        withTimeout(HiveClient.TIMEOUT_MILLIS) {
                            players.answer(
                                quiz.room.id,
                                member.participantToken,
                                SubmitAnswerRequest(QuestionId("q$question"), Answer.SelectedChoice(ChoiceId(choice)), "evaluation-p$player-q$question"),
                            )
                        }
                    }
                    sent += AnswerRow(
                        target.mode, sent.size + 1, player, question, choice, result.isSuccess,
                        elapsedMillis(start), null, correct, null, result.exceptionOrNull()?.describe(),
                    )
                }
                quiz.command(HostCommand.CloseQuestion)
                if (question < 20) quiz.command(HostCommand.NextQuestion)
            }
            quiz.command(HostCommand.EndRoom)
            val recorded = members.map { member ->
                players.results(quiz.room.id, member.participantToken).yourAnswers.associateBy { it.questionId.value }
            }
            answers += sent.map { row ->
                val stored = recorded[row.player - 1]["q${row.question}"]
                row.copy(
                    recordedChoice = (stored?.answer as? Answer.SelectedChoice)?.choiceId?.value,
                    recordedCorrect = stored?.takeIf { it.answer != null }?.correct,
                )
            }
        }
    }

    /**
     * R4: one Player's connection drops ten times. The network stays away for two seconds, and the
     * Player tries again every quarter second, as the app does. Each reconnect is timed from the
     * moment the network returns until the Player has the room's state again.
     */
    private suspend fun reconnects() = coroutineScope {
        val lobby = session("Evaluation reconnects", 1)
        val member = HiveClient(target.baseUrl).use { it.join(lobby.room.id, "Reconnect Player") }
        var client = HiveClient(target.baseUrl, connectTimeoutMillis = 1_000)
        var stream = EventStream.open(this, client, lobby.room.id, member.participantToken)
        try {
            for (attempt in 0..10) {
                stream.drop()
                client.close()
                val firewall = drop !is ConnectionDrop.Software
                var networkBack = System.nanoTime()
                // The network goes away before the Player starts trying again.
                try {
                    drop.cut(target.baseUrl)
                } catch (e: Exception) {
                    drop.restore()
                    throw e
                }
                val reconnect = async {
                    val deadline = System.nanoTime() + (HiveClient.TIMEOUT_MILLIS + if (firewall) NETWORK_AWAY_MILLIS else 0) * 1_000_000
                    var last: Throwable? = null
                    while (System.nanoTime() < deadline) {
                        val next = HiveClient(target.baseUrl, connectTimeoutMillis = 1_000)
                        val result = runCatching {
                            val opened = EventStream.open(this@coroutineScope, next, lobby.room.id, member.participantToken)
                            next.state(lobby.room.id, member.participantToken)
                            opened
                        }
                        if (result.isSuccess) return@async Triple(System.nanoTime(), next, result.getOrThrow())
                        next.close()
                        last = result.exceptionOrNull()
                        delay(RETRY_MILLIS)
                    }
                    throw TrialException("no reconnect within ${HiveClient.TIMEOUT_MILLIS / 1000} s: ${last?.describe()}")
                }
                try {
                    if (firewall) delay(NETWORK_AWAY_MILLIS)
                } finally {
                    drop.restore()
                    networkBack = System.nanoTime()
                }
                val result = runCatching { reconnect.await() }
                result.getOrNull()?.let { (at, next, opened) ->
                    client = next
                    stream = opened
                    val millis = ((at - networkBack) / 1_000_000).coerceAtLeast(0)
                    measurements += Measurement(target.mode, RECONNECTS, attempt, millis, millis <= HiveClient.TIMEOUT_MILLIS)
                } ?: run {
                    measurements += Measurement(target.mode, RECONNECTS, attempt, null, false, result.exceptionOrNull()?.describe())
                    client = HiveClient(target.baseUrl, connectTimeoutMillis = 1_000)
                    stream = EventStream.open(this@coroutineScope, client, lobby.room.id, member.participantToken)
                }
            }
        } finally {
            stream.drop()
            client.close()
        }
    }

    private suspend fun endSessions() {
        for ((roomId, token) in opened) {
            runCatching { withTimeout(HiveClient.TIMEOUT_MILLIS) { host.command(roomId, token, HostCommand.EndRoom) } }
        }
    }

    companion object {
        const val JOINS = "joins"
        const val DELIVERY = "question delivery"
        const val RECORDING = "answer recording"
        const val RECONNECTS = "reconnects"
        const val PLAYERS = 5
        const val NETWORK_AWAY_MILLIS = 2_000L
        const val RETRY_MILLIS = 250L
    }
}

/** A short reason for a failed attempt. It never holds a token. */
fun Throwable.describe(): String = when (this) {
    is TrialException -> message.orEmpty()
    is kotlinx.coroutines.TimeoutCancellationException -> "no answer within ${HiveClient.TIMEOUT_MILLIS / 1000} s"
    else -> "${this::class.simpleName}: ${message?.take(200).orEmpty()}"
}
