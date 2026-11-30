package io.github.serogee.hive.ui.review

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.serogee.hive.audio.AudioScope
import io.github.serogee.hive.audio.MusicTrack
import io.github.serogee.hive.audio.NoOpSoundCuePlayer
import io.github.serogee.hive.audio.Sfx
import io.github.serogee.hive.audio.SoundCuePlayer
import io.github.serogee.hive.core.api.correctAnswer
import io.github.serogee.hive.core.api.describe
import io.github.serogee.hive.core.editor.QuestionDraft
import io.github.serogee.hive.core.editor.StackValidation
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.Question
import io.github.serogee.hive.core.review.Outcome
import io.github.serogee.hive.core.review.Review
import io.github.serogee.hive.core.review.ReviewAttempt
import io.github.serogee.hive.core.review.ReviewMode
import io.github.serogee.hive.data.review.ReviewRepository
import io.github.serogee.hive.data.stacks.StackRepository
import io.github.serogee.hive.ui.common.AnswerInput
import io.github.serogee.hive.ui.common.AnswerTaps
import io.github.serogee.hive.ui.common.Caption
import io.github.serogee.hive.ui.common.ChoiceGrid
import io.github.serogee.hive.ui.common.ChoiceOption
import io.github.serogee.hive.ui.common.CleanAnswerField
import io.github.serogee.hive.ui.common.HeroCard
import io.github.serogee.hive.ui.common.HexBadge
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveButtonStyle
import io.github.serogee.hive.ui.common.HiveDialog
import io.github.serogee.hive.ui.common.HiveTextButton
import io.github.serogee.hive.ui.common.LocalAnswerInput
import io.github.serogee.hive.ui.common.LocalAppContainer
import io.github.serogee.hive.ui.common.LocalChoiceLayout
import io.github.serogee.hive.ui.common.MetricStatChip
import io.github.serogee.hive.ui.common.MusicToggleButton
import io.github.serogee.hive.ui.common.NoteBox
import io.github.serogee.hive.ui.common.OptionPeekOverlay
import io.github.serogee.hive.ui.common.Page
import io.github.serogee.hive.ui.common.PeekOption
import io.github.serogee.hive.ui.common.ProgressCells
import io.github.serogee.hive.ui.common.SectionHeader
import io.github.serogee.hive.ui.common.SleekCard
import io.github.serogee.hive.ui.common.TagPill
import io.github.serogee.hive.ui.common.VerdictBox
import io.github.serogee.hive.ui.common.VerdictTag
import io.github.serogee.hive.ui.common.answerTileState
import io.github.serogee.hive.ui.common.choiceLetter
import io.github.serogee.hive.ui.theme.hiveColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ReviewViewModel(
    private val attemptId: String,
    private val reviews: ReviewRepository,
    private val stacks: StackRepository,
    private val appScope: CoroutineScope,
    private val audio: SoundCuePlayer = NoOpSoundCuePlayer,
) : ViewModel() {
    private val _attempt = MutableStateFlow<ReviewAttempt?>(null)
    val attempt: StateFlow<ReviewAttempt?> = _attempt.asStateFlow()

    /** Whether the original stack still exists in My Stacks. Null while loading. */
    private val _stackExists = MutableStateFlow<Boolean?>(null)
    val stackExists: StateFlow<Boolean?> = _stackExists.asStateFlow()

    private val _stackRestored = MutableStateFlow(false)
    val stackRestored: StateFlow<Boolean> = _stackRestored.asStateFlow()

    /** Set after a retry or repeat starts, so the screen can open the new attempt. */
    private val _next = MutableStateFlow<String?>(null)
    val next: StateFlow<String?> = _next.asStateFlow()

    private val persistenceLock = Mutex()
    @Volatile
    private var abandoned = false

    init {
        viewModelScope.launch {
            val loaded = reviews.observe(attemptId).first()
            _attempt.value = loaded
            if (loaded != null) {
                stacks.observeDraft(loaded.stack.id).collect { draft ->
                    _stackExists.value = draft != null
                }
            }
        }
    }

    fun check(answer: Answer) {
        var wasCorrect: Boolean? = null
        val changed = update { current ->
            val (updated, correct) = Review.answer(current, answer)
            wasCorrect = correct
            updated
        }
        if (changed) {
            wasCorrect?.let { correct ->
                audio.playSfx(if (correct) Sfx.CORRECT else Sfx.INCORRECT, AudioScope.SOLO)
            }
        }
    }

    fun advance() {
        val before = _attempt.value ?: return
        val changed = update(Review::next)
        if (!changed) return
        val after = _attempt.value ?: return
        if (!before.isFinished && after.isFinished) {
            audio.playSfxOnce("review-finish:$attemptId", Sfx.RESULTS_FANFARE, AudioScope.SOLO)
        } else if (after.position != before.position) {
            audio.playSfx(Sfx.NEXT, AudioScope.SOLO)
        }
    }

    /** Marks the current flashcard reviewed and moves to the next card. */
    fun advanceFlashcard() {
        val before = _attempt.value ?: return
        val changed = update(Review::advanceFlashcard)
        if (!changed) return
        val after = _attempt.value ?: return
        if (!before.isFinished && after.isFinished) {
            audio.playSfxOnce("review-finish:$attemptId", Sfx.RESULTS_FANFARE, AudioScope.SOLO)
        } else if (after.position != before.position) {
            audio.playSfx(Sfx.NEXT, AudioScope.SOLO)
        }
    }

    fun previous() = update(Review::previous)

    fun mark(gotIt: Boolean) {
        val before = _attempt.value ?: return
        val changed = update { Review.mark(it, gotIt) }
        if (!changed) return
        val after = _attempt.value ?: return
        if (!before.isFinished && after.isFinished) {
            audio.playSfxOnce("review-finish:$attemptId", Sfx.RESULTS_FANFARE, AudioScope.SOLO)
        } else {
            audio.playSfx(if (gotIt) Sfx.CORRECT else Sfx.INCORRECT, AudioScope.SOLO)
        }
    }

    fun abandon(onDone: () -> Unit) = viewModelScope.launch {
        abandoned = true
        withContext(NonCancellable) {
            persistenceLock.withLock {
                reviews.abandon(attemptId)
            }
        }
        onDone()
    }

    fun retry() = viewModelScope.launch {
        val current = _attempt.value ?: return@launch
        _next.value = reviews.retry(current).id
    }

    /** Replays using the latest saved version of the stack when it still exists and is valid. */
    fun repeat() = viewModelScope.launch {
        val current = _attempt.value ?: return@launch
        val latest = stacks.draft(current.stack.id)?.let(StackValidation::toSnapshot) ?: current.stack
        _next.value = reviews.start(latest, current.settings).id
    }

    /** Restores a deleted stack from this review's saved snapshot back into My Stacks. */
    fun restoreStack() = viewModelScope.launch {
        val current = _attempt.value ?: return@launch
        withContext(NonCancellable) { stacks.restore(current.stack) }
        _stackRestored.value = true
    }

    /**
     * Applies a change and saves it on appScope so exiting right after answering never drops it.
     * Serialized with [abandon] via [persistenceLock] so rapid taps never persist out of order and
     * an in-flight save can never resurrect an abandoned review.
     */
    private fun update(change: (ReviewAttempt) -> ReviewAttempt): Boolean {
        if (abandoned) return false
        val current = _attempt.value ?: return false
        val updated = change(current)
        _attempt.value = updated
        appScope.launch {
            persistenceLock.withLock {
                if (!abandoned) reviews.save(_attempt.value ?: updated)
            }
        }
        return true
    }
}

