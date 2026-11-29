package io.github.serogee.hive.evaluation

import io.github.serogee.hive.core.engine.Grading
import io.github.serogee.hive.core.engine.SpeedBonus
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.AnswerMatching
import io.github.serogee.hive.core.model.Choice
import io.github.serogee.hive.core.model.ChoiceId
import io.github.serogee.hive.core.model.Question
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.TypoTolerance
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Evaluation: 50 answers with known results, about a third for each question type, scored with the
 * same rules as the room server. The target is 50 of 50: the verdict, the points, and the speed bonus.
 */
class ScoringAccuracyTest {
    private val network = Question.MultipleChoice(
        QuestionId("mc-network"),
        "Which OSI layer routes packets?",
        listOf(Choice(ChoiceId("c1"), "Network"), Choice(ChoiceId("c2"), "Transport"), Choice(ChoiceId("c3"), "Session")),
        correctChoiceId = ChoiceId("c1"),
        points = 2,
        durationSeconds = 30,
    )
    private val unit = Question.MultipleChoice(
        QuestionId("mc-unit"),
        "Which unit measures very small lengths?",
        listOf(Choice(ChoiceId("a1"), "Ångström"), Choice(ChoiceId("a2"), "Meter")),
        correctChoiceId = ChoiceId("a1"),
    )
    private val tcpOrdered = Question.TrueFalse(QuestionId("tf-order"), "TCP keeps bytes in order.", answer = true)
    private val udpRetries = Question.TrueFalse(QuestionId("tf-udp"), "UDP retransmits lost datagrams.", answer = false, points = 3, durationSeconds = 20)

    private fun identification(id: String, answer: String, alternatives: List<String> = emptyList(), matching: AnswerMatching = AnswerMatching(), points: Int = 1) =
        Question.Identification(QuestionId(id), "Prompt for $id", answer, alternatives, matching, points = points)

    private val dns = identification("id-dns", "DNS", listOf("Domain Name System"))
    private val paris = identification("id-paris", "Paris", matching = AnswerMatching(ignoreCase = false))
    private val tcpIp = identification("id-tcpip", "TCP/IP", matching = AnswerMatching(ignoreSymbols = true))
    private val javaScript = identification("id-js", "JavaScript", matching = AnswerMatching(typos = TypoTolerance.HIGH), points = 2)
    private val bash = identification("id-bash", "Bash", matching = AnswerMatching(typos = TypoTolerance.LOW))
    private val layer = identification("id-layer", "Network layer", matching = AnswerMatching(typos = TypoTolerance.MEDIUM))
    private val port = identification("id-port", "443", matching = AnswerMatching(typos = TypoTolerance.HIGH))
    private val cafe = identification("id-cafe", "Café")
    private val earth = identification("id-earth", "Earth", matching = AnswerMatching(typos = TypoTolerance.MEDIUM))

    /** One answer and what the rules must give it. */
    private data class Case(
        val question: Question,
        val answer: Answer,
        val correct: Boolean,
        val points: Int,
        /** Time from the question opening to the answer, for the speed bonus. */
        val responseMillis: Long? = null,
        val bonusTenths: Int = 0,
        val why: String,
    )

    private fun choice(id: String) = Answer.SelectedChoice(ChoiceId(id))

    private fun text(value: String) = Answer.Text(value)

