package io.github.serogee.hive.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.serogee.hive.ui.theme.AnswerColors
import io.github.serogee.hive.ui.theme.AnswerTone
import io.github.serogee.hive.ui.theme.Graphite
import io.github.serogee.hive.ui.theme.Honey
import io.github.serogee.hive.ui.theme.answerColors
import io.github.serogee.hive.ui.theme.hiveColors

enum class AnswerTileState {
    IDLE,
    SELECTED,
    RIGHT,
    WRONG,
}

/** How a choice looks. [correct] is null until the correct answer is known. */
fun answerTileState(selected: Boolean, correct: Boolean?): AnswerTileState = when {
    correct == null -> if (selected) AnswerTileState.SELECTED else AnswerTileState.IDLE
    correct -> AnswerTileState.RIGHT
    selected -> AnswerTileState.WRONG
    else -> AnswerTileState.IDLE
}

/** The letter of the choice at [index]: A, B, C, and so on. */
fun choiceLetter(index: Int): String = ('A' + index % 26).toString()

/** One selectable option rendered inside [ChoiceGrid]. */
data class ChoiceOption(
    val id: String,
    val letter: String,
    val text: String,
    val state: AnswerTileState,
    val onClick: () -> Unit,
)

/** Full content of a truncated option currently being held open via [OptionPeekOverlay]. */
data class PeekOption(
    val letter: String,
    val text: String,
)

/** The letter and the check have equal room, so that the answer between them is centered. */
private val SideWidth = 36.dp

/** A choice, with its letter on the left, its text in the center, and a check or a cross on the right. */
@Composable
fun AnswerTile(
    letter: String,
    text: String,
    state: AnswerTileState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    onPeekChange: ((PeekOption?) -> Unit)? = null,
) {
    val tone = when (state) {
        AnswerTileState.RIGHT -> MaterialTheme.answerColors.right
        AnswerTileState.WRONG -> MaterialTheme.answerColors.wrong
        else -> null
    }
    val selected = state == AnswerTileState.SELECTED
    val scheme = MaterialTheme.colorScheme
    val containerColor = tone?.background ?: if (selected) scheme.primaryContainer else scheme.surface
    var truncated by remember(text, maxLines) { mutableStateOf(false) }
    val showPeek = truncated && onPeekChange != null

    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .selectable(
                selected = selected || state == AnswerTileState.WRONG,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = tone?.text ?: if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        border = BorderStroke(2.dp, tone?.border ?: if (selected) MaterialTheme.hiveColors.border else scheme.outline),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(SideWidth), contentAlignment = Alignment.CenterStart) {
                PeekBadgeOverlay(
                    showPeek = showPeek,
                    letter = letter,
                    text = text,
                    containerColor = containerColor,
                    highlighted = selected || tone != null,
                    onPeekChange = onPeekChange,
                ) {
                    HexBadge(
                        text = letter,
                        size = 34.dp,
                        color = when {
                            tone != null -> tone.chip
                            selected -> Honey
                            else -> scheme.background
                        },
                        contentColor = when {
                            tone != null -> tone.onChip
                            selected -> Graphite
                            else -> scheme.onBackground
                        },
                    )
                }
            }
            Text(
                text = text,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = maxLines,
                overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
                onTextLayout = { truncated = it.hasVisualOverflow },
            )
            Box(Modifier.width(SideWidth), contentAlignment = Alignment.CenterEnd) {
                if (tone != null) VerdictBadge(right = state == AnswerTileState.RIGHT, tone = tone)
            }
        }
    }
}

/**
 * Two-column choice tile: hex badge centered above clamped answer text, with a contrasting expand
 * arrow overlay on the badge corner shown only when [text] is truncated.
 */
@Composable
fun VerticalChoiceTile(
    letter: String,
    text: String,
    state: AnswerTileState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onPeekChange: ((PeekOption?) -> Unit)? = null,
) {
    val tone = when (state) {
        AnswerTileState.RIGHT -> MaterialTheme.answerColors.right
        AnswerTileState.WRONG -> MaterialTheme.answerColors.wrong
        else -> null
    }
    val selected = state == AnswerTileState.SELECTED
    val scheme = MaterialTheme.colorScheme
    val containerColor = tone?.background ?: if (selected) scheme.primaryContainer else scheme.surface
    var truncated by remember(text) { mutableStateOf(false) }
    val showPeek = truncated && onPeekChange != null

    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .selectable(
                selected = selected || state == AnswerTileState.WRONG,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = tone?.text ?: if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        border = BorderStroke(2.dp, tone?.border ?: if (selected) MaterialTheme.hiveColors.border else scheme.outline),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 86.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                PeekBadgeOverlay(
                    showPeek = showPeek,
                    letter = letter,
                    text = text,
                    containerColor = containerColor,
                    highlighted = selected || tone != null,
                    onPeekChange = onPeekChange,
                ) {
                    if (tone != null) {
                        VerdictBadge(right = state == AnswerTileState.RIGHT, size = 28.dp, tone = tone)
                    } else {
                        HexBadge(
                            text = letter,
                            size = 28.dp,
                            color = if (selected) Honey else scheme.background,
                            contentColor = if (selected) Graphite else scheme.onBackground,
                        )
                    }
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { truncated = it.hasVisualOverflow },
                )
            }
        }
    }
}

