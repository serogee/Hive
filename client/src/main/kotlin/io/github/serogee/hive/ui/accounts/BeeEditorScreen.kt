package io.github.serogee.hive.ui.accounts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.BeeBody
import io.github.serogee.hive.core.model.BeeEyes
import io.github.serogee.hive.core.model.BeeEyewear
import io.github.serogee.hive.core.model.BeeHeadgear
import io.github.serogee.hive.core.model.BeeMouth
import io.github.serogee.hive.core.model.BeePattern
import io.github.serogee.hive.core.model.BeeStripes
import io.github.serogee.hive.core.model.BeeWings
import io.github.serogee.hive.ui.common.BeeAccentColors
import io.github.serogee.hive.ui.common.BeeBackdropColors
import io.github.serogee.hive.ui.common.BeeCoatColors
import io.github.serogee.hive.ui.common.BeeWingTints
import io.github.serogee.hive.ui.common.Caption
import io.github.serogee.hive.ui.common.HexBeeAvatar
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveIconButton
import io.github.serogee.hive.ui.common.HiveTextButton
import io.github.serogee.hive.ui.common.LocalAppContainer
import io.github.serogee.hive.ui.common.Page
import io.github.serogee.hive.ui.common.SleekCard
import io.github.serogee.hive.ui.theme.Graphite
import io.github.serogee.hive.ui.theme.Honey
import io.github.serogee.hive.ui.theme.hiveColors
import kotlin.random.Random
import kotlinx.coroutines.launch

private enum class BeeEditorTab(val label: String) {
    BODY("Body"),
    WINGS("Wings"),
    FACE("Face"),
    GEAR("Gear"),
    SCENE("Scene"),
}

