package io.github.serogee.hive.evaluation

import io.github.serogee.hive.core.editor.QuestionDraft
import io.github.serogee.hive.core.editor.QuestionType
import io.github.serogee.hive.core.editor.StackValidation
import io.github.serogee.hive.core.model.TypoTolerance
import io.github.serogee.hive.core.transfer.CsvStackImport
import io.github.serogee.hive.core.transfer.HiveStackFile
import io.github.serogee.hive.core.transfer.ImportResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Evaluation: importing 50 questions must keep every field exactly, from a CSV file and from a
 * Hive JSON file. The target is 50 of 50 for each format.
 *
 * The fixtures in src/test/resources hold the same 50 questions (20 multiple choice,
 * 15 true or false, 15 identification) with commas, quotes, line breaks, and accented letters.
 * expected-50.json says what each question must become.
 */
class ImportAccuracyTest {
    @Serializable
    private data class Expected(val title: String, val questions: List<ExpectedQuestion>)

    @Serializable
    private data class ExpectedQuestion(
        val type: String,
        val prompt: String,
        val choices: List<String>,
        /** The index of the correct choice, for multiple choice. */
        val correct: Int? = null,
        /** A Boolean for true or false, a String for identification. */
        val answer: kotlinx.serialization.json.JsonElement? = null,
        val alternatives: List<String>,
        val ignoreCase: Boolean,
        val ignoreSymbols: Boolean,
        val typos: String,
        val explanation: String,
        val points: Int,
        val seconds: Int? = null,
    )

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/$name")) { "Missing fixture $name" }.reader(Charsets.UTF_8).readText()

    private val expected = Json.decodeFromString(Expected.serializer(), resource("expected-50.json"))

    private fun ids(): () -> String {
        var next = 0
        return { "id-${next++}" }
    }

    /** The fields of [actual] that differ from [want], or an empty list. */
    private fun differences(want: ExpectedQuestion, actual: QuestionDraft): List<String> = buildList {
        val type = when (actual.type) {
            QuestionType.MULTIPLE_CHOICE -> "multiple_choice"
            QuestionType.TRUE_FALSE -> "true_false"
            QuestionType.IDENTIFICATION -> "identification"
        }
        if (type != want.type) add("type")
        if (actual.prompt != want.prompt) add("prompt")
        if (actual.explanation != want.explanation) add("explanation")
        if (actual.points != want.points) add("points")
        if (actual.durationSeconds != want.seconds) add("seconds")
        when (want.type) {
            "multiple_choice" -> {
                if (actual.choices.map { it.text } != want.choices) add("choices")
                if (actual.choices.indexOfFirst { it.id == actual.correctChoiceId } != want.correct) add("correct choice")
            }
            "true_false" -> if (actual.trueFalseAnswer?.toString() != want.answer?.toString()) add("answer")
            "identification" -> {
                if (actual.identificationAnswer != Json.decodeFromJsonElement(kotlinx.serialization.serializer<String>(), want.answer!!)) add("answer")
                if (actual.acceptedAlternatives != want.alternatives) add("alternatives")
                if (actual.matching.ignoreCase != want.ignoreCase) add("ignore case")
                if (actual.matching.ignoreSymbols != want.ignoreSymbols) add("ignore symbols")
                if (actual.matching.typos != TypoTolerance.valueOf(want.typos.uppercase())) add("typos")
            }
        }
    }

    /** One row for each expected question. A question that is missing or cannot be hosted is wrong. */
    private fun rows(format: String, result: ImportResult): List<List<Any?>> {
        val draft = result.draft
        val hostable = draft != null && result.errors.isEmpty() && StackValidation.toSnapshot(draft) != null
        return expected.questions.mapIndexed { index, want ->
            val actual = draft?.questions?.getOrNull(index)
            val wrong = when {
                actual == null -> listOf("missing")
                else -> differences(want, actual) + if (hostable) emptyList() else listOf("import problems: ${result.errors.joinToString(" ")}")
            }
            listOf(format, index + 1, want.type, if (wrong.isEmpty()) "ok" else "wrong", wrong.joinToString("; "))
        }
    }

    @Test
    fun fiftyQuestionsImportExactlyFromCsvAndJson() {
        val csv = rows("csv", CsvStackImport.decode(resource("stack-50.csv"), expected.title, ids()))
        val json = rows("json", HiveStackFile.decode(resource("stack-50.json"), ids()))
        // The rows are written first, so that the report also shows a failed run.
        Csv.writeAccuracy("import", listOf("format", "question", "type", "result", "wrong fields"), csv + json)

        assertEquals(50, expected.questions.size)
        for ((format, rows) in listOf("csv" to csv, "json" to json)) {
            val wrong = rows.filter { it[3] != "ok" }
            assertEquals(emptyList(), wrong, "$format: ${50 - wrong.size} of 50 questions are exact")
        }
    }
}
