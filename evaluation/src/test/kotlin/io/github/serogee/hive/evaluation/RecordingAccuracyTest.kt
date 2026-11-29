package io.github.serogee.hive.evaluation

import io.github.serogee.hive.core.api.AnswerReceipt
import io.github.serogee.hive.core.api.ApiError
import io.github.serogee.hive.core.api.ApiPaths
import io.github.serogee.hive.core.api.AuthSession
import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.DemoLoginRequest
import io.github.serogee.hive.core.api.ErrorCode
import io.github.serogee.hive.core.api.HiveJson
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.JoinRoomRequest
import io.github.serogee.hive.core.api.Membership
import io.github.serogee.hive.core.api.RoomResults
import io.github.serogee.hive.core.api.SubmitAnswerRequest
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.Choice
import io.github.serogee.hive.core.model.ChoiceId
import io.github.serogee.hive.core.model.Question
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.StackId
import io.github.serogee.hive.core.model.StackSnapshot
import io.github.serogee.hive.server.Backend
import io.github.serogee.hive.server.demo.DemoAccounts
import io.github.serogee.hive.server.demo.DemoDatabase
import io.github.serogee.hive.server.demo.DemoSeed
import io.github.serogee.hive.server.demo.SqliteRoomStore
import io.github.serogee.hive.server.demo.demoAuthRoutes
import io.github.serogee.hive.server.hiveModule
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer

/**
 * Evaluation: a real room server on a localhost port records 100 answers that arrive over HTTP,
 * and never counts an answer twice. The target is at least 99% of acknowledged answers recorded
 * correctly. This test asks for all of them.
 *
 * Ten guest Players answer ten questions each. Twenty answers are sent again with the same key, as
 * after a lost response, and must return the first receipt. Five are sent again with a new key and
 * must be refused.
 */
class RecordingAccuracyTest {
    private val directory = Files.createTempDirectory("hive-recording-test")
    private val http: HttpClient = HttpClient.newHttpClient()

    @AfterTest
    fun cleanUp() {
        directory.toFile().deleteRecursively()
    }

    private val stack = StackSnapshot(
        id = StackId("recording-stack"),
        title = "Recording test",
        questions = (1..10).map { number ->
            Question.MultipleChoice(
                QuestionId("q$number"),
                "Question $number",
                (1..4).map { Choice(ChoiceId("q$number-c$it"), "Choice $it") },
                correctChoiceId = ChoiceId("q$number-c1"),
            )
        },
    )

    private class Reply(val status: Int, val body: String)

    private fun send(base: String, method: String, path: String, body: String?, bearer: String? = null, participant: String? = null): Reply {
        val request = HttpRequest.newBuilder(URI.create(base + path))
            .header("Content-Type", "application/json")
            .apply { bearer?.let { header("Authorization", "Bearer $it") } }
            .apply { participant?.let { header(ApiPaths.PARTICIPANT_TOKEN_HEADER, it) } }
            .method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return Reply(response.statusCode(), response.body())
    }

    private fun <T> Reply.read(serializer: KSerializer<T>): T {
        check(status in 200..299) { "HTTP $status: $body" }
        return HiveJson.decodeFromString(serializer, body)
    }

    private fun <T> json(serializer: KSerializer<T>, value: T) = HiveJson.encodeToString(serializer, value)

    /** The answer that Player [player] gives to question [question]: right on most questions, wrong on some. */
    private fun answerOf(player: Int, question: Int): ChoiceId {
        val correct = (player + question) % 4 != 0
        return ChoiceId("q$question-c${if (correct) 1 else 2 + (player % 3)}")
    }

