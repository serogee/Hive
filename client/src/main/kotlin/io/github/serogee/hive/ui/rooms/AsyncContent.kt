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
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.PlayerCommand
import io.github.serogee.hive.core.api.PlayerProgressView
import io.github.serogee.hive.core.api.RoomState
import io.github.serogee.hive.core.engine.SpeedBonus
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.ui.common.AnswerProgressBar
import io.github.serogee.hive.ui.common.Caption
import io.github.serogee.hive.ui.common.HeroCard
import io.github.serogee.hive.ui.common.HexBadge
import io.github.serogee.hive.ui.common.HexBeeAvatar
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveButtonStyle
import io.github.serogee.hive.ui.common.HiveDialog
import io.github.serogee.hive.ui.common.HiveSegment
import io.github.serogee.hive.ui.common.PeekOption
import io.github.serogee.hive.ui.common.SectionHeader
import io.github.serogee.hive.ui.common.SleekCard
import io.github.serogee.hive.ui.common.TagPill
import io.github.serogee.hive.ui.theme.Graphite
import io.github.serogee.hive.ui.theme.Honey
import java.text.DateFormat
import java.util.Date

private enum class AsyncSort(val label: String) {
    POINTS("Points"),
    PROGRESS("Progress"),
}

/** Asynchronous Progress: the Host sees live standings, accuracy bars, and completion for each Player. */
@Composable
fun HostAsyncContent(room: RoomState, busy: Boolean, onCommand: (HostCommand) -> Unit) {
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var sortBy by rememberSaveable { mutableStateOf(AsyncSort.POINTS) }
    val questions = room.room.questionCount
    val players = room.progress
    val finishedCount = players.count { it.finished }
    val totalPossible = (players.size * questions).coerceAtLeast(1)
    val totalAnswered = players.sumOf { it.answeredCount }
    val totalCorrect = players.sumOf { it.correctCount }
    val totalWrong = (totalAnswered - totalCorrect).coerceAtLeast(0)
    val completionPercent = if (players.isEmpty() || questions == 0) 0 else ((totalAnswered * 100) / totalPossible).coerceIn(0, 100)

    HeroCard(
        badgeText = "ASYNC ROOM",
        title = "Session ${room.room.code}",
        subtitle = "Players move through the $questions questions at their own pace" +
            (room.room.deadlineAt?.let { "\nCloses at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))}" } ?: ""),
    ) {
        if (players.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "$finishedCount of ${players.size} finished · $completionPercent% answered",
                style = MaterialTheme.typography.bodySmall,
            )
            AnswerProgressBar(
                correct = totalCorrect,
                wrong = totalWrong,
                total = totalPossible,
                height = 10.dp,
            )
        }
    }

    SectionHeader(title = "Live Leaderboard")
    if (players.isEmpty()) {
        Text("No Players have joined yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AsyncSort.entries.forEach { choice ->
                HiveSegment(
                    text = choice.label,
                    selected = sortBy == choice,
                    onClick = { sortBy = choice },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val sorted = when (sortBy) {
            AsyncSort.POINTS -> players.sortedWith(
                compareBy<PlayerProgressView> { if (it.rank > 0) it.rank else Int.MAX_VALUE }
                    .thenByDescending { it.totalTenths }
                    .thenByDescending { it.answeredCount },
            )
            AsyncSort.PROGRESS -> players.sortedWith(
                compareByDescending<PlayerProgressView> { it.finished }
                    .thenByDescending { it.answeredCount }
                    .thenByDescending { it.totalTenths },
            )
        }
        sorted.forEach { player ->
            val isLeader = player.rank == 1 && player.totalTenths > 0
            val wrongCount = (player.answeredCount - player.correctCount).coerceAtLeast(0)
            val progressText = when {
                player.finished -> "Finished · ${player.answeredCount}/$questions"
                player.currentQuestion == null -> "Not started"
                else -> "Q${player.currentQuestion}/$questions · ${player.answeredCount} answered"
            }
            val accuracySuffix = if (player.answeredCount > 0) {
                " · ${(player.correctCount * 100) / player.answeredCount}% acc"
            } else {
                ""
            }
            SleekCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HexBadge(
                        text = if (player.rank > 0) "${player.rank}" else "–",
                        size = 32.dp,
                        color = if (isLeader) Honey else MaterialTheme.colorScheme.primaryContainer,
                        contentColor = if (isLeader) Graphite else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    HexBeeAvatar(
                        avatar = player.avatar ?: BeeAvatar.fromName(player.displayName),
                        size = 36.dp,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = player.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = progressText + accuracySuffix,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TagPill(
                        text = "${SpeedBonus.format(player.totalTenths)} pts",
                        selected = isLeader,
                    )
                }
                AnswerProgressBar(
                    correct = player.correctCount,
                    wrong = wrongCount,
                    total = questions,
                )
            }
        }
    }

    Spacer(Modifier.height(4.dp))
    HiveButton(
        text = "End Session and Show Results",
        onClick = { confirmEnd = true },
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    )

    if (confirmEnd) {
        HiveDialog(
            title = "End the session for everyone?",
            message = "Players who have not finished can no longer answer. Answers already received are kept.",
            confirmText = "End for Everyone",
            onConfirm = {
                confirmEnd = false
                onCommand(HostCommand.EndRoom)
            },
            dismissText = "Keep Open",
            onDismiss = { confirmEnd = false },
            danger = true,
        )
    }
}

/** A Player's own attempt in an Asynchronous room. */
@Composable
fun PlayerAsyncContent(
    room: RoomState,
    pending: PendingAnswer?,
    busy: Boolean,
    onAttempt: (PlayerCommand) -> Unit,
    onSubmit: (Answer) -> Unit,
    onRetry: () -> Unit,
    onTimeUp: () -> Unit,
    modifier: Modifier = Modifier,
    externalActions: Boolean = false,
    onDraftAnswer: (Answer?) -> Unit = {},
    onTap: () -> Unit = {},
    onTick: (QuestionId, Int) -> Unit = { _, _ -> },
    onPeekChange: (PeekOption?) -> Unit = {},
) {
    val attempt = room.attempt
    val live = room.live
    when {
        attempt == null || !attempt.started -> {
            SleekCard {
                Caption("Self-paced quiz", color = MaterialTheme.colorScheme.primary)
                Text(
                    "Answer the ${room.room.questionCount} questions at your own pace. A timed question's clock starts when you open it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HiveButton(
                    text = "Start quiz",
                    onClick = { onAttempt(PlayerCommand.StartAttempt) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        attempt.finished || live == null -> {
            HeroCard(
                badgeText = "COMPLETED",
                title = "Quiz Finished!",
                subtitle = "You answered ${attempt.answeredCount} of ${room.room.questionCount} questions. Results appear when the Host ends the session or the deadline passes.",
            )
        }
        else -> {
            PlayerLiveContent(
                live = live,
                pending = pending,
                onSubmit = onSubmit,
                onRetry = onRetry,
                onTimeUp = onTimeUp,
                modifier = modifier,
                hostPaced = false,
                externalActions = externalActions,
                onDraftAnswer = onDraftAnswer,
                onTap = onTap,
                onTick = onTick,
                onPeekChange = onPeekChange,
            )
            if (!externalActions) {
                val last = live.question.number == live.questionCount
                val label = if (last) "Finish" else "Next"
                Spacer(Modifier.height(8.dp))
                val sendingThis = pending?.takeIf { it.questionId == live.question.id }
                if (live.yourAnswer != null || !live.isOpen) {
                    HiveButton(
                        text = label,
                        onClick = { onAttempt(PlayerCommand.NextQuestion) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    HiveButton(
                        text = if (last) "Skip and finish" else "Skip",
                        onClick = { onAttempt(PlayerCommand.NextQuestion) },
                        enabled = !busy && sendingThis == null,
                        modifier = Modifier.fillMaxWidth(),
                        style = HiveButtonStyle.SECONDARY,
                    )
                }
            }
        }
    }
}
