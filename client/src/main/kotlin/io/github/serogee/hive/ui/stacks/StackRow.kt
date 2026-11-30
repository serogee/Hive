package io.github.serogee.hive.ui.stacks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.hive.data.stacks.StackSummary
import io.github.serogee.hive.ui.accounts.historyDate
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveButtonStyle
import io.github.serogee.hive.ui.theme.HEXAGON_RATIO
import io.github.serogee.hive.ui.theme.HexagonShape
import io.github.serogee.hive.ui.theme.Honey
import io.github.serogee.hive.ui.theme.hiveColors
import java.time.LocalDate
import java.time.ZoneId

private val LightBackHexFill = Color(0xFFF1F2EC)

/** Number of fanned background hexagon layers shown behind the front card based on stack size. */
internal fun stackLayerCount(questionCount: Int): Int = when {
    questionCount <= 1 -> 0
    questionCount <= 5 -> 1
    else -> 2
}

/** Single-line subtitle for a stack row: its description when set, otherwise its last edited day. */
internal fun stackSubtitle(
    stack: StackSummary,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
): String {
    val trimmed = stack.description.trim()
    return trimmed.ifEmpty { "Edited ${historyDate(stack.updatedAt, zone, today)}" }
}

/**
 * Fanned stack of rounded hexagons displaying the card count once as `×N` so stack rows do not
 * duplicate the question count in text.
 */
@Composable
fun FannedHexStackBadge(
    count: Int,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
) {
    val layers = stackLayerCount(count)
    val hexHeight = size * 0.78f
    val hexWidth = hexHeight * HEXAGON_RATIO
    val borderColor = MaterialTheme.hiveColors.border
    val middleFill = if (MaterialTheme.hiveColors.isDark) MaterialTheme.hiveColors.solid else LightBackHexFill
    val density = LocalDensity.current
    val backOffsetX = with(density) { (-size * 0.11f).toPx() }
    val middleOffsetX = with(density) { (size * 0.095f).toPx() }
    val backOffsetY = with(density) { (-size * 0.015f).toPx() }
    val compact = size < 54.dp
    val fontSize = when {
        count >= 100 -> if (compact) 11.sp else 12.sp
        count >= 10 -> if (compact) 13.sp else 14.sp
        else -> if (compact) 15.sp else 16.sp
    }

    Box(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = if (count == 1) "1 question" else "$count questions" },
        contentAlignment = Alignment.Center,
    ) {
        if (layers >= 2) {
            Box(
                modifier = Modifier
                    .size(width = hexWidth, height = hexHeight)
                    .graphicsLayer {
                        translationX = backOffsetX
                        translationY = backOffsetY
                        rotationZ = -14f
                    }
                    .clip(HexagonShape)
                    .background(Honey)
                    .border(1.5.dp, borderColor, HexagonShape),
            )
        }
        if (layers >= 1) {
            Box(
                modifier = Modifier
                    .size(width = hexWidth, height = hexHeight)
                    .graphicsLayer {
                        translationX = middleOffsetX
                        translationY = backOffsetY
                        rotationZ = 11f
                    }
                    .clip(HexagonShape)
                    .background(middleFill)
                    .border(1.5.dp, borderColor, HexagonShape),
            )
        }
        Box(
            modifier = Modifier
                .size(width = hexWidth, height = hexHeight)
                .clip(HexagonShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(2.dp, borderColor, HexagonShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "\u00D7$count",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = fontSize, lineHeight = fontSize),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Containerless stack row anchored by a [FannedHexStackBadge] on the left and a trailing chevron
 * on the right. Quick actions appear when their callbacks are given.
 */
@Composable
fun StackRow(
    stack: StackSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onHost: (() -> Unit)? = null,
    onPractice: (() -> Unit)? = null,
    showUnsynced: Boolean = false,
    showDivider: Boolean = false,
    compact: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(onClick = onClick)
                .padding(top = 2.dp, bottom = if (showDivider) 14.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FannedHexStackBadge(
                count = stack.questionCount,
                size = if (compact) 50.dp else 56.dp,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stack.title.ifBlank { "Untitled stack" },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (showUnsynced && stack.localOnly) {
                        Icon(
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = "Not synced",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = stackSubtitle(stack),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (onHost != null || onPractice != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        onHost?.let {
                            HiveButton(
                                text = "Host",
                                onClick = it,
                                style = HiveButtonStyle.SECONDARY,
                            )
                        }
                        onPractice?.let {
                            HiveButton(
                                text = "Practice",
                                onClick = it,
                            )
                        }
                    }
                }
            }

            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        if (showDivider) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
    }
}