    @Test
    fun aRealServerRecordsOneHundredAnswersOnce() {
        val db = DemoDatabase.open(directory.resolve("demo.db")).also { DemoSeed.reset(it, System.currentTimeMillis()) }
        val accounts = DemoAccounts(db)
        // Start the server outside of a coroutine, so that its work never waits for this test's blocking calls.
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            hiveModule(Backend(SqliteRoomStore(db), accounts) { demoAuthRoutes(accounts) })
        }.start(wait = false)
        try {
            val port = runBlocking { server.engine.resolvedConnectors().first().port }
            val base = "http://127.0.0.1:$port"

            val host = send(base, "POST", ApiPaths.DEMO_LOGIN, json(DemoLoginRequest.serializer(), DemoLoginRequest(DemoSeed.alex.username, DemoSeed.PASSWORD)))
                .read(AuthSession.serializer())
            val room = send(base, "POST", ApiPaths.ROOMS, json(CreateRoomRequest.serializer(), CreateRoomRequest(stack, RoomMode.DISCUSSION)), bearer = host.accessToken)
                .read(Membership.serializer()).room
            val players = (1..10).map { number ->
                send(base, "POST", ApiPaths.participants(room.id.value), json(JoinRoomRequest.serializer(), JoinRoomRequest("Player $number", asGuest = true)))
                    .read(Membership.serializer())
            }

            fun command(command: HostCommand) =
                send(base, "POST", ApiPaths.commands(room.id.value), json(HostCommand.serializer(), command), bearer = host.accessToken).also {
                    check(it.status in 200..299) { "HTTP ${it.status}: ${it.body}" }
                }

            data class Sent(val player: Int, val question: Int, val choice: ChoiceId, val receipt: AnswerReceipt, val resend: String)

            val sent = mutableListOf<Sent>()
            var newKeyRefusals = 0
            command(HostCommand.Start)
            for (question in 1..10) {
                players.forEachIndexed { index, player ->
                    val number = index + 1
                    val choice = answerOf(number, question)
                    val request = SubmitAnswerRequest(QuestionId("q$question"), Answer.SelectedChoice(choice), "p$number-q$question")
                    val body = json(SubmitAnswerRequest.serializer(), request)
                    val receipt = send(base, "POST", ApiPaths.answers(room.id.value), body, participant = player.participantToken).read(AnswerReceipt.serializer())
                    // Players 1 and 2 send each answer again with the same key: 20 resends.
                    val resend = if (number <= 2) {
                        val again = send(base, "POST", ApiPaths.answers(room.id.value), body, participant = player.participantToken).read(AnswerReceipt.serializer())
                        if (again == receipt) "same key: first receipt" else "same key: new receipt"
                    } else {
                        ""
                    }
                    sent += Sent(number, question, choice, receipt, resend)
                }
                // On the first five questions, Player 3 sends a second answer with a new key: 5 refusals.
                if (question <= 5) {
                    val other = SubmitAnswerRequest(QuestionId("q$question"), Answer.SelectedChoice(ChoiceId("q$question-c4")), "p3-q$question-again")
                    val reply = send(base, "POST", ApiPaths.answers(room.id.value), json(SubmitAnswerRequest.serializer(), other), participant = players[2].participantToken)
                    if (reply.status == 409 && HiveJson.decodeFromString(ApiError.serializer(), reply.body).code == ErrorCode.ANSWER_ALREADY_RECORDED) newKeyRefusals++
                }
                command(HostCommand.CloseQuestion)
                if (question < 10) command(HostCommand.NextQuestion)
            }
            command(HostCommand.EndRoom)

            val hostResults = send(base, "GET", ApiPaths.results(room.id.value), null, bearer = host.accessToken).read(RoomResults.serializer())
            val recorded = players.associate { player ->
                player.participant.id to send(base, "GET", ApiPaths.results(room.id.value), null, participant = player.participantToken)
                    .read(RoomResults.serializer()).yourAnswers.associateBy { it.questionId }
            }
            val rows = sent.mapIndexed { index, answer ->
                val player = players[answer.player - 1]
                val stored = recorded.getValue(player.participant.id)[QuestionId("q${answer.question}")]
                val expectedCorrect = answer.choice.value.endsWith("-c1")
                val ok = stored?.answer == Answer.SelectedChoice(answer.choice) && stored.correct == expectedCorrect &&
                    answer.resend != "same key: new receipt"
                listOf(
                    index + 1, "Player ${answer.player}", "q${answer.question}", answer.choice.value, answer.receipt.submissionId.value,
                    (stored?.answer as? Answer.SelectedChoice)?.choiceId?.value, expectedCorrect, stored?.correct, answer.resend,
                    if (ok) "ok" else "wrong",
                )
            }
            val expectedScores = players.mapIndexed { index, player ->
                player.participant.displayName to (1..10).count { answerOf(index + 1, it).value.endsWith("-c1") }
            }.toMap()
            val scores = hostResults.leaderboard.associate { it.displayName to it.score }
            Csv.writeAccuracy(
                "recording",
                listOf(
                    "answer", "player", "question", "sent choice", "receipt", "recorded choice", "expected correct",
                    "recorded correct", "resend", "result",
                ),
                rows,
            )
            Csv.writeAccuracy(
                "recording-checks",
                listOf("check", "expected", "measured"),
                listOf(
                    listOf("answers acknowledged", 100, sent.size),
                    listOf("answers stored", 100, hostResults.questions.sumOf { it.answeredCount }),
                    listOf("same-key resends returning the first receipt", 20, sent.count { it.resend == "same key: first receipt" }),
                    listOf("new-key resends refused", 5, newKeyRefusals),
                    listOf("Players with the expected score", 10, expectedScores.count { (name, score) -> scores[name] == score }),
                ),
            )

            assertEquals(100, sent.size)
            assertEquals(100, rows.count { it.last() == "ok" }, "answers recorded correctly")
            assertEquals(100, hostResults.questions.sumOf { it.answeredCount }, "stored answers")
            assertEquals(20, sent.count { it.resend == "same key: first receipt" })
            assertEquals(5, newKeyRefusals)
            assertEquals(expectedScores, scores)
        } finally {
            server.stop(0, 0)
            db.close()
        }
    }
}