    private val cases = listOf(
        // Multiple choice: 17 answers.
        Case(network, choice("c1"), true, 2, why = "the correct choice"),
        Case(network, choice("c2"), false, 0, why = "a wrong choice"),
        Case(network, choice("c3"), false, 0, why = "another wrong choice"),
        Case(network, choice("c9"), false, 0, why = "a choice that does not exist"),
        Case(network, text("Network"), true, 2, why = "the correct choice typed"),
        Case(network, text("network"), true, 2, why = "typed without capital letters"),
        Case(network, text("  Network. "), true, 2, why = "typed with spaces and a period"),
        Case(network, text("Transport"), false, 0, why = "a wrong choice typed"),
        Case(network, Answer.TrueFalse(true), false, 0, why = "a true or false answer to a choice question"),
        Case(network, text(""), false, 0, why = "an empty answer"),
        Case(network, text("Netwrk"), false, 0, why = "a typo, which choice questions never allow"),
        Case(unit, text("angstrom"), true, 1, why = "typed without accents"),
        Case(unit, choice("a2"), false, 0, why = "a wrong choice"),
        Case(unit, choice("a1"), true, 1, why = "the correct choice"),
        Case(network, choice("c1"), true, 2, responseMillis = 0, bonusTenths = 10, why = "correct at once: 50% bonus"),
        Case(network, choice("c1"), true, 2, responseMillis = 15_000, bonusTenths = 5, why = "correct at half time: 25% bonus"),
        Case(network, choice("c2"), false, 0, responseMillis = 1_000, why = "wrong and fast: no bonus"),
        // True or false: 16 answers.
        Case(tcpOrdered, Answer.TrueFalse(true), true, 1, why = "true is correct"),
        Case(tcpOrdered, Answer.TrueFalse(false), false, 0, why = "false is wrong"),
        Case(tcpOrdered, text("true"), true, 1, why = "true typed"),
        Case(tcpOrdered, text("T"), true, 1, why = "T typed"),
        Case(tcpOrdered, text("False"), false, 0, why = "false typed"),
        Case(tcpOrdered, text("yes"), false, 0, why = "a word that is not true or false"),
        Case(tcpOrdered, choice("c1"), false, 0, why = "a choice answer to a true or false question"),
        Case(tcpOrdered, text("TRUE."), true, 1, why = "true typed in capitals with a period"),
        Case(udpRetries, Answer.TrueFalse(false), true, 3, why = "false is correct"),
        Case(udpRetries, Answer.TrueFalse(true), false, 0, why = "true is wrong"),
        Case(udpRetries, text("false"), true, 3, why = "false typed"),
        Case(udpRetries, text("f"), true, 3, why = "f typed"),
        Case(udpRetries, text(""), false, 0, why = "an empty answer"),
        Case(udpRetries, Answer.TrueFalse(false), true, 3, responseMillis = 5_000, bonusTenths = 11, why = "correct with 15 of 20 s left"),
        Case(udpRetries, Answer.TrueFalse(false), true, 3, responseMillis = 25_000, bonusTenths = 0, why = "correct after the time limit: no bonus"),
        Case(udpRetries, Answer.TrueFalse(true), false, 0, responseMillis = 1_000, why = "wrong and fast: no bonus"),
        // Identification: 17 answers.
        Case(dns, text("DNS"), true, 1, why = "the answer"),
        Case(dns, text("dns"), true, 1, why = "without capital letters"),
        Case(dns, text("Domain Name System"), true, 1, why = "an accepted alternative"),
        Case(dns, text("domain name system."), true, 1, why = "an alternative with a period"),
        Case(dns, text("DSN"), false, 0, why = "a typo when typos are off"),
        Case(paris, text("Paris"), true, 1, why = "exact capital letters"),
        Case(paris, text("paris"), false, 0, why = "a wrong capital letter when capital letters count"),
        Case(tcpIp, text("TCPIP"), true, 1, why = "without the symbol when symbols are ignored"),
        Case(tcpIp, text("tcp ip"), true, 1, why = "a space for the symbol"),
        Case(tcpIp, text("TCP-IP"), true, 1, why = "another symbol"),
        Case(javaScript, text("Javascrpt"), true, 2, why = "one typo, high tolerance"),
        Case(javaScript, text("Java"), false, 0, why = "too many letters missing"),
        Case(bash, text("Bsah"), false, 0, why = "a typo in a 4-letter answer, low tolerance allows none"),
        Case(layer, text("Netwrok layr"), true, 1, why = "two typos, medium tolerance for 13 characters"),
        Case(port, text("444"), false, 0, why = "a typo never changes a number"),
        Case(cafe, text("Cafe"), true, 1, why = "without the accent"),
        Case(earth, text("Eatrh"), true, 1, why = "two letters swapped, one typo"),
    )

    @Test
    fun fiftyAnswersGetTheirKnownResults() {
        val rows = cases.mapIndexed { index, case ->
            val correct = Grading.isCorrect(case.question, case.answer)
            val points = Grading.points(case.question, correct)
            val bonus = SpeedBonus.tenths(case.question.points, case.question.durationSeconds, case.responseMillis, correct)
            val type = when (case.question) {
                is Question.MultipleChoice -> "multiple_choice"
                is Question.TrueFalse -> "true_false"
                is Question.Identification -> "identification"
            }
            val ok = correct == case.correct && points == case.points && bonus == case.bonusTenths
            listOf(
                index + 1, type, case.question.id.value, describe(case.answer), case.why,
                case.correct, correct, case.points, points, case.bonusTenths, bonus, if (ok) "ok" else "wrong",
            )
        }
        Csv.writeAccuracy(
            "scoring",
            listOf(
                "answer", "type", "question", "given", "case", "expected correct", "scored correct",
                "expected points", "scored points", "expected bonus tenths", "scored bonus tenths", "result",
            ),
            rows,
        )

        assertEquals(50, cases.size)
        assertEquals(listOf(17, 16, 17), listOf("multiple_choice", "true_false", "identification").map { type -> rows.count { it[1] == type } })
        val wrong = rows.filter { it.last() != "ok" }
        assertEquals(emptyList(), wrong, "${50 - wrong.size} of 50 answers got their known result")
    }

    private fun describe(answer: Answer) = when (answer) {
        is Answer.SelectedChoice -> "choice ${answer.choiceId.value}"
        is Answer.TrueFalse -> answer.value.toString()
        is Answer.Text -> "\"${answer.text}\""
    }
}