/** Full-page composable bee customizer reused from both Onboarding and Account. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BeeEditorScreen(
    fromOnboarding: Boolean = false,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val session by container.session.collectAsStateWithLifecycle()
    val displayName by container.currentDisplayName.collectAsStateWithLifecycle()
    val savedCustom by container.currentCustomAvatar.collectAsStateWithLifecycle()
    val nameDefault = remember(displayName) { BeeAvatar.fromName(displayName) }

    var draft by remember(savedCustom, nameDefault) { mutableStateOf(savedCustom ?: nameDefault) }
    var customized by remember(savedCustom) { mutableStateOf(savedCustom != null) }
    var tab by rememberSaveable { mutableStateOf(BeeEditorTab.BODY) }
    var saving by remember { mutableStateOf(false) }

    val updateDraft: (BeeAvatar) -> Unit = { next ->
        draft = next.sanitized()
        customized = true
    }

    Page(
        title = "Customize Bee",
        leading = { HiveIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack) },
        action = {
            HiveIconButton(
                icon = Icons.Outlined.Casino,
                contentDescription = "Shuffle traits",
                onClick = { updateDraft(BeeAvatar.random(Random.nextInt())) },
            )
        },
        scrollable = false,
        bottomBar = {
            HiveButton(
                text = if (saving) "Saving…" else "Save bee",
                onClick = {
                    if (saving) return@HiveButton
                    saving = true
                    scope.launch {
                        val toSave = draft.takeIf { customized }
                        val account = session?.account
                        if (account != null) {
                            container.profiles.saveAvatar(account.id.value, displayName, toSave)
                        } else {
                            container.preferences.setGuestAvatar(toSave)
                        }
                        if (fromOnboarding) container.preferences.completeOnboarding()
                        saving = false
                        onSaved()
                    }
                },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        // Fixed hero preview strip so your bee stays visible while scrolling parts below.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HexBeeAvatar(
                avatar = draft,
                size = 86.dp,
                withShadow = true,
                contentDescription = "Your bee preview",
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (customized) "Custom bee" else "Auto-seeded from your name",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (customized) {
                    HiveTextButton(
                        text = "Reset to name",
                        onClick = {
                            draft = nameDefault
                            customized = false
                        },
                    )
                }
            }
        }

        // Category tabs matching HiveSegment styling.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BeeEditorTab.entries.forEach { choice ->
                CompactSegment(
                    text = choice.label,
                    selected = tab == choice,
                    onClick = { tab = choice },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Scrollable picker card.
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SleekCard {
                when (tab) {
                    BeeEditorTab.BODY -> {
                        Caption("Bee variation")
                        VisualOptionGrid(
                            items = BeeBody.entries.map { it to it.label },
                            selected = draft.body,
                            columns = 4,
                            previewFor = { draft.copy(body = it) },
                            onSelect = { updateDraft(draft.copy(body = it)) },
                        )
                        Caption("Stripes")
                        ChipOptionRow(
                            items = BeeStripes.entries.map { it to it.label },
                            selected = draft.stripes,
                            onSelect = { updateDraft(draft.copy(stripes = it)) },
                        )
                        Caption("Bee coat")
                        SwatchOptionRow(
                            colors = BeeCoatColors,
                            selected = draft.coat,
                            onSelect = { updateDraft(draft.copy(coat = it)) },
                        )
                    }

                    BeeEditorTab.WINGS -> {
                        Caption("Wing shape")
                        VisualOptionGrid(
                            items = BeeWings.entries.map { it to it.label },
                            selected = draft.wings,
                            columns = 3,
                            previewFor = { draft.copy(wings = it) },
                            onSelect = { updateDraft(draft.copy(wings = it)) },
                        )
                        Caption("Wing tint")
                        SwatchOptionRow(
                            colors = BeeWingTints,
                            selected = draft.wingTint,
                            onSelect = { updateDraft(draft.copy(wingTint = it)) },
                        )
                    }

                    BeeEditorTab.FACE -> {
                        Caption("Eyes")
                        VisualOptionGrid(
                            items = BeeEyes.entries.map { it to it.label },
                            selected = draft.eyes,
                            columns = 3,
                            previewFor = { draft.copy(eyes = it) },
                            onSelect = { updateDraft(draft.copy(eyes = it)) },
                        )
                        Caption("Mouth")
                        ChipOptionRow(
                            items = BeeMouth.entries.map { it to it.label },
                            selected = draft.mouth,
                            onSelect = { updateDraft(draft.copy(mouth = it)) },
                        )
                    }

                    BeeEditorTab.GEAR -> {
                        Caption("Headgear")
                        ChipOptionRow(
                            items = BeeHeadgear.entries.map { it to it.label },
                            selected = draft.headgear,
                            onSelect = { updateDraft(draft.copy(headgear = it)) },
                        )
                        Caption("Gear accent color")
                        SwatchOptionRow(
                            colors = BeeAccentColors,
                            selected = draft.accent,
                            onSelect = { updateDraft(draft.copy(accent = it)) },
                        )
                        Caption("Eyewear (stacks with any headgear)")
                        ChipOptionRow(
                            items = BeeEyewear.entries.map { it to it.label },
                            selected = draft.eyewear,
                            onSelect = { updateDraft(draft.copy(eyewear = it)) },
                        )
                    }

                    BeeEditorTab.SCENE -> {
                        Caption("Light backdrop")
                        SwatchOptionRow(
                            colors = BeeBackdropColors,
                            selected = draft.backdrop,
                            onSelect = { updateDraft(draft.copy(backdrop = it)) },
                        )
                        Caption("Pattern")
                        VisualOptionGrid(
                            items = BeePattern.entries.map { it to it.label },
                            selected = draft.pattern,
                            columns = 4,
                            previewFor = { draft.copy(pattern = it) },
                            onSelect = { updateDraft(draft.copy(pattern = it)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSegment(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = if (selected) Honey else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) Graphite else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(2.dp, if (selected) MaterialTheme.hiveColors.border else MaterialTheme.colorScheme.outline),
    ) {
        Box(Modifier.heightIn(min = 42.dp), contentAlignment = Alignment.Center) {
            Text(
                text = text.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun <T> VisualOptionGrid(
    items: List<Pair<T, String>>,
    selected: T,
    columns: Int,
    previewFor: (T) -> BeeAvatar,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { (value, label) ->
                    val isSelected = value == selected
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.small)
                            .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(value) },
                        shape = MaterialTheme.shapes.small,
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.hiveColors.border else MaterialTheme.colorScheme.outline,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HexBeeAvatar(avatar = previewFor(value), size = 40.dp)
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipOptionRow(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(value) },
                shape = MaterialTheme.shapes.small,
                color = if (isSelected) Honey else MaterialTheme.colorScheme.surface,
                contentColor = if (isSelected) Graphite else MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.hiveColors.border else MaterialTheme.colorScheme.outline,
                ),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchOptionRow(
    colors: List<Pair<String, Color>>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        colors.forEachIndexed { index, (label, color) ->
            val isSelected = index == selected
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (isSelected) 2.5.dp else 1.5.dp,
                        color = if (isSelected) MaterialTheme.hiveColors.border else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
                    .padding(if (isSelected) 3.dp else 0.dp)
                    .clip(CircleShape)
                    .background(color)
                    .semantics { contentDescription = label }
                    .clickable { onSelect(index) },
            )
        }
    }
}
