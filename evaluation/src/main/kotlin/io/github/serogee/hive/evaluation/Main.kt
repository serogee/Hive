package io.github.serogee.hive.evaluation

import io.github.serogee.hive.core.api.HealthAuth
import io.github.serogee.hive.core.api.HealthMode
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive

/** The options of one evaluation run. */
data class Options(
    val repoRoot: File = File("."),
    /** The phone host's address from its lobby, or null to skip the phone. */
    val phone: String? = null,
    val cloud: Boolean = true,
    val note: String? = null,
    val firewall: Boolean = true,
) {
    companion object {
        const val USAGE = "Usage: .\\run eval all --url <phone address> [--note <conditions>] [--drop firewall|software] [--no-cloud]"

        fun parse(args: Array<String>): Options {
            var options = Options()
            var i = 0
            fun value(): String = args.getOrNull(++i) ?: throw IllegalArgumentException("${args[i - 1]} needs a value. $USAGE")
            while (i < args.size) {
                options = when (args[i]) {
                    "--repo" -> options.copy(repoRoot = File(value()))
                    "--url" -> options.copy(phone = value())
                    "--note" -> options.copy(note = value())
                    "--no-cloud" -> options.copy(cloud = false)
                    "--drop" -> when (val drop = value()) {
                        "firewall" -> options.copy(firewall = true)
                        "software" -> options.copy(firewall = false)
                        else -> throw IllegalArgumentException("Unknown drop $drop. Use firewall or software.")
                    }
                    else -> throw IllegalArgumentException("Unknown option ${args[i]}. $USAGE")
                }
                i++
            }
            return options
        }
    }
}

fun main(args: Array<String>) {
    val options = try {
        Options.parse(args)
    } catch (e: IllegalArgumentException) {
        println(e.message)
        exitProcess(2)
    }
    val code = runBlocking { Evaluator(options).run() }
    exitProcess(code)
}

/** Runs the network tests, gathers the accuracy results, and writes the report. */
class Evaluator(private val options: Options) {
    private val startedAt = ZonedDateTime.now()

    private fun git(vararg arguments: String): String? = runCatching {
        val process = ProcessBuilder("git", "-C", options.repoRoot.path, *arguments).redirectErrorStream(true).start()
        val text = process.inputStream.readAllBytes().toString(Charsets.UTF_8).trim()
        if (process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0) text else null
    }.getOrNull()

    private suspend fun describe(client: HiveClient): String {
        val health = client.health()
        val version = runCatching { client.healthJson()["version"]?.jsonPrimitive?.content }.getOrNull()
        return "${client.baseUrl}, health ${health.status}, mode ${health.mode?.name?.lowercase() ?: "not reported"}, " +
            "API ${health.apiVersion}, server version ${version ?: "not reported by /v1/health"}"
    }

    suspend fun run(): Int {
        println("Hive evaluation")
        val settings = LocalSettings.read()
        val problems = mutableListOf<String>()
        val servers = mutableListOf<Pair<String, String>>()

        // Prechecks, before anything opens a browser.
        val drop: ConnectionDrop = if (options.firewall) {
            if (!ConnectionDrop.Firewall.isAdministrator()) {
                problems += "The firewall reconnect drop needs administrator rights. Open PowerShell as administrator, or use --drop software."
                ConnectionDrop.Software
            } else {
                // A rule from an earlier run that did not finish.
                ConnectionDrop.Firewall.removeRule()
                ConnectionDrop.Firewall()
            }
        } else {
            ConnectionDrop.Software
        }
        val phoneUrl = options.phone?.let(::phoneUrl)
        if (phoneUrl != null) {
            runCatching {
                HiveClient(phoneUrl).use { client ->
                    if (client.health().mode != HealthMode.PHONE) problems += "$phoneUrl is not a Hive phone host."
                    servers += "phone host" to describe(client)
                }
            }.onFailure { problems += "The phone host at $phoneUrl does not answer: ${it.describe()} Host a session on the phone, and connect this laptop to its hotspot." }
        }
        val cloudUrl = settings.serverUrl?.trimEnd('/')
        if (options.cloud) {
            if (cloudUrl == null) problems += "hive.serverUrl is not set in ${LocalSettings.file()}."
            if (settings.supabaseUrl == null || settings.supabaseKey == null) problems += "hive.supabaseUrl and hive.supabaseKey must be set in ${LocalSettings.file()}."
            if (cloudUrl != null) {
                runCatching {
                    HiveClient(cloudUrl).use { client ->
                        val health = client.health()
                        if (!health.isOk || health.auth != HealthAuth.CONFIGURED) problems += "$cloudUrl answers, but its sign-in is not set up."
                        servers += "Cloud Run" to describe(client)
                    }
                }.onFailure { problems += "Cloud Run at $cloudUrl does not answer: ${it.describe()}" }
            }
            val portFree = runCatching { ServerSocket().use { it.bind(InetSocketAddress("127.0.0.1", BrowserSignIn.PORT)) } }.isSuccess
            if (!portFree) problems += "Port ${BrowserSignIn.PORT} is in use, so the browser cannot return the sign-in."
        }
        if (problems.isNotEmpty()) {
            println("Stopped before the tests:")
            problems.forEach { println("- $it") }
            return 2
        }

        val targets = mutableListOf<Target>()
        if (phoneUrl != null) targets += Target("phone host", phoneUrl, null)
        if (options.cloud && cloudUrl != null) {
            println("Sign in with Google in the browser that opens now.")
            val token = runCatching { BrowserSignIn(settings.supabaseUrl!!, settings.supabaseKey!!).signIn() }.getOrElse {
                println("Stopped: ${it.describe()}")
                return 2
            }
            println("Signed in.")
            targets += Target("Cloud Run", cloudUrl, token)
        }

        val trials = targets.associate { target ->
            println("Network tests: ${target.mode}")
            target.mode to NetworkTrials(target, drop).also { it.runAll() }
        }
        if (drop is ConnectionDrop.Firewall) ConnectionDrop.Firewall.removeRule()

        val info = RunInfo(
            startedAt = startedAt,
            hiveVersion = git("describe", "--tags", "--always", "--dirty") ?: "unknown",
            commit = git("rev-parse", "--short", "HEAD") ?: "unknown",
            note = options.note,
            drop = drop.label,
            servers = servers,
        )
        val writer = ReportWriter(options.repoRoot, info)
        val rows = write(writer, trials, targets)
        println()
        rows.forEach { println("${it.verdict.padEnd(8)} ${it.metric}, ${it.mode}: ${it.result}") }
        println()
        println("Report: ${File(writer.folder, "evaluation-report-${startedAt.toLocalDate()}.md").path}")
        return if (rows.any { it.verdict == ResultRow.FAIL }) 1 else 0
    }