/**
 * Wraps a choice badge without changing its layout position, overlaying a contrasting expand arrow
 * ringed with [containerColor] when [showPeek] is true and opening [OptionPeekOverlay] on press.
 */
@Composable
private fun PeekBadgeOverlay(
    showPeek: Boolean,
    letter: String,
    text: String,
    containerColor: Color,
    highlighted: Boolean,
    onPeekChange: ((PeekOption?) -> Unit)?,
    badge: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val overlayBg = if (highlighted) scheme.onSurface else Honey
    val overlayFg = if (highlighted) scheme.surface else Graphite
    val peekModifier = if (showPeek && onPeekChange != null) {
        Modifier
            .semantics { contentDescription = "Hold to view full option" }
            .pointerInput(letter, text) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onPeekChange(PeekOption(letter, text))
                    try {
                        var pressed = true
                        while (pressed) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            pressed = event.changes.any { it.pressed }
                        }
                    } finally {
                        onPeekChange(null)
                    }
                }
            }
    } else {
        Modifier
    }

    Box(
        modifier = peekModifier,
        contentAlignment = Alignment.Center,
    ) {
        badge()
        if (showPeek) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 3.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(overlayBg)
                    .border(2.dp, containerColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.OpenInFull,
                    contentDescription = null,
                    tint = overlayFg,
                    modifier = Modifier.size(9.dp),
                )
            }
        }
    }
}

/** Renders Multiple Choice or True/False options either stacked or in two equal-height columns. */
@Composable
fun ChoiceGrid(
    options: List<ChoiceOption>,
    layout: ChoiceLayout,
    enabled: Boolean,
    onPeekChange: (PeekOption?) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (layout) {
        ChoiceLayout.STACKED -> Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                key(option.id) {
                    AnswerTile(
                        letter = option.letter,
                        text = option.text,
                        state = option.state,
                        onClick = option.onClick,
                        enabled = enabled,
                        maxLines = 2,
                        onPeekChange = onPeekChange,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        ChoiceLayout.TWO_COLUMNS -> Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.chunked(2).forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { option ->
                        key(option.id) {
                            VerticalChoiceTile(
                                letter = option.letter,
                                text = option.text,
                                state = option.state,
                                onClick = option.onClick,
                                enabled = enabled,
                                onPeekChange = onPeekChange,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Smoothly animated full-option popup shown while the user holds a truncated option's expand arrow. */
@Composable
fun OptionPeekOverlay(
    peek: PeekOption?,
    modifier: Modifier = Modifier,
) {
    var displayed by remember { mutableStateOf(peek) }
    if (peek != null) displayed = peek

    AnimatedVisibility(
        visible = peek != null,
        enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(160, easing = FastOutSlowInEasing)),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
                .padding(horizontal = 24.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            val content = displayed ?: return@Box
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateEnterExit(
                        enter = scaleIn(tween(210, easing = FastOutSlowInEasing), initialScale = 0.90f),
                        exit = scaleOut(tween(160, easing = FastOutSlowInEasing), targetScale = 0.90f),
                    ),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(2.dp, Honey),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HexBadge(
                        text = content.letter,
                        size = 34.dp,
                        color = Honey,
                        contentColor = Graphite,
                    )
                    Text(
                        text = content.text,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Clean answer text field with no label or placeholder inside — only the user's answer appears.
 * Uses Android's standard system input method.
 */
@Composable
fun CleanAnswerField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    contentDescription: String = "Your answer",
) {
    val focusManager = LocalFocusManager.current
    val borderColor = if (enabled) MaterialTheme.hiveColors.border else MaterialTheme.colorScheme.outline
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(2.dp, borderColor),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = false,
            maxLines = 4,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(Honey),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .semantics { this.contentDescription = contentDescription },
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    innerTextField()
                }
            },
        )
    }
}

/** A check for a right answer, or a cross for a wrong one. */
@Composable
fun VerdictBadge(
    right: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    tone: AnswerTone = MaterialTheme.answerColors.tone(right),
) {
    HexBadge(modifier, size, tone.chip) {
        Icon(
            imageVector = if (right) Icons.Outlined.Check else Icons.Outlined.Close,
            contentDescription = if (right) "Right answer" else "Wrong answer",
            tint = tone.onChip,
            modifier = Modifier.size(size * 0.6f),
        )
    }
}

/** A short verdict, such as Correct or Missed, with its check or cross. */
@Composable
fun VerdictTag(
    right: Boolean,
    text: String,
    modifier: Modifier = Modifier,
    tone: AnswerTone = MaterialTheme.answerColors.tone(right),
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = tone.background,
        contentColor = tone.text,
        border = BorderStroke(2.dp, tone.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VerdictBadge(right, size = 22.dp, tone = tone)
            Text(text, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** A box about a right or a wrong answer, with a check or a cross beside its caps [title]. */
@Composable
fun VerdictBox(
    right: Boolean,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tone = MaterialTheme.answerColors.tone(right)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = tone.background,
        contentColor = tone.text,
        border = BorderStroke(2.dp, tone.border),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VerdictBadge(right, size = 24.dp, tone = tone)
                Caption(title, color = tone.text)
            }
            content()
        }
    }
}

/** A box for something to notice that is neither right nor wrong. */
@Composable
fun NoteBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(2.dp, MaterialTheme.hiveColors.border),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

private fun AnswerColors.tone(right: Boolean): AnswerTone = if (right) this.right else wrong
