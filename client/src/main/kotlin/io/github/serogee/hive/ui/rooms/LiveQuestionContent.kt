package io.github.serogee.hive.ui.rooms

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.LiveQuestion
import io.github.serogee.hive.core.api.PlayerQuestion
import io.github.serogee.hive.core.api.describe
import io.github.serogee.hive.core.editor.QuestionDraft
import io.github.serogee.hive.core.engine.SpeedBonus
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.ParticipantId
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.ui.common.AnswerInput
import io.github.serogee.hive.ui.common.AnswerProgressBar
import io.github.serogee.hive.ui.common.AnswerTaps
import io.github.serogee.hive.ui.common.AnswerTile
import io.github.serogee.hive.ui.common.Caption
import io.github.serogee.hive.ui.common.ChoiceGrid
import io.github.serogee.hive.ui.common.ChoiceOption
import io.github.serogee.hive.ui.common.CleanAnswerField
import io.github.serogee.hive.ui.common.HexBadge
import io.github.serogee.hive.ui.common.HexBeeAvatar
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveButtonStyle
import io.github.serogee.hive.ui.common.HiveDialog
import io.github.serogee.hive.ui.common.LocalAnswerInput
import io.github.serogee.hive.ui.common.LocalChoiceLayout
import io.github.serogee.hive.ui.common.NoteBox
import io.github.serogee.hive.ui.common.PeekOption
import io.github.serogee.hive.ui.common.SleekCard
import io.github.serogee.hive.ui.common.TagPill
import io.github.serogee.hive.ui.common.VerdictBox
import io.github.serogee.hive.ui.common.answerTileState
import io.github.serogee.hive.ui.common.choiceLetter
import io.github.serogee.hive.ui.theme.Graphite
import io.github.serogee.hive.ui.theme.Honey
import io.github.serogee.hive.ui.theme.answerColors
import io.github.serogee.hive.ui.theme.hiveColors
import kotlinx.coroutines.delay

