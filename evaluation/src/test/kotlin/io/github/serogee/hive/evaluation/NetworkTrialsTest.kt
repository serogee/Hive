package io.github.serogee.hive.evaluation

import io.github.serogee.hive.core.api.HealthMode
import io.github.serogee.hive.host.InMemoryRoomStore
import io.github.serogee.hive.host.RoomService
import io.github.serogee.hive.host.healthRoutes
import io.github.serogee.hive.host.installHiveApi
import io.github.serogee.hive.host.roomRoutes
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Runs every network test against the phone host's server code, started on a localhost port the way
 * the phone starts it. This checks the benchmark itself. The real measurements run against the phone.
 */
class NetworkTrialsTest {
    /** Starts the phone host's routes on a free localhost port, runs [block] with its port, and stops it. */
    private fun withPhoneHost(block: suspend (port: Int) -> Unit) {
        val service = RoomService(InMemoryRoomStore(), requireAccountToHost = false, accountsSupported = false)
        // Started outside of a coroutine, as the phone starts it on a plain thread.
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            installHiveApi()
            routing {
                route("/v1") {
                    healthRoutes(HealthMode.PHONE, accounts = null)
                    roomRoutes(service, accounts = null)
                }
            }
        }.start(wait = false)
        try {
            runBlocking { block(server.engine.resolvedConnectors().first().port) }
        } finally {
            server.stop(0, 0)
        }
    }

    @Test
    fun aRunWritesTheReportFolder() {
        val repo = Files.createTempDirectory("hive-evaluation-run").toFile()
        try {
            withPhoneHost { port ->
                val code = Evaluator(Options(repoRoot = repo, phone = "127.0.0.1:$port", cloud = false, note = "localhost", firewall = false)).run()
                // The accuracy results are missing in this folder, so their rows are NOT RUN, but nothing fails.
                assertEquals(0, code)
            }
            val folder = assertNotNull(File(repo, "evaluation-reports").listFiles()?.single())
            val date = LocalDate.now().toString()
            assertTrue(folder.name.startsWith("$date-"))
            val names = folder.list()!!.toSet()
            assertEquals(
                setOf("evaluation-report", "summary", "joins", "question-delivery", "answer-recording", "reconnects", "import", "scoring")
                    .map { if (it == "evaluation-report") "$it-$date.md" else "$it-$date.csv" }.toSet(),
                names,
            )
            val summary = Csv.read(File(folder, "summary-$date.csv"))
            assertEquals(listOf("PASS", "PASS", "PASS", "PASS"), summary.filter { it["mode"] == "phone host" }.map { it["verdict"] })
            assertEquals(101, Csv.read(File(folder, "question-delivery-$date.csv")).size)
        } finally {
            repo.deleteRecursively()
        }
    }

    @Test
    fun everyTestRunsAgainstThePhoneHostCode() = withPhoneHost { port ->
        val trials = NetworkTrials(Target("phone host", "http://127.0.0.1:$port", null), ConnectionDrop.Software, log = {})
        trials.runAll()

        val byTest = trials.measurements.groupBy { it.test }
        assertEquals(emptyList(), trials.measurements.filter { !it.ok }, "failed attempts")
        assertEquals(11, byTest.getValue(NetworkTrials.JOINS).size)
        assertEquals(101, byTest.getValue(NetworkTrials.DELIVERY).size)
        assertTrue(byTest.getValue(NetworkTrials.DELIVERY).all { it.playerMillis.size == NetworkTrials.PLAYERS && it.playerMillis.all { time -> time != null } })
        assertEquals(11, byTest.getValue(NetworkTrials.RECONNECTS).size)
        assertEquals(100, trials.answers.size)
        assertEquals(100, trials.answers.count { it.recordedCorrectly })

        val delivery = Evaluation.timed("Question delivery (R2)", "", "phone host", byTest[NetworkTrials.DELIVERY], 100, Evaluation.DELIVERY_LIMIT_MILLIS, 95.0)
        assertEquals(ResultRow.PASS, delivery.verdict, delivery.result)
    }
}
