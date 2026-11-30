package io.github.serogee.hive.ui.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.serogee.hive.core.api.Account
import io.github.serogee.hive.core.api.ErrorCode
import io.github.serogee.hive.core.api.Membership
import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.core.engine.PlayerLimit
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.RoomStatus
import io.github.serogee.hive.data.auth.AuthRepository
import io.github.serogee.hive.data.remote.ApiException
import io.github.serogee.hive.data.rooms.HostAddress
import io.github.serogee.hive.data.rooms.RoomRepository
import io.github.serogee.hive.data.server.Gate
import io.github.serogee.hive.ui.common.Caption
import io.github.serogee.hive.ui.common.ErrorText
import io.github.serogee.hive.ui.common.GateNote
import io.github.serogee.hive.ui.common.Gated
import io.github.serogee.hive.ui.common.HeroCard
import io.github.serogee.hive.ui.common.HexBeeAvatar
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveButtonStyle
import io.github.serogee.hive.ui.common.HiveDialog
import io.github.serogee.hive.ui.common.HiveTextField
import io.github.serogee.hive.ui.common.LocalAppContainer
import io.github.serogee.hive.ui.common.NameField
import io.github.serogee.hive.ui.common.Page
import io.github.serogee.hive.ui.common.SleekCard
import io.github.serogee.hive.ui.common.label
import io.github.serogee.hive.ui.common.userMessage
import io.github.serogee.hive.ui.common.watchOnline
import io.github.serogee.hive.ui.theme.Honey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SessionEntryUiState(
    val room: RoomSummary? = null,
    val loading: Boolean = true,
    val joining: Boolean = false,
    val error: String? = null,
    val joined: Membership? = null,
    /** Asks whether to leave the current room. Holds the question to show. */
    val confirmLeave: String? = null,
    /** The server's message when the session has no place left. */
    val full: String? = null,
)

class SessionEntryViewModel(
    private val code: String,
    /** The Host phone's address, when the Player typed it. */
    private var hostAddress: String?,
    private val rooms: RoomRepository,
    auth: AuthRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SessionEntryUiState())
    val state: StateFlow<SessionEntryUiState> = _state.asStateFlow()
    val account: StateFlow<Account?> = auth.session.map { it?.account }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val preferredName = rooms.preferredName.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        load()
    }

    /** Looks at [address] when the Player typed one, or nearby and online. */
    fun load(address: String? = hostAddress) = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        try {
            val found = rooms.find(code, address)
            hostAddress = found.hostAddress
            _state.update { it.copy(room = found.room, loading = false) }
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e.userMessage()) }
        }
    }

    private data class JoinAttempt(val displayName: String?, val asGuest: Boolean, val avatar: BeeAvatar?)

    private var pendingJoin: JoinAttempt? = null

    /** The last join, which Try again repeats when the session was full. */
    private var lastJoin: JoinAttempt? = null

    fun retryJoin() {
        val attempt = lastJoin ?: return
        join(attempt.displayName, attempt.asGuest, avatar = attempt.avatar)
    }

    /**
     * Joins the room. A Player is in one room at a time, so when this device or account is already in
     * another room, the Player first confirms leaving it.
     */
    fun join(displayName: String?, asGuest: Boolean, leaveOtherRoom: Boolean = false, avatar: BeeAvatar? = null) {
        val room = _state.value.room ?: return
        viewModelScope.launch {
            _state.update { it.copy(joining = true, error = null, confirmLeave = null, full = null) }
            val attempt = JoinAttempt(displayName, asGuest, avatar)
            lastJoin = attempt
            if (!leaveOtherRoom) {
                rooms.otherJoinedRoom(room.id)?.let { other ->
                    pendingJoin = attempt
                    _state.update { it.copy(joining = false, confirmLeave = "You are in ${other.roomTitle}. Leave it to join ${room.title}?") }
                    return@launch
                }
            }
            try {
                val membership = rooms.join(room, displayName, asGuest, hostAddress, leaveOtherRoom, avatar)
                _state.update { it.copy(joining = false, joined = membership) }
            } catch (e: ApiException) {
                if (e.error.code == ErrorCode.ALREADY_IN_ROOM) {
                    pendingJoin = attempt
                    _state.update { it.copy(joining = false, confirmLeave = e.error.message) }
                } else if (e.error.code == ErrorCode.FORBIDDEN && PlayerLimit.isFullMessage(e.error.message)) {
                    _state.update { it.copy(joining = false, full = e.error.message) }
                } else {
                    _state.update { it.copy(joining = false, error = e.error.message) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(joining = false, error = e.userMessage()) }
            }
        }
    }

    fun confirmLeave() {
        val attempt = pendingJoin ?: return
        join(attempt.displayName, attempt.asGuest, leaveOtherRoom = true, avatar = attempt.avatar)
    }

    fun cancelLeave() = _state.update { it.copy(confirmLeave = null) }
}

