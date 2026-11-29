package io.github.serogee.hive.evaluation

import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The parts of the benchmark that run without a network: options, sign-in codes, statistics, and the report. */
class EvaluationRulesTest {
    private val directory: File = Files.createTempDirectory("hive-evaluation-report").toFile()

    @AfterTest
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun optionsReadThePhoneAddressNoteAndDrop() {
        val options = Options.parse(arrayOf("--url", "192.168.43.1:8090", "--note", "home Wi-Fi", "--drop", "software"))
        assertEquals("192.168.43.1:8090", options.phone)
        assertEquals("home Wi-Fi", options.note)
        assertEquals(false, options.firewall)
        assertEquals(true, Options.parse(emptyArray()).firewall)
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--drop", "cable")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--url")) }
    }

    @Test
    fun aPhoneAddressGetsHttpAndThePhonePort() {
        assertEquals("http://192.168.43.1:8090", phoneUrl("192.168.43.1"))
        assertEquals("http://192.168.43.1:8090", phoneUrl("192.168.43.1:8090/"))
        assertEquals("http://10.0.0.2:9000", phoneUrl("http://10.0.0.2:9000"))
    }

    /** The example of RFC 7636, appendix B. */
    @Test
    fun theSignInChallengeIsTheS256OfTheVerifier() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", BrowserSignIn.Pkce.challengeOf("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val pkce = BrowserSignIn.Pkce.create()
        assertEquals(BrowserSignIn.Pkce.challengeOf(pkce.verifier), pkce.challenge)
        assertTrue(pkce.verifier.length in 43..128)
        val url = BrowserSignIn("https://example.supabase.co/", "key").authorizeUrl(pkce)
        assertTrue(url.startsWith("https://example.supabase.co/auth/v1/authorize?provider=google&redirect_to=http%3A%2F%2Flocalhost%3A53682%2Fcallback"))
        assertTrue(url.endsWith("&code_challenge_method=s256"))
    }

    @Test
    fun statisticsUseTheNearestRank() {
        val stats = Stats.of((1L..100L).toList())!!
        assertEquals(listOf(1L, 50L, 95L, 100L), listOf(stats.min, stats.median, stats.p95, stats.max))
        assertEquals(null, Stats.of(emptyList()))
    }

    private fun attempts(vararg millis: Long?) =
        listOf(Measurement("phone host", "joins", 0, 50, true)) +
            millis.mapIndexed { index, value -> Measurement("phone host", "joins", index + 1, value, value != null) }

    @Test
    fun aTimedTargetCountsOnlyAttemptsWithinTheLimit() {
        val nine = Evaluation.timed("Join time (R1)", "target", "phone host", attempts(100, 200, 300, 400, 500, 600, 700, 800, 900, 6_000), 10, 5_000, 90.0)
        assertEquals(ResultRow.PASS, nine.verdict)
        assertEquals("9/10 within 5 s (90%)", nine.result)

        val eight = Evaluation.timed("Join time (R1)", "target", "phone host", attempts(100, 200, 300, 400, 500, 600, 700, 800, null, 6_000), 10, 5_000, 90.0)
        assertEquals(ResultRow.FAIL, eight.verdict)
        assertTrue("1 failed" in eight.details)

        val short = Evaluation.timed("Join time (R1)", "target", "phone host", attempts(100, 200, 300), 10, 5_000, 90.0)
        assertEquals(ResultRow.FAIL, short.verdict)
        assertEquals(ResultRow.NOT_RUN, Evaluation.timed("Join time (R1)", "target", "Cloud Run", null, 10, 5_000, 90.0).verdict)
    }

    @Test
    fun answerRecordingCountsAcknowledgedAnswers() {
        val rows = (1..100).map { mapOf("acknowledged" to "true", "result" to if (it == 1) "wrong" else "ok") }
        assertEquals(ResultRow.PASS, Evaluation.recording("target", "Cloud Run", rows, 100).verdict)
        val twoWrong = rows.mapIndexed { index, row -> if (index == 2) row + ("result" to "wrong") else row }
        assertEquals(ResultRow.FAIL, Evaluation.recording("target", "Cloud Run", twoWrong, 100).verdict)
    }

    @Test
    fun aSecondRunOfTheSameDateAndCommitGetsItsOwnFolder() {
        val info = RunInfo(ZonedDateTime.of(2026, 11, 29, 14, 30, 0, 0, ZoneId.of("Asia/Manila")), "v0.2.0", "874f2ad", "home", "software", emptyList())
        val first = ReportWriter(directory, info)
        assertEquals("2026-11-29-874f2ad", first.folder.name)
        first.write(listOf(ResultRow("Scoring accuracy", "50 of 50", "local", "50/50", "", ResultRow.PASS)), listOf("A note."), listOf("summary"))

        val second = ReportWriter(directory, info)
        assertEquals("2026-11-29-874f2ad-2", second.folder.name)
        val report = File(first.folder, "evaluation-report-2026-11-29.md").readText()
        assertTrue("| Scoring accuracy | 50 of 50 | local | 50/50 | | **PASS** |" in report)
        assertTrue("- Hive version: v0.2.0 (commit 874f2ad)" in report)
        assertEquals("metric,target,mode,result,details,verdict", File(first.folder, "summary-2026-11-29.csv").readLines().first())
    }

    @Test
    fun csvFilesReadBackWhatTheyWrote() {
        val file = File(directory, "rows.csv")
        Csv.write(file, listOf("a", "b"), listOf(listOf("one, two", "say \"hi\"\nthen go")))
        assertEquals(listOf(mapOf("a" to "one, two", "b" to "say \"hi\"\nthen go")), Csv.read(file))
    }
}
