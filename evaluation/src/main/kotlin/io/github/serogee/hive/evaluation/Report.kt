package io.github.serogee.hive.evaluation

import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

/** Minimum, median, 95th percentile, and maximum of the times, in milliseconds. */
data class Stats(val count: Int, val min: Long, val median: Long, val p95: Long, val max: Long, val mean: Long) {
    override fun toString() = "median $median ms, 95th percentile $p95 ms, max $max ms"

    companion object {
        /** Null when there are no times. The percentiles use the nearest rank. */
        fun of(times: List<Long>): Stats? {
            if (times.isEmpty()) return null
            val sorted = times.sorted()
            fun rank(percent: Double) = sorted[(ceil(percent / 100 * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]
            return Stats(sorted.size, sorted.first(), rank(50.0), rank(95.0), sorted.last(), sorted.average().toLong())
        }
    }
}

/** One row of the results table: one LA2 metric for one mode. */
data class ResultRow(
    val metric: String,
    val target: String,
    val mode: String,
    val result: String,
    val details: String,
    val verdict: String,
) {
    companion object {
        const val PASS = "PASS"
        const val FAIL = "FAIL"
        const val NOT_RUN = "NOT RUN"
    }
}

/** What the report says about the run itself. */
data class RunInfo(
    val startedAt: ZonedDateTime,
    val hiveVersion: String,
    val commit: String,
    val note: String?,
    val drop: String,
    /** Each mode with its address and what its health route said. */
    val servers: List<Pair<String, String>>,
)

/** The LA2 targets, and the results table that the report and summary CSV hold. */
object Evaluation {
    const val JOIN_LIMIT_MILLIS = 5_000L
    const val DELIVERY_LIMIT_MILLIS = 1_000L
    const val RECONNECT_LIMIT_MILLIS = 10_000L

    private fun percent(part: Int, whole: Int) = if (whole == 0) 0.0 else part * 100.0 / whole

    private fun formatPercent(value: Double) = if (value % 1.0 == 0.0) "${value.toInt()}%" else "%.1f%%".format(value)

    /** A timed metric: the share of attempts that finished within [limitMillis] must reach [required] percent. */
    fun timed(metric: String, target: String, mode: String, attempts: List<Measurement>?, expected: Int, limitMillis: Long, required: Double): ResultRow {
        if (attempts == null) return ResultRow(metric, target, mode, "not run", "", ResultRow.NOT_RUN)
        val counted = attempts.filter { !it.warmUp && it.attempt > 0 }
        val inTime = counted.count { it.ok && it.millis != null && it.millis <= limitMillis }
        val share = percent(inTime, expected)
        val stats = Stats.of(counted.filter { it.ok }.mapNotNull { it.millis })
        val failed = counted.count { !it.ok } + (expected - counted.size).coerceAtLeast(0)
        val details = listOfNotNull(stats?.toString(), "$failed failed".takeIf { failed > 0 }).joinToString("; ")
        val seconds = if (limitMillis % 1000 == 0L) "${limitMillis / 1000} s" else "$limitMillis ms"
        return ResultRow(
            metric, target, mode, "$inTime/$expected within $seconds (${formatPercent(share)})", details,
            if (share >= required && counted.size >= expected) ResultRow.PASS else ResultRow.FAIL,
        )
    }

    /** R3: the share of acknowledged answers that the session results hold correctly. */
    fun recording(target: String, mode: String, rows: List<Map<String, String>>?, expected: Int): ResultRow {
        if (rows == null) return ResultRow("Answer recording (R3)", target, mode, "not run", "", ResultRow.NOT_RUN)
        val acknowledged = rows.filter { it["acknowledged"] == "true" }
        val correct = acknowledged.count { it["result"] == "ok" }
        val share = percent(correct, acknowledged.size)
        val details = "${acknowledged.size} of $expected answers acknowledged"
        val pass = acknowledged.isNotEmpty() && rows.size >= expected && share >= 99.0
        return ResultRow(
            "Answer recording (R3)", target, mode, "$correct/${acknowledged.size} recorded correctly (${formatPercent(share)})", details,
            if (pass) ResultRow.PASS else ResultRow.FAIL,
        )
    }

    /** A count that must be exact, such as 50 of 50 imported questions. */
    fun exact(metric: String, target: String, mode: String, correct: Int?, expected: Int, label: String): ResultRow {
        if (correct == null) return ResultRow(metric, target, mode, "not run", "", ResultRow.NOT_RUN)
        return ResultRow(metric, target, mode, "$correct/$expected $label", "", if (correct == expected) ResultRow.PASS else ResultRow.FAIL)
    }
}

/**
 * Writes one run's folder: evaluation-reports/<date>-<commit>, or with -2, -3, and so on for another
 * run of the same date and commit. Inside are the report, the summary, and one CSV for each test.
 */
class ReportWriter(private val repoRoot: File, private val info: RunInfo) {
    private val date: String = LocalDate.from(info.startedAt).toString()

    val folder: File = run {
        val parent = File(repoRoot, "evaluation-reports")
        val base = "$date-${info.commit}"
        generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.map { File(parent, it) }.first { !it.exists() }
    }

    fun file(name: String) = File(folder, "$name-$date.csv")

    fun write(rows: List<ResultRow>, notes: List<String>, files: List<String>) {
        folder.mkdirs()
        Csv.write(
            file("summary"),
            listOf("metric", "target", "mode", "result", "details", "verdict"),
            rows.map { listOf(it.metric, it.target, it.mode, it.result, it.details, it.verdict) },
        )
        val time = info.startedAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        val text = buildString {
            appendLine("# Hive evaluation, $date")
            appendLine()
            appendLine("- Date and time: $time (${info.startedAt.zone})")
            appendLine("- Hive version: ${info.hiveVersion} (commit ${info.commit})")
            appendLine("- Conditions: ${info.note ?: "not given"}")
            info.servers.forEach { (mode, description) -> appendLine("- ${mode.replaceFirstChar(Char::uppercase)}: $description") }
            appendLine("- Reconnect drop: ${info.drop}")
            appendLine("- Players: simulated by the laptop that ran the evaluation, ${NetworkTrials.PLAYERS} in each session for question delivery and answer recording")
            appendLine()
            appendLine("## Results")
            appendLine()
            appendLine("| Metric | Target | Mode | Result | Details | Verdict |")
            appendLine("| --- | --- | --- | --- | --- | --- |")
            rows.forEach { appendLine("| ${it.metric} | ${it.target} | ${it.mode} | ${it.result} | ${it.details} | **${it.verdict}** |") }
            appendLine()
            appendLine("## Notes")
            appendLine()
            notes.forEach { appendLine("- $it") }
            appendLine()
            appendLine("## Files")
            appendLine()
            files.forEach { appendLine("- `$it-$date.csv`") }
        }
        File(folder, "evaluation-report-$date.md").writeText(text.replace("|  |", "| |"), Charsets.UTF_8)
    }
}