@Composable
fun SessionEntryScreen(code: String, hostAddress: String?, onJoined: (Membership) -> Unit, onSignIn: () -> Unit, onHome: () -> Unit) {
    val container = LocalAppContainer.current
    val viewModel = viewModel(key = "$code@$hostAddress") {
        SessionEntryViewModel(code, hostAddress, container.rooms, container.auth)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val preferredName by viewModel.preferredName.collectAsStateWithLifecycle()
    val accountName by container.preferences.accountName.collectAsStateWithLifecycle(initialValue = null)
    val currentCustomAvatar by container.currentCustomAvatar.collectAsStateWithLifecycle()
    val online = watchOnline()
    var typedName by rememberSaveable { mutableStateOf("") }
    var useMyName by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(state.joined) { state.joined?.let(onJoined) }

    state.confirmLeave?.let { question ->
        HiveDialog(
            title = "Leave your current session?",
            message = question,
            confirmText = "Leave and join",
            onConfirm = viewModel::confirmLeave,
            dismissText = "Stay",
            onDismiss = viewModel::cancelLeave,
        )
    }

    Page(
        title = "Join Session",
        subtitle = "Code $code",
    ) {
        val room = state.room
        when {
            state.loading -> {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Text(
                    "Looking for the session nearby and online...",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            room == null -> NotFound(state.error, online.serverGate(), onRetry = { viewModel.load(it) })
            state.full != null -> SessionFull(state.full!!, retrying = state.joining, onRetry = viewModel::retryJoin, onHome = onHome)
            else -> {
                RoomSummaryCard(room)
                if (room.status == RoomStatus.ENDED) {
                    Text("This session has ended.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    return@Page
                }

                val guestsAllowed = room.admission != AdmissionPolicy.SIGNED_IN_ONLY
                val accountsAllowed = room.admission != AdmissionPolicy.GUESTS_ONLY && room.acceptsAccounts
                if (!room.acceptsAccounts) {
                    Text("This session is hosted on a phone, so everyone joins as a guest.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }

                val accountDisplayName = account?.let { acc ->
                    accountName?.takeIf { it.accountId == acc.id.value }?.name ?: acc.displayName
                }
                if (guestsAllowed) {
                    val myName = accountDisplayName ?: preferredName?.takeIf { it.isNotBlank() }
                    val name = myName?.takeIf { useMyName } ?: typedName
                    val guestAvatar = if (useMyName && myName != null) {
                        currentCustomAvatar ?: BeeAvatar.fromName(name)
                    } else {
                        BeeAvatar.fromName(name.ifBlank { "Guest" })
                    }
                    SleekCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            HexBeeAvatar(avatar = guestAvatar, size = 40.dp)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Caption("Join as guest")
                                Text(
                                    text = name.ifBlank { "Type a name to preview your bee" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        NameField("Your name in this session", typedName, { typedName = it }, myName, useMyName) { useMyName = it }
                        HiveButton(
                            text = "Join as guest",
                            onClick = { viewModel.join(name, asGuest = true, avatar = guestAvatar) },
                            enabled = !state.joining && name.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (accountsAllowed) {
                    val signedIn = account
                    Gated(online.accountGate()) { enabled ->
                        if (signedIn != null) {
                            HiveButton(
                                text = "Join as ${accountDisplayName ?: signedIn.displayName}",
                                onClick = { viewModel.join(null, asGuest = false, avatar = currentCustomAvatar) },
                                enabled = enabled && !state.joining,
                                modifier = Modifier.fillMaxWidth(),
                                style = HiveButtonStyle.SECONDARY,
                            )
                        } else {
                            HiveButton(
                                text = if (guestsAllowed) "Sign in to join with your account" else "Sign in to join",
                                onClick = onSignIn,
                                enabled = enabled,
                                modifier = Modifier.fillMaxWidth(),
                                style = HiveButtonStyle.SECONDARY,
                            )
                        }
                    }
                }
                if (state.joining) CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                ErrorText(state.error)
            }
        }
    }
}

/** The session has no place left. The Player can try again when someone leaves or the Host raises the limit. */
@Composable
private fun SessionFull(message: String, retrying: Boolean, onRetry: () -> Unit, onHome: () -> Unit) {
    SleekCard {
        Text("This session is full", style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HiveButton("Try again", onClick = onRetry, enabled = !retrying, modifier = Modifier.fillMaxWidth())
    HiveButton("Back to Home", onClick = onHome, modifier = Modifier.fillMaxWidth(), style = HiveButtonStyle.SECONDARY)
    if (retrying) CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
}

/** Offers the Host's address, for networks where the room is not found by its code alone. */
@Composable
private fun NotFound(error: String?, onlineGate: Gate?, onRetry: (address: String?) -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    ErrorText(error.takeIf { onlineGate == null })
    if (onlineGate != null) {
        Text("No phone nearby hosts this code, and online sessions cannot be joined now.", style = MaterialTheme.typography.bodyMedium)
        GateNote(onlineGate)
    }
    HiveButton("Try again", onClick = { onRetry(null) }, modifier = Modifier.fillMaxWidth())
    SleekCard {
        Caption("Is the session on a phone nearby?")
        Text(
            NEARBY_HELP,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        HiveTextField(
            value = address,
            onValueChange = { address = it.take(60) },
            label = "Host address (e.g. 192.168.43.1:8090)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        HiveButton(
            text = "Join with this address",
            onClick = { onRetry(HostAddress.normalize(address)) },
            enabled = address.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            style = HiveButtonStyle.SECONDARY,
        )
    }
}

/** Why a room on a phone may need its address. */
const val NEARBY_HELP = "Connect to the Host's Wi-Fi or hotspot first. Some school, office, and guest networks keep phones from " +
    "finding each other. If the session is still not found, enter the address from the Host's lobby."

@Composable
fun RoomSummaryCard(room: RoomSummary) {
    HeroCard(
        badgeText = "ROOM FOUND",
        title = room.title,
        subtitle = "${room.questionCount} questions",
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HexBeeAvatar(
                avatar = room.hostAvatar ?: BeeAvatar.fromName(room.hostName),
                size = 24.dp,
            )
            Text(
                "Host: ${room.hostName}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "${room.mode.label()}, ${room.status.label()}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Admission: ${room.admission.label()}",
                style = MaterialTheme.typography.bodySmall,
                color = Honey,
            )
        }
    }
}
