package io.github.serogee.hive.ui.rooms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.core.model.RoomStatus
import io.github.serogee.hive.core.model.StackId
import io.github.serogee.hive.data.SavedMembership
import io.github.serogee.hive.data.auth.AuthRepository
import io.github.serogee.hive.data.rooms.RoomRepository
import io.github.serogee.hive.ui.accounts.sessionDate
import io.github.serogee.hive.ui.common.ErrorText
import io.github.serogee.hive.ui.common.GateNote
import io.github.serogee.hive.ui.common.HiveTextButton
import io.github.serogee.hive.ui.common.LocalAppContainer
import io.github.serogee.hive.ui.common.Page
import io.github.serogee.hive.ui.common.SectionHeader
import io.github.serogee.hive.ui.common.label
import io.github.serogee.hive.ui.common.userMessage
import io.github.serogee.hive.ui.common.watchOnline
import io.github.serogee.hive.ui.home.JoinCard
import io.github.serogee.hive.ui.home.JoinedRoomCard
import io.github.serogee.hive.ui.theme.Graphite
import io.github.serogee.hive.ui.theme.Honey
import io.github.serogee.hive.ui.theme.hiveColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val LightQuietSurface = Color(0xFFF3F4EF)
private val DarkQuietSurface = Color(0xFF14161A)
private val SelectedOnlineChipDot = Color(0xFF14532D)

data class HostedRoomsState(
    val rooms: List<RoomSummary> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

class QuizRoomViewModel(private val rooms: RoomRepository, auth: AuthRepository) : ViewModel() {
    val signedIn: StateFlow<Boolean> = auth.session.map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val joined: StateFlow<SavedMembership?> = rooms.joinedRoom
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _hosted = MutableStateFlow(HostedRoomsState())
    val hosted: StateFlow<HostedRoomsState> = _hosted.asStateFlow()

    fun refreshHosted() = viewModelScope.launch {
        _hosted.update { it.copy(loading = true, error = null) }
        try {
            val list = rooms.hostedRooms()
            _hosted.update { HostedRoomsState(rooms = list) }
        } catch (e: Exception) {
            _hosted.update { it.copy(loading = false, error = e.userMessage()) }
        }
    }
}

@Composable
fun QuizRoomScreen(
    onJoinCode: (code: String, hostAddress: String?) -> Unit,
    onOpenRoom: (roomId: String) -> Unit,
    onCreateRoom: () -> Unit,
    onStackCreated: (StackId) -> Unit,
    onSignIn: () -> Unit,
    onScan: () -> Unit,
) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val viewModel = viewModel { QuizRoomViewModel(container.rooms, container.auth) }
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val joined by viewModel.joined.collectAsStateWithLifecycle()
    val hosted by viewModel.hosted.collectAsStateWithLifecycle()
    val localRooms by container.hostedRooms.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(SessionFilter.ALL) }

    val gate = watchOnline().accountGate()

    LaunchedEffect(signedIn, gate == null) { if (signedIn && gate == null) viewModel.refreshHosted() }

    val sections = remember(localRooms, hosted.rooms, signedIn, filter) {
        organizeSessions(
            local = localRooms.orEmpty(),
            online = if (signedIn) hosted.rooms else emptyList(),
            filter = filter,
        )
    }

    Page(
        title = "Sessions",
        subtitle = "Multiplayer quiz lobbies and live sessions",
    ) {
        JoinCard(
            onJoinCode = onJoinCode,
            onScan = onScan,
            onCreateStack = { scope.launch { onStackCreated(container.stacks.create()) } },
            onHostQuiz = onCreateRoom,
        )

        joined?.let { membership ->
            SectionHeader(title = "Joined Session")
            JoinedRoomCard(membership, "Joined session", "Reconnect") { onOpenRoom(membership.roomId.value) }
        }

        SessionFilterBar(selected = filter, onSelect = { filter = it })

        if (!signedIn && filter != SessionFilter.LOCAL) {
            SignInBanner(enabled = gate == null, onSignIn = onSignIn)
            gate?.let { GateNote(it) }
        } else if (signedIn && filter != SessionFilter.LOCAL) {
            gate?.let { GateNote(it) }
            if (hosted.loading && gate == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        "Loading online sessions...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (gate == null) ErrorText(hosted.error)
        }

        SectionHeader(title = "Active (${sections.active.size})")
        if (sections.active.isEmpty()) {
            Text(
                text = "No active sessions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                sections.active.forEach { item ->
                    val canOpen = !item.isOnline || gate == null
                    SessionSpineCard(
                        item = item,
                        active = true,
                        onClick = if (canOpen) ({ onOpenRoom(item.room.id.value) }) else null,
                    )
                }
            }
        }

        SectionHeader(title = "Ended (${sections.ended.size})")
        if (sections.ended.isEmpty()) {
            Text(
                text = "No ended sessions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                sections.ended.forEach { item ->
                    val canOpen = !item.isOnline || gate == null
                    SessionSpineCard(
                        item = item,
                        active = false,
                        onClick = if (canOpen) ({ onOpenRoom(item.room.id.value) }) else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionFilterBar(
    selected: SessionFilter,
    onSelect: (SessionFilter) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val hiveColors = MaterialTheme.hiveColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SessionFilter.entries.forEach { option ->
            val isSelected = option == selected
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (isSelected) Honey else scheme.surface,
                contentColor = if (isSelected) Graphite else scheme.onSurfaceVariant,
                border = BorderStroke(1.5.dp, if (isSelected) hiveColors.border else scheme.outline),
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(option) }),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (option == SessionFilter.ONLINE) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) SelectedOnlineChipDot else hiveColors.onlineIndicator),
                        )
                    }
                    Text(
                        text = option.label.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun SignInBanner(enabled: Boolean, onSignIn: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Sign in to see online sessions.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            HiveTextButton(
                text = "Sign in",
                onClick = onSignIn,
                enabled = enabled,
            )
        }
    }
}

