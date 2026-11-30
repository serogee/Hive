package io.github.serogee.hive.data.history

import io.github.serogee.hive.core.model.RoomRole
import io.github.serogee.hive.core.review.ReviewMode
import io.github.serogee.hive.data.review.FinishedReview
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Numbers for the Account page, from reviews and quizzes. */
data class ActivityStats(
    val quizzesPlayed: Int,
    val roomsHosted: Int,
    /** Days in a row with a finished review or a quiz, up to today or yesterday. */
    val streakDays: Int,
    /** Correct answers out of all, in percent, over finished quiz reviews and played quizzes. Null without any. */
    val averagePercent: Int?,
    /** Monday to Sunday of this week: whether each day had a finished review or a quiz. */
    val weekActive: List<Boolean> = List(7) { false },
) {
    companion object {
        fun of(
            reviews: List<FinishedReview>,
            quizzes: List<QuizResult>,
            /** Ended rooms that this phone hosted. */
            hostedHereIds: Set<String>,
            today: LocalDate,
            zone: ZoneId,
        ): ActivityStats {
            val completedReviews = reviews.filter { it.attempt.answeredCount > 0 }
            val endedQuizzes = quizzes.filter { it.ended }
            val days = (completedReviews.map { it.finishedAt } + endedQuizzes.map { it.playedAt })
                .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                .toSet()
            val playedQuizzes = endedQuizzes.filter { it.role == RoomRole.PLAYER }.distinctBy { it.roomId }
            val scores = completedReviews
                .filter { it.attempt.settings.mode == ReviewMode.QUIZ }
                .mapNotNull { review ->
                    review.attempt.order.size.takeIf { it > 0 }?.let { review.attempt.correctCount.toDouble() / it }
                } + playedQuizzes.mapNotNull { it.scoreFraction }
            return ActivityStats(
                quizzesPlayed = playedQuizzes.size,
                roomsHosted = (endedQuizzes.filter { it.role == RoomRole.HOST }.map { it.roomId } + hostedHereIds).toSet().size,
                streakDays = streak(days, today),
                averagePercent = scores.takeIf { it.isNotEmpty() }?.let { (it.average() * 100).roundToInt() },
                weekActive = today.minusDays(today.dayOfWeek.value - 1L).let { monday -> List(7) { monday.plusDays(it.toLong()) in days } },
            )
        }

        /** A streak that has no activity today yet still counts until the day ends. */
        fun streak(days: Set<LocalDate>, today: LocalDate): Int {
            var day = if (today in days) today else today.minusDays(1)
            var count = 0
            while (day in days) {
                count++
                day = day.minusDays(1)
            }
            return count
        }
    }
}