    private fun write(writer: ReportWriter, trials: Map<String, NetworkTrials>, targets: List<Target>): List<ResultRow> {
        val modes = listOf("phone host", "Cloud Run")
        fun measured(mode: String, test: String) = trials[mode]?.measurements?.filter { it.test == test }

        // The accuracy tests leave their rows in the evaluation module's build folder.
        val accuracy = File(options.repoRoot, "evaluation/build/evaluation")
        fun accuracyRows(name: String) = File(accuracy, "$name.csv").takeIf { it.isFile }?.let(Csv::read)
        val import = accuracyRows("import")
        val scoring = accuracyRows("scoring")
        val localRecording = accuracyRows("recording")?.map { row ->
            mapOf(
                "mode" to "local server", "answer" to row["answer"].orEmpty(), "player" to row["player"].orEmpty(),
                "question" to row["question"].orEmpty(), "sent choice" to row["sent choice"].orEmpty(),
                "acknowledged" to (!row["receipt"].isNullOrEmpty()).toString(), "milliseconds" to "",
                "recorded choice" to row["recorded choice"].orEmpty(), "expected correct" to row["expected correct"].orEmpty(),
                "recorded correct" to row["recorded correct"].orEmpty(), "result" to row["result"].orEmpty(), "error" to "",
            )
        }
        val checks = accuracyRows("recording-checks")

        val answerRows = modes.associateWith { mode ->
            trials[mode]?.answers?.map { row ->
                mapOf(
                    "mode" to mode, "answer" to row.number.toString(), "player" to "Player ${row.player}", "question" to "q${row.question}",
                    "sent choice" to row.sentChoice, "acknowledged" to row.acknowledged.toString(), "milliseconds" to row.millis?.toString().orEmpty(),
                    "recorded choice" to row.recordedChoice.orEmpty(), "expected correct" to row.expectedCorrect.toString(),
                    "recorded correct" to row.recordedCorrect?.toString().orEmpty(), "result" to if (row.recordedCorrectly) "ok" else "wrong",
                    "error" to row.error.orEmpty(),
                )
            }
        }

        val rows = buildList {
            add(
                Evaluation.exact(
                    "Import accuracy", "50 of 50 questions, CSV and JSON", "local",
                    import?.let { rows -> listOf("csv", "json").minOf { format -> rows.count { it["format"] == format && it["result"] == "ok" } } },
                    50, "questions exact in each format",
                ),
            )
            add(Evaluation.exact("Scoring accuracy", "50 of 50 answers", "local", scoring?.count { it["result"] == "ok" }, 50, "answers scored as expected"))
            for (mode in modes) {
                add(Evaluation.timed("Join time (R1)", "at least 90% of 10 joins within 5 s", mode, measured(mode, NetworkTrials.JOINS), 10, Evaluation.JOIN_LIMIT_MILLIS, 90.0))
            }
            for (mode in modes) {
                add(
                    Evaluation.timed(
                        "Question delivery (R2)", "at least 95% of 100 updates within 1 s, to all 5 Players", mode,
                        measured(mode, NetworkTrials.DELIVERY), 100, Evaluation.DELIVERY_LIMIT_MILLIS, 95.0,
                    ),
                )
            }
            add(Evaluation.recording("at least 99% of acknowledged answers", "local server", localRecording, 100))
            for (mode in modes) add(Evaluation.recording("at least 99% of acknowledged answers", mode, answerRows[mode], 100))
            for (mode in modes) {
                add(
                    Evaluation.timed(
                        "Reconnect time (R4)", "at least 90% of 10 reconnects within 10 s", mode,
                        measured(mode, NetworkTrials.RECONNECTS), 10, Evaluation.RECONNECT_LIMIT_MILLIS, 90.0,
                    ),
                )
            }
        }

        fun timedRows(test: String, limit: Long) = targets.flatMap { target ->
            measured(target.mode, test).orEmpty().map {
                listOf(
                    target.mode, if (it.warmUp) "warm-up" else if (it.attempt < 0) "-" else it.attempt, it.millis,
                    it.ok && it.millis != null && it.millis <= limit, it.ok, it.error,
                )
            }
        }
        writer.folder.mkdirs()
        Csv.write(writer.file("joins"), listOf("mode", "attempt", "milliseconds", "within 5 s", "ok", "error"), timedRows(NetworkTrials.JOINS, Evaluation.JOIN_LIMIT_MILLIS))
        Csv.write(
            writer.file("question-delivery"),
            listOf("mode", "question", "milliseconds (all 5 Players)", "within 1 s", "ok") + (1..NetworkTrials.PLAYERS).map { "Player $it milliseconds" } + "error",
            targets.flatMap { target ->
                measured(target.mode, NetworkTrials.DELIVERY).orEmpty().map {
                    listOf(
                        target.mode, if (it.warmUp) "1 (warm-up)" else if (it.attempt < 0) "-" else it.attempt + 1, it.millis,
                        it.ok && it.millis != null && it.millis <= Evaluation.DELIVERY_LIMIT_MILLIS, it.ok,
                    ) + (0 until NetworkTrials.PLAYERS).map { index -> it.playerMillis.getOrNull(index) } + it.error
                }
            },
        )
        val answerHeader = listOf(
            "mode", "answer", "player", "question", "sent choice", "acknowledged", "milliseconds", "recorded choice",
            "expected correct", "recorded correct", "result", "error",
        )
        val allAnswers = localRecording.orEmpty() + modes.flatMap { answerRows[it].orEmpty() }
        Csv.write(writer.file("answer-recording"), answerHeader, allAnswers.map { row -> answerHeader.map { row[it] } })
        Csv.write(writer.file("reconnects"), listOf("mode", "attempt", "milliseconds", "within 10 s", "ok", "error"), timedRows(NetworkTrials.RECONNECTS, Evaluation.RECONNECT_LIMIT_MILLIS))
        Csv.write(writer.file("import"), listOf("format", "question", "type", "result", "wrong fields"), import.orEmpty().map { listOf(it["format"], it["question"], it["type"], it["result"], it["wrong fields"]) })
        val scoringHeader = listOf(
            "answer", "type", "question", "given", "case", "expected correct", "scored correct", "expected points", "scored points",
            "expected bonus tenths", "scored bonus tenths", "result",
        )
        Csv.write(writer.file("scoring"), scoringHeader, scoring.orEmpty().map { row -> scoringHeader.map { row[it] } })

        val notes = buildList {
            add("Each test has one warm-up attempt first. The warm-up is in the CSV files, but not in the results.")
            add("Each attempt fails after ${HiveClient.TIMEOUT_MILLIS / 1000} s without an answer. A failed attempt does not stop the other attempts.")
            add("Question delivery is timed from sending Next until each of the 5 Players has the event and the state that shows the new question. The slowest Player's time counts.")
            add("Reconnects are timed from the moment the network returns until the Player has the room's state again. The network is away for ${NetworkTrials.NETWORK_AWAY_MILLIS / 1000} s with the firewall drop, and the Player tries again every ${NetworkTrials.RETRY_MILLIS} ms.")
            add("The local server is the Hive server on this laptop, which the answer recording test starts on a localhost port. It has no network delay.")
            checks?.forEach { add("Local server: ${it["check"]}: ${it["measured"]} of ${it["expected"]}.") }
            if (import == null || scoring == null || localRecording == null) add("Some accuracy results are missing. Run the evaluation with .\\run eval all, which runs the accuracy tests first.")
        }
        writer.write(rows, notes, listOf("summary", "joins", "question-delivery", "answer-recording", "reconnects", "import", "scoring"))
        return rows
    }
}