/** Spine-accented session card showing online indicator, status badge, full code, mode, and date. */
@Composable
private fun SessionSpineCard(
    item: SessionItem,
    active: Boolean,
    onClick: (() -> Unit)?,
) {
    val room = item.room
    val scheme = MaterialTheme.colorScheme
    val hiveColors = MaterialTheme.hiveColors
    val quietFill = if (hiveColors.isDark) DarkQuietSurface else LightQuietSurface
    val shape = MaterialTheme.shapes.medium

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier.alpha(0.6f) else Modifier)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = if (active) scheme.surface else quietFill,
        border = BorderStroke(
            width = if (active) 2.dp else 1.5.dp,
            color = if (active) hiveColors.border else scheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(if (active) Honey else scheme.outline),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (item.isOnline) {
                        OnlineIndicatorDot(active = active)
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Wifi,
                            contentDescription = "Local phone session",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Text(
                        text = room.title.ifBlank { "Untitled session" },
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    SessionStatusPill(room.status)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(scheme.background)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = room.code,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                ),
                                color = scheme.onBackground,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = "· ${room.mode.label()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    room.createdAt?.let { created ->
                        Text(
                            text = sessionDate(created),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineIndicatorDot(active: Boolean) {
    val green = MaterialTheme.hiveColors.onlineIndicator
    Box(
        modifier = Modifier
            .size(15.dp)
            .semantics { contentDescription = "Online session" },
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            Box(
                modifier = Modifier
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(green.copy(alpha = 0.24f)),
            )
        }
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(green),
        )
    }
}

@Composable
private fun SessionStatusPill(status: RoomStatus) {
    val scheme = MaterialTheme.colorScheme
    val hiveColors = MaterialTheme.hiveColors
    val bg = when (status) {
        RoomStatus.LIVE -> Honey
        RoomStatus.LOBBY -> scheme.primaryContainer
        RoomStatus.ENDED -> if (hiveColors.isDark) DarkQuietSurface else LightQuietSurface
    }
    val fg = when (status) {
        RoomStatus.LIVE -> Graphite
        RoomStatus.LOBBY -> scheme.onPrimaryContainer
        RoomStatus.ENDED -> scheme.onSurfaceVariant
    }
    val border = if (status == RoomStatus.LIVE) hiveColors.border else scheme.outline
    val label = when (status) {
        RoomStatus.LIVE -> "LIVE"
        RoomStatus.LOBBY -> "LOBBY"
        RoomStatus.ENDED -> "ENDED"
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
}