@Composable
private fun QuestionHeader(
    live: LiveQuestion,
    onTimeUp: () -> Unit,
    onTick: (QuestionId, Int) -> Unit = { _, _ -> },
) {
    val question = live.question
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TagPill(text = "QUESTION ${question.number} OF ${live.questionCount}", selected = true)
        TagPill(text = question.typeLabel(), selected = false)
        TagPill(text = if (question.points == 1) "1 pt" else "${question.points} pts", selected = false)
    }
    Countdown(live, onTimeUp, onTick)
    Text(
        question.prompt,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * Shows the time left. The room server's clock is the authority, so the countdown corrects for the
 * difference between this phone's clock and the server's.
 */
@Composable
private fun Countdown(
    live: LiveQuestion,
    onTimeUp: () -> Unit,
    onTick: (QuestionId, Int) -> Unit = { _, _ -> },
) {
    val closesAt = live.closesAt ?: return
    if (!live.isOpen) return
    val offset = remember(live.serverTime) { live.serverTime - System.currentTimeMillis() }
    val left by produceState(initialValue = closesAt - live.serverTime, closesAt, offset) {
        while (true) {
            value = closesAt - (System.currentTimeMillis() + offset)
            if (value <= 0) break
            delay(250)
        }
    }
    LaunchedEffect(left <= 0) { if (left <= 0) onTimeUp() }
    val seconds = ((left + 999) / 1000).coerceAtLeast(0)
    LaunchedEffect(live.question.id, seconds) {
        if (seconds in 1..5) onTick(live.question.id, seconds.toInt())
    }
    Text(
        (if (seconds > 0) "Time left: $seconds s" else "Time is up").uppercase(),
        style = MaterialTheme.typography.headlineSmall,
        color = if (seconds <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun RevealedAnswer(live: LiveQuestion) {
    val correct = live.correctAnswer ?: return
    VerdictBox(right = true, title = "Correct answer") {
        Text(
            live.question.describe(correct),
            style = MaterialTheme.typography.titleSmall,
        )
        live.explanation?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Whether [answer] is the correct one, or null until the room shows the correct answer. */
private fun LiveQuestion.isCorrect(answer: Answer): Boolean? = correctAnswer?.let { it == answer }

@Composable
fun HostLiveContent(
    live: LiveQuestion,
    busy: Boolean,
    onCommand: (HostCommand) -> Unit,
    onTimeUp: () -> Unit,
    onTick: (QuestionId, Int) -> Unit = { _, _ -> },
) {
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    val isLast = live.question.number == live.questionCount
    val waiting = (live.playerCount - live.answeredCount).coerceAtLeast(0)

    SleekCard(active = true) {
        QuestionHeader(live, onTimeUp, onTick)
        (live.question as? PlayerQuestion.MultipleChoice)?.choices?.forEachIndexed { index, option ->
            AnswerTile(
                letter = choiceLetter(index),
                text = option.text,
                state = answerTileState(selected = false, correct = live.isCorrect(Answer.SelectedChoice(option.id))),
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            "${live.answeredCount} of ${live.playerCount} Players answered",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        RevealedAnswer(live)

        Spacer(Modifier.height(4.dp))
        if (live.isOpen) {
            HiveButton(
                text = "Close Question",
                onClick = { if (waiting > 0) confirm = CLOSE else onCommand(HostCommand.CloseQuestion) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text("Answers are locked. Discuss, then continue.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (isLast) {
                HiveButton(
                    text = "End Quiz and Show Results",
                    onClick = { onCommand(HostCommand.EndRoom) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                HiveButton(
                    text = "Next Question",
                    onClick = { onCommand(HostCommand.NextQuestion) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (!(isLast && !live.isOpen)) {
            HiveButton(
                text = "End Quiz for Everyone",
                onClick = { confirm = END },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                style = HiveButtonStyle.DANGER,
            )
        }
    }

    when (confirm) {
        CLOSE -> HiveDialog(
            title = "Close this question?",
            message = if (waiting == 1) "1 Player has not answered yet." else "$waiting Players have not answered yet.",
            confirmText = "Close Question",
            onConfirm = {
                confirm = null
                onCommand(HostCommand.CloseQuestion)
            },
            dismissText = "Keep Open",
            onDismiss = { confirm = null },
        )
        END -> HiveDialog(
            title = "End the quiz for everyone?",
            message = "Players can no longer answer. Answers already received are kept.",
            confirmText = "End for Everyone",
            onConfirm = {
                confirm = null
                onCommand(HostCommand.EndRoom)
            },
            dismissText = "Continue Quiz",
            onDismiss = { confirm = null },
            danger = true,
        )
    }
}

/** Live standings shown on the Standings tab once a Discussion question closes. */
@Composable
fun DiscussionStandingsContent(
    live: LiveQuestion,
    youId: ParticipantId,
    isHost: Boolean,
    busy: Boolean,
    onCommand: (HostCommand) -> Unit,
    scrollable: Boolean,
    modifier: Modifier = Modifier,
) {
    val isLast = live.question.number == live.questionCount
    val answers = MaterialTheme.answerColors
    val containerModifier = if (scrollable) {
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    } else {
        modifier.fillMaxWidth()
    }

    Column(
        modifier = containerModifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Caption("Standings after Question ${live.question.number} of ${live.questionCount}")
        live.standings.forEach { entry ->
            val isFirst = entry.rank == 1 && entry.totalTenths > 0
            val isMe = entry.participantId == youId
            val wrongCount = (entry.answeredCount - entry.correctCount).coerceAtLeast(0)
            val rankChange = entry.previousRank?.let { it - entry.rank } ?: 0
            val deltaText = when {
                rankChange > 0 -> "▲$rankChange"
                rankChange < 0 -> "▼${-rankChange}"
                else -> null
            }
            val lastGain = if (entry.lastPointsTenths > 0) " · +${SpeedBonus.format(entry.lastPointsTenths)} pts" else ""
            SleekCard(active = isMe) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = entry.displayName + if (isMe) " (you)" else "",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isMe) FontWeight.Bold else FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (deltaText != null) {
                                Text(
                                    text = deltaText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (rankChange > 0) answers.right.text else answers.wrong.text,
                                )
                            }
                        }
                        Text(
                            text = "${entry.correctCount}/${live.question.number} correct$lastGain",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TagPill(
                        text = "${SpeedBonus.format(entry.totalTenths)} pts",
                        selected = isFirst,
                    )
                }
                AnswerProgressBar(
                    correct = entry.correctCount,
                    wrong = wrongCount,
                    total = live.questionCount,
                )
            }
        }
        if (isHost) {
            Spacer(Modifier.height(4.dp))
            HiveButton(
                text = if (isLast) "End Quiz and Show Results" else "Next Question",
                onClick = { onCommand(if (isLast) HostCommand.EndRoom else HostCommand.NextQuestion) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun PlayerLiveContent(
    live: LiveQuestion,
    pending: PendingAnswer?,
    onSubmit: (Answer) -> Unit,
    onRetry: () -> Unit,
    onTimeUp: () -> Unit,
    modifier: Modifier = Modifier,
    /** False in an Asynchronous room, where the Player moves on without the Host. */
    hostPaced: Boolean = true,
    /** When true, the caller renders Confirm / Send again in a pinned bottom bar instead of inside the card. */
    externalActions: Boolean = false,
    onDraftAnswer: (Answer?) -> Unit = {},
    onTap: () -> Unit = {},
    onTick: (QuestionId, Int) -> Unit = { _, _ -> },
    onPeekChange: (PeekOption?) -> Unit = {},
) {
    val question = live.question
    val received = live.yourAnswer
    var choice by rememberSaveable(question.id.value) { mutableStateOf<String?>(null) }
    var truth by rememberSaveable(question.id.value) { mutableStateOf<Boolean?>(null) }
    var text by rememberSaveable(question.id.value) { mutableStateOf("") }
    val sendingThis = pending?.takeIf { it.questionId == question.id }
    val locked = received != null || sendingThis != null || !live.isOpen
    val input = LocalAnswerInput.current
    val choiceLayout = LocalChoiceLayout.current
    val taps = remember(question.id, input) { AnswerTaps(input) }

    val answer: Answer? = when (question) {
        is PlayerQuestion.MultipleChoice -> choice?.let { id -> question.choices.firstOrNull { it.id.value == id } }
            ?.let { Answer.SelectedChoice(it.id) }
        is PlayerQuestion.TrueFalse -> truth?.let { Answer.TrueFalse(it) }
        is PlayerQuestion.Identification -> text.trim().takeIf { it.isNotEmpty() }?.let { Answer.Text(it) }
    }
    LaunchedEffect(question.id, answer) { onDraftAnswer(answer) }

    key(question.id.value) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val maxChoicesHeight = (maxHeight * 0.60f).coerceAtLeast(120.dp)
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Framed middle-aligned question stage filling remaining vertical space.
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(2.dp, MaterialTheme.hiveColors.border),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TagPill(text = "QUESTION ${question.number} OF ${live.questionCount}", selected = true)
                                TagPill(text = question.typeLabel(), selected = false)
                                TagPill(text = if (question.points == 1) "1 pt" else "${question.points} pts", selected = false)
                            }
                            Countdown(live, onTimeUp, onTick)
                            Text(
                                text = question.prompt,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            when {
                                received != null -> NoteBox {
                                    Text("✓ Answer received by server", style = MaterialTheme.typography.titleMedium)
                                }
                                sendingThis?.failed == true -> {
                                    Text(
                                        "Not sent yet. Check your connection.",
                                        color = MaterialTheme.colorScheme.error,
                                        textAlign = TextAlign.Center,
                                    )
                                    if (!externalActions) {
                                        HiveButton(
                                            text = "Send again",
                                            onClick = onRetry,
                                        )
                                    }
                                }
                                sendingThis != null -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    Text("Sending answer...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                !live.isOpen -> Text(
                                    "This question is closed.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            if (!live.isOpen && hostPaced) {
                                Text(
                                    "Wait for the Host to continue.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            RevealedAnswer(live)
                        }
                    }
                }

                // Bottom-anchored choices or clean system-keyboard typing box.
                when (question) {
                    is PlayerQuestion.MultipleChoice -> {
                        val selected = (received?.answer as? Answer.SelectedChoice)?.choiceId?.value ?: choice
                        ChoiceGrid(
                            options = question.choices.mapIndexed { index, option ->
                                ChoiceOption(
                                    id = option.id.value,
                                    letter = choiceLetter(index),
                                    text = option.text,
                                    state = answerTileState(
                                        selected = selected == option.id.value,
                                        correct = live.isCorrect(Answer.SelectedChoice(option.id)),
                                    ),
                                    onClick = {
                                        choice = option.id.value
                                        if (taps.locksIn(option.id.value, SystemClock.uptimeMillis())) {
                                            onSubmit(Answer.SelectedChoice(option.id))
                                        } else {
                                            onTap()
                                        }
                                    },
                                )
                            },
                            layout = choiceLayout,
                            enabled = !locked,
                            onPeekChange = onPeekChange,
                            modifier = Modifier
                                .heightIn(max = maxChoicesHeight)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                    is PlayerQuestion.TrueFalse -> {
                        val selected = (received?.answer as? Answer.TrueFalse)?.value ?: truth
                        ChoiceGrid(
                            options = listOf(true, false).map { value ->
                                ChoiceOption(
                                    id = "$value",
                                    letter = if (value) "T" else "F",
                                    text = if (value) "True" else "False",
                                    state = answerTileState(
                                        selected = selected == value,
                                        correct = live.isCorrect(Answer.TrueFalse(value)),
                                    ),
                                    onClick = {
                                        truth = value
                                        if (taps.locksIn("$value", SystemClock.uptimeMillis())) {
                                            onSubmit(Answer.TrueFalse(value))
                                        } else {
                                            onTap()
                                        }
                                    },
                                )
                            },
                            layout = choiceLayout,
                            enabled = !locked,
                            onPeekChange = onPeekChange,
                            modifier = Modifier
                                .heightIn(max = maxChoicesHeight)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                    is PlayerQuestion.Identification -> CleanAnswerField(
                        value = (received?.answer as? Answer.Text)?.text ?: text,
                        onValueChange = { text = it.take(QuestionDraft.MAX_ANSWER_LENGTH) },
                        enabled = !locked,
                    )
                }

                if (received == null && sendingThis == null && live.isOpen) {
                    when {
                        question !is PlayerQuestion.Identification && input == AnswerInput.LOCK_ON_TAP -> Text(
                            "Your first tap is your answer.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        !externalActions -> HiveButton(
                            text = "Confirm",
                            onClick = { answer?.let(onSubmit) },
                            enabled = answer != null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

private fun PlayerQuestion.typeLabel() = when (this) {
    is PlayerQuestion.MultipleChoice -> "Multiple choice"
    is PlayerQuestion.TrueFalse -> "True or False"
    is PlayerQuestion.Identification -> "Identification"
}

private const val CLOSE = "close"
private const val END = "end"