@Composable
fun ReviewScreen(attemptId: String, onOpenAttempt: (String) -> Unit, onExit: () -> Unit) {
    val container = LocalAppContainer.current
    val viewModel = viewModel(key = attemptId) {
        ReviewViewModel(attemptId, container.reviews, container.stacks, container.appScope, container.audio)
    }
    val attempt by viewModel.attempt.collectAsStateWithLifecycle()
    val stackExists by viewModel.stackExists.collectAsStateWithLifecycle()
    val stackRestored by viewModel.stackRestored.collectAsStateWithLifecycle()
    val next by viewModel.next.collectAsStateWithLifecycle()
    val musicState by container.audio.musicState.collectAsStateWithLifecycle()
    var confirmAbandon by rememberSaveable { mutableStateOf(false) }
    var peekOption by remember { mutableStateOf<PeekOption?>(null) }

    val sessionKey = "review:$attemptId"
    val musicOn = musicState.isMusicEnabled(sessionKey, AudioScope.SOLO)

    DisposableEffect(sessionKey) {
        onDispose { container.audio.clearSessionMusic(sessionKey) }
    }
    LaunchedEffect(next) { next?.let(onOpenAttempt) }

    val current = attempt ?: return
    val isQuiz = current.settings.mode == ReviewMode.QUIZ
    val mode = if (isQuiz) "Quiz Review" else "Flashcard Review"
    val question = current.current
    val finished = current.isFinished || question == null
    val desiredTrack = if (finished) null else MusicTrack.QUIZ
    LaunchedEffect(sessionKey, desiredTrack) {
        container.audio.setSessionMusic(sessionKey, AudioScope.SOLO, desiredTrack)
    }
    val answered = current.answeredCount
    val progress = if (current.order.isNotEmpty()) answered.toFloat() / current.order.size.toFloat() else 0f

    // Hoisted per-card state so the bottom bar stays pinned at the bottom of the screen.
    val cardKey = question?.id?.value.orEmpty()
    val outcome = question?.let { current.outcomeOf(it.id) }
    val savedAnswer = question?.let { current.answerOf(it.id) }
    val checked = outcome != null
    var typed by rememberSaveable(cardKey) { mutableStateOf("") }
    var choice by rememberSaveable(cardKey) { mutableStateOf<String?>(null) }
    var truth by rememberSaveable(cardKey) { mutableStateOf<Boolean?>(null) }
    var showChoices by rememberSaveable(cardKey) { mutableStateOf(false) }
    var flipped by rememberSaveable(cardKey) { mutableStateOf(false) }
    var guess by rememberSaveable(cardKey) { mutableStateOf("") }

    // Clear any open peek overlay when moving between cards.
    LaunchedEffect(cardKey) { peekOption = null }

    val input = LocalAnswerInput.current
    val choiceLayout = LocalChoiceLayout.current
    val typing = question != null && (current.settings.preferTyping || question is Question.Identification)
    val draftAnswer: Answer? = if (question != null) {
        when {
            typing -> typed.trim().takeIf { it.isNotEmpty() }?.let { Answer.Text(it) }
            question is Question.MultipleChoice -> question.choices.firstOrNull { it.id.value == choice }?.let { Answer.SelectedChoice(it.id) }
            question is Question.TrueFalse -> truth?.let { Answer.TrueFalse(it) }
            else -> null
        }
    } else {
        null
    }

    val bottomBar: (@Composable () -> Unit)? = if (finished) {
        null
    } else if (isQuiz) {
        {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (current.order.size > 1) {
                    HiveButton(
                        text = "Previous",
                        onClick = viewModel::previous,
                        enabled = current.canGoPrevious,
                        style = HiveButtonStyle.SECONDARY,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (!checked) {
                    if (typing || input != AnswerInput.LOCK_ON_TAP) {
                        HiveButton(
                            text = "Confirm",
                            onClick = { draftAnswer?.let(viewModel::check) },
                            enabled = draftAnswer != null,
                        )
                    }
                } else {
                    HiveButton(
                        text = if (current.position == current.order.lastIndex) "Finish" else "Next",
                        onClick = viewModel::advance,
                    )
                }
            }
        }
    } else {
        // Flashcard bottom bar: Previous + Next (or Finish), no Reveal answer / Got it / Review again.
        {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (current.order.size > 1) {
                    HiveButton(
                        text = "Previous",
                        onClick = viewModel::previous,
                        enabled = current.canGoPrevious,
                        style = HiveButtonStyle.SECONDARY,
                    )
                }
                Spacer(Modifier.weight(1f))
                HiveButton(
                    text = if (current.position == current.order.lastIndex) "Finish" else "Next",
                    onClick = viewModel::advanceFlashcard,
                )
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Page(
            title = current.stack.title.ifBlank { "Untitled stack" },
            subtitle = if (finished) mode else null,
            action = {
                if (finished) {
                    HiveTextButton("Done", onClick = onExit)
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (musicState.isMusicAvailable(AudioScope.SOLO)) {
                            MusicToggleButton(
                                musicOn = musicOn,
                                onToggle = { container.audio.toggleSessionMusic(sessionKey, AudioScope.SOLO) },
                                framed = false,
                            )
                        }
                        TopBarActionPill(
                            icon = Icons.AutoMirrored.Outlined.ExitToApp,
                            label = "Leave",
                            tint = MaterialTheme.colorScheme.error,
                            onClick = { confirmAbandon = true },
                        )
                        TopBarActionPill(
                            icon = Icons.Outlined.Pause,
                            label = "Pause",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = onExit,
                        )
                    }
                }
            },
            bottomBar = bottomBar,
            scrollable = finished,
            imeAware = !finished && (if (isQuiz) typing else current.settings.preferTyping),
        ) {
            if (stackExists == false) {
                SleekCard {
                    Text(
                        text = "Original stack was deleted",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = "This review uses its saved copy. Restore the stack to add it back to My Stacks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HiveButton(
                        text = "Restore stack",
                        onClick = viewModel::restoreStack,
                        style = HiveButtonStyle.SECONDARY,
                    )
                }
            } else if (stackRestored) {
                NoteBox {
                    Text("Stack restored to My Stacks.", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (finished) {
                ReviewSummary(
                    attempt = current,
                    stackDeleted = stackExists == false,
                    onRetry = viewModel::retry,
                    onRepeat = viewModel::repeat,
                    onRestore = viewModel::restoreStack,
                    onExit = onExit,
                )
                return@Page
            }

            // Progress strip
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val step = if (isQuiz) "Question" else "Card"
                    Caption("$step ${current.position + 1} of ${current.order.size}", color = MaterialTheme.colorScheme.primary)
                    Caption(
                        if (isQuiz) {
                            "$answered/${current.order.size} answered · ${(progress * 100).toInt()}%"
                        } else {
                            if (flipped) "Answer shown" else "Tap card to flip"
                        },
                    )
                }
                ProgressCells(
                    done = if (isQuiz) answered else (current.position + 1),
                    total = current.order.size,
                )
            }

            val activeQuestion = question ?: return@Page
            if (isQuiz) {
                QuizStage(
                    question = activeQuestion,
                    preferTyping = current.settings.preferTyping,
                    choiceLayout = choiceLayout,
                    outcome = outcome,
                    savedAnswer = savedAnswer,
                    typed = typed,
                    onTypedChange = { typed = it },
                    choice = choice,
                    onChoiceChange = { choice = it },
                    truth = truth,
                    onTruthChange = { truth = it },
                    showChoices = showChoices,
                    onToggleChoices = { showChoices = !showChoices },
                    onTap = { container.audio.playSfx(Sfx.TAP, AudioScope.SOLO) },
                    onCheck = viewModel::check,
                    onPeekChange = { peekOption = it },
                    modifier = Modifier.weight(1f),
                )
            } else {
                FlashCardStage(
                    question = activeQuestion,
                    preferTyping = current.settings.preferTyping,
                    flipped = flipped,
                    onToggleFlip = {
                        flipped = !flipped
                        container.audio.playSfx(Sfx.FLIP, AudioScope.SOLO)
                    },
                    guess = guess,
                    onGuessChange = { guess = it },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        OptionPeekOverlay(peek = peekOption)
    }

    if (confirmAbandon) {
        HiveDialog(
            title = "Leave this review?",
            message = "Your progress in this review session will be deleted.",
            confirmText = "Leave",
            onConfirm = {
                confirmAbandon = false
                viewModel.abandon(onExit)
            },
            dismissText = "Stay",
            onDismiss = { confirmAbandon = false },
            danger = true,
        )
    }
}

@Composable
private fun TopBarActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
        }
    }
}

/**
 * Variation B Quiz layout: framed middle-aligned question stage taking the remaining vertical
 * space, with choices (Stacked or Two Columns) or a clean blank answer field anchored at the bottom.
 */
@Composable
private fun QuizStage(
    question: Question,
    preferTyping: Boolean,
    choiceLayout: io.github.serogee.hive.ui.common.ChoiceLayout,
    outcome: Outcome?,
    savedAnswer: Answer?,
    typed: String,
    onTypedChange: (String) -> Unit,
    choice: String?,
    onChoiceChange: (String) -> Unit,
    truth: Boolean?,
    onTruthChange: (Boolean) -> Unit,
    showChoices: Boolean,
    onToggleChoices: () -> Unit,
    onTap: () -> Unit,
    onCheck: (Answer) -> Unit,
    onPeekChange: (PeekOption?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val key = question.id.value
    val checked = outcome != null
    val input = LocalAnswerInput.current
    val taps = remember(key, input) { AnswerTaps(input) }

    val shownTyped = (savedAnswer as? Answer.Text)?.text ?: typed
    val shownChoice = (savedAnswer as? Answer.SelectedChoice)?.choiceId?.value ?: choice
    val shownTruth = (savedAnswer as? Answer.TrueFalse)?.value ?: truth
    val typing = preferTyping || question is Question.Identification

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Framed middle-aligned Question Stage filling remaining space above choices/input.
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TagPill(text = question.typeLabel(), selected = false)
                        TagPill(
                            text = if (question.points == 1) "1 pt" else "${question.points} pts",
                            selected = true,
                        )
                    }
                    Text(
                        text = question.prompt,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    if (typing && question is Question.MultipleChoice) {
                        HiveTextButton(if (showChoices) "Hide choices" else "Show choices", onClick = onToggleChoices)
                        if (showChoices) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                question.choices.forEach {
                                    Text("• ${it.text}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (checked) {
                        Spacer(Modifier.height(2.dp))
                        AnswerFeedback(question, correct = outcome == Outcome.CORRECT)
                    }
                }
            }
        }

        // Bottom-anchored answer controls
        if (typing) {
            CleanAnswerField(
                value = shownTyped,
                onValueChange = { onTypedChange(it.take(QuestionDraft.MAX_ANSWER_LENGTH)) },
                enabled = !checked,
            )
        } else {
            val options = when (question) {
                is Question.MultipleChoice -> question.choices.mapIndexed { index, option ->
                    ChoiceOption(
                        id = option.id.value,
                        letter = choiceLetter(index),
                        text = option.text,
                        state = answerTileState(
                            selected = shownChoice == option.id.value,
                            correct = if (checked) option.id == question.correctChoiceId else null,
                        ),
                        onClick = {
                            onChoiceChange(option.id.value)
                            if (taps.locksIn(option.id.value, SystemClock.uptimeMillis())) {
                                onCheck(Answer.SelectedChoice(option.id))
                            } else {
                                onTap()
                            }
                        },
                    )
                }
                is Question.TrueFalse -> listOf(true, false).map { value ->
                    ChoiceOption(
                        id = "$value",
                        letter = if (value) "T" else "F",
                        text = if (value) "True" else "False",
                        state = answerTileState(
                            selected = shownTruth == value,
                            correct = if (checked) value == question.answer else null,
                        ),
                        onClick = {
                            onTruthChange(value)
                            if (taps.locksIn("$value", SystemClock.uptimeMillis())) {
                                onCheck(Answer.TrueFalse(value))
                            } else {
                                onTap()
                            }
                        },
                    )
                }
                is Question.Identification -> emptyList()
            }
            ChoiceGrid(
                options = options,
                layout = choiceLayout,
                enabled = !checked,
                onPeekChange = onPeekChange,
            )
        }
    }
}

/**
 * Variation A Flashcard: constant-size clickable 3D Y-axis flip card where the question stays in
 * the exact same centered position on both front and back faces.
 */
@Composable
private fun FlashCardStage(
    question: Question,
    preferTyping: Boolean,
    flipped: Boolean,
    onToggleFlip: () -> Unit,
    guess: String,
    onGuessChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotation by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
        label = "flashcard-flip",
    )
    val density = LocalDensity.current.density
    val showingBack = rotation > 90f

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .graphicsLayer {
                        rotationY = rotation
                        cameraDistance = 12f * density
                    }
                    .clip(MaterialTheme.shapes.large)
                    .clickable(onClick = onToggleFlip),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(2.dp, MaterialTheme.hiveColors.border),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (showingBack) rotationY = 180f
                        }
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Top zone (fixed proportion on both faces so the question never shifts position).
                    Box(
                        modifier = Modifier
                            .weight(0.56f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TagPill(text = question.typeLabel(), selected = false)
                            Text(
                                text = question.prompt,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Bottom zone (fixed proportion matching front & back).
                    Box(
                        modifier = Modifier
                            .weight(0.44f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!showingBack) {
                            Caption(
                                text = "Tap card to flip",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Caption("Answer", color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = question.describe(question.correctAnswer()),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center,
                                )
                                (question as? Question.Identification)?.acceptedAlternatives?.takeIf { it.isNotEmpty() }?.let {
                                    Text(
                                        text = "Also accepted: ${it.joinToString(", ")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                question.explanation?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (preferTyping) {
            CleanAnswerField(
                value = guess,
                onValueChange = { onGuessChange(it.take(QuestionDraft.MAX_ANSWER_LENGTH)) },
                enabled = !flipped,
            )
        }
    }
}

/** Shows the correct answer and explanation. [correct] is null on flashcards, which have no verdict. */
@Composable
private fun AnswerFeedback(question: Question, correct: Boolean?) {
    val details: @Composable ColumnScope.() -> Unit = {
        Text(
            "Answer: ${question.describe(question.correctAnswer())}",
            style = MaterialTheme.typography.titleSmall,
        )
        (question as? Question.Identification)?.acceptedAlternatives?.takeIf { it.isNotEmpty() }?.let {
            Text("Also accepted: ${it.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
        }
        question.explanation?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    if (correct == null) {
        NoteBox(content = details)
    } else {
        VerdictBox(right = correct, title = if (correct) "Correct" else "Incorrect", content = details)
    }
}

@Composable
private fun ReviewSummary(
    attempt: ReviewAttempt,
    stackDeleted: Boolean,
    onRetry: () -> Unit,
    onRepeat: () -> Unit,
    onRestore: () -> Unit,
    onExit: () -> Unit,
) {
    val quiz = attempt.settings.mode == ReviewMode.QUIZ
    val retry = attempt.toRetry.size
    val total = attempt.order.size
    val correct = attempt.correctCount
    val reviewed = attempt.answeredCount
    val percent = if (total > 0) (correct * 100 / total) else 0

    if (quiz) {
        HeroCard(
            badgeText = "REVIEW COMPLETED",
            title = "$percent% Mastery",
            subtitle = "$correct of $total questions answered correctly",
            buttonText = if (retry > 0) "Retry missed" else "Repeat all",
            onButtonClick = if (retry > 0) onRetry else onRepeat,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetricStatChip(
                value = "$correct",
                label = "correct\nanswers",
                modifier = Modifier.weight(1f),
            )
            MetricStatChip(
                value = "$retry",
                label = "questions\nto review",
                modifier = Modifier.weight(1f),
            )
            MetricStatChip(
                value = "$total",
                label = "total\nquestions",
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        HeroCard(
            badgeText = "FLASHCARDS COMPLETED",
            title = "$reviewed of $total",
            subtitle = if (total == 1) "card reviewed" else "cards reviewed",
            buttonText = "Repeat stack",
            onButtonClick = onRepeat,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HiveButton(
            text = if (stackDeleted) "Replay saved copy" else "Repeat stack",
            onClick = onRepeat,
            modifier = Modifier.weight(1f),
        )
        if (stackDeleted) {
            HiveButton(
                text = "Restore stack",
                onClick = onRestore,
                modifier = Modifier.weight(1f),
                style = HiveButtonStyle.SECONDARY,
            )
        } else {
            HiveButton(
                text = "Done",
                onClick = onExit,
                modifier = Modifier.weight(1f),
                style = HiveButtonStyle.SECONDARY,
            )
        }
    }

    SectionHeader(title = "Breakdown")

    attempt.order.forEachIndexed { index, id ->
        val question = attempt.stack.questions.firstOrNull { it.id == id } ?: return@forEachIndexed
        val outcome = attempt.outcomeOf(id)
        val isGood = outcome == Outcome.CORRECT || outcome == Outcome.GOT_IT

        SleekCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HexBadge("${index + 1}")
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        question.prompt,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (quiz) {
                        val mark = when (outcome) {
                            Outcome.CORRECT -> "Correct"
                            Outcome.INCORRECT -> "Missed"
                            Outcome.GOT_IT -> "Got it"
                            Outcome.REVIEW_AGAIN -> "Review again"
                            null -> "Skipped"
                        }
                        VerdictTag(right = isGood, text = mark)
                    } else {
                        Text(
                            text = question.describe(question.correctAnswer()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

private fun Question.typeLabel() = when (this) {
    is Question.MultipleChoice -> "Multiple choice"
    is Question.TrueFalse -> "True or False"
    is Question.Identification -> "Identification"
}
