package io.github.serogee.hive.ui.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.serogee.hive.core.api.RoomResults
import io.github.serogee.hive.core.engine.SpeedBonus
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.ui.common.AnswerProgressBar
import io.github.serogee.hive.ui.common.HeroCard
import io.github.serogee.hive.ui.common.HexBadge
import io.github.serogee.hive.ui.common.HexBeeAvatar
import io.github.serogee.hive.ui.common.HiveSegment
import io.github.serogee.hive.ui.common.MetricStatChip
import io.github.serogee.hive.ui.common.SleekCard
import io.github.serogee.hive.ui.common.TagPill
import io.github.serogee.hive.ui.common.VerdictTag
import io.github.serogee.hive.ui.theme.Graphite
import io.github.serogee.hive.ui.theme.Honey

private enum class ResultsTab { LEADERBOARD, QUESTIONS }

/** Host Results or Player Result, depending on [isHost]. */
@Composable
fun ResultsContent(results: RoomResults, isHost: Boolean) {
    var tab by rememberSaveable(results.room.id.value) { mutableStateOf(ResultsTab.LEADERBOARD) }
    val totalQuestions = results.questions.size

    if (!isHost) {
        val points = results.yourAnswers.sumOf { it.points }
        val bonus = results.yourAnswers.sumOf { it.speedBonusTenths }
        val correct = results.yourAnswers.count { it.correct }
        val scoreFormatted = SpeedBonus.format(points * 10 + bonus)

        HeroCard(
            badgeText = "QUIZ COMPLETED",
            title = "$scoreFormatted PTS",
            subtitle = "$correct of $totalQuestions correct" + if (bonus > 0) ", +${SpeedBonus.format(bonus)} speed bonus" else "",
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetricStatChip(
                value = "$points pts",
                label = "base\nscore",
                modifier = Modifier.weight(1f),
            )
            MetricStatChip(
                value = "+${SpeedBonus.format(bonus)}",
                label = "speed\nbonus",
                modifier = Modifier.weight(1f),
            )
            MetricStatChip(
                value = "$correct / $totalQuestions",
                label = "questions\ncorrect",
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        val totalAnswered = results.questions.sumOf { it.answeredCount }
        val totalCorrect = results.questions.sumOf { it.correctCount }
        val totalWrong = (totalAnswered - totalCorrect).coerceAtLeast(0)
        val totalPossible = (results.leaderboard.size * totalQuestions).coerceAtLeast(totalAnswered).coerceAtLeast(1)
        val classAccuracy = if (totalAnswered > 0) (totalCorrect * 100) / totalAnswered else 0
        val playerLabel = if (results.leaderboard.size == 1) "1 player" else "${results.leaderboard.size} players"

        HeroCard(
            badgeText = "SESSION ENDED",
            title = if (totalAnswered > 0) "$classAccuracy% ACCURACY" else "NO ANSWERS",
            subtitle = "$playerLabel · $totalQuestions questions",
        ) {
            if (results.leaderboard.isNotEmpty() && totalQuestions > 0) {
                Spacer(Modifier.height(4.dp))
                AnswerProgressBar(
                    correct = totalCorrect,
                    wrong = totalWrong,
                    total = totalPossible,
                    height = 10.dp,
                )
            }
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HiveSegment(
            text = "Leaderboard",
            selected = tab == ResultsTab.LEADERBOARD,
            onClick = { tab = ResultsTab.LEADERBOARD },
            modifier = Modifier.weight(1f),
        )
        HiveSegment(
            text = "Questions ($totalQuestions)",
            selected = tab == ResultsTab.QUESTIONS,
            onClick = { tab = ResultsTab.QUESTIONS },
            modifier = Modifier.weight(1f),
        )
    }

    when (tab) {
        ResultsTab.LEADERBOARD -> {
            if (results.leaderboard.isEmpty()) {
                Text("No Players answered.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            results.leaderboard.forEach { entry ->
                val isFirst = entry.rank == 1 && entry.totalTenths > 0
                val wrongCount = (entry.answeredCount - entry.correctCount).coerceAtLeast(0)
                val accuracyText = "$totalQuestions".let {
                    if (entry.speedBonusTenths > 0) {
                        "${entry.correctCount}/$it correct · ${entry.score} + ${SpeedBonus.format(entry.speedBonusTenths)} speed"
                    } else {
                        "${entry.correctCount}/$it correct"
                    }
                }
                SleekCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            HexBadge(
                                text = "${entry.rank}",
                                size = 32.dp,
                                color = if (isFirst) Honey else MaterialTheme.colorScheme.primaryContainer,
                                contentColor = if (isFirst) Graphite else MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            HexBeeAvatar(
                                avatar = entry.avatar ?: BeeAvatar.fromName(entry.displayName),
                                size = 36.dp,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.displayName + if (entry.isGuest) " (guest)" else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = accuracyText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        TagPill(
                            text = "${SpeedBonus.format(entry.totalTenths)} pts",
                            selected = isFirst,
                        )
                    }
                    if (totalQuestions > 0) {
                        AnswerProgressBar(
                            correct = entry.correctCount,
                            wrong = wrongCount,
                            total = totalQuestions,
                        )
                    }
                }
            }
        }

        ResultsTab.QUESTIONS -> {
            val participantTotal = results.leaderboard.size
            results.questions.forEach { question ->
                val own = results.yourAnswers.firstOrNull { it.questionId == question.questionId }
                val isCorrect = own?.correct == true
                SleekCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${question.number}. ${question.prompt}",
                            style = MaterialTheme.typography.titleMedium,
                        )

                        VerdictTag(right = true, text = "Correct: ${question.correctAnswerText}")

                        if (isHost) {
                            val wrongCount = (question.answeredCount - question.correctCount).coerceAtLeast(0)
                            val barTotal = participantTotal.coerceAtLeast(question.answeredCount).coerceAtLeast(1)
                            val pct = if (question.answeredCount > 0) (question.correctCount * 100) / question.answeredCount else 0
                            Text(
                                "${question.correctCount} of ${question.answeredCount} answers correct ($pct%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            AnswerProgressBar(
                                correct = question.correctCount,
                                wrong = wrongCount,
                                total = barTotal,
                            )
                        } else {
                            val verdict = when {
                                own?.answer == null -> "Not answered"
                                own.correct && own.speedBonusTenths > 0 -> "Correct (+${own.points} +${SpeedBonus.format(own.speedBonusTenths)} speed)"
                                own.correct -> "Correct (+${own.points})"
                                else -> "Incorrect"
                            }
                            VerdictTag(right = isCorrect, text = "Your answer: ${own?.answerText ?: "none"}\n$verdict")
                        }
                        question.explanation?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
