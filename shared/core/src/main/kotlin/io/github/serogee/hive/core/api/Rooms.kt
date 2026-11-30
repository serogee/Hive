package io.github.serogee.hive.core.api

import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.ParticipantId
import io.github.serogee.hive.core.model.RevealPolicy
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.RoomRole
import io.github.serogee.hive.core.model.RoomStatus
import io.github.serogee.hive.core.model.StackSnapshot
import kotlinx.serialization.Serializable

@Serializable
data class CreateRoomRequest(
    val stack: StackSnapshot,
    val mode: RoomMode,
    val admission: AdmissionPolicy = AdmissionPolicy.EVERYONE,
    val title: String? = null,
    /** Required when the caller is not signed in. */
    val hostDisplayName: String? = null,
    /** Epoch milliseconds after which the room accepts no answers. */
    val deadlineAt: Long? = null,
    val revealPolicy: RevealPolicy = RevealPolicy.AT_END,
    /** Adds a bonus for fast correct answers to timed questions. */
    val speedScoring: Boolean = false,
    /** Orders equal scores by answer time. Null uses the mode's default: on for Discussion, off for Asynchronous. */
    val timeTiebreak: Boolean? = null,
    /** Asks the questions in a shuffled order: one order for the room in Discussion, one for each Player in Asynchronous. */
    val shuffleQuestions: Boolean = false,
    /** Shows the choices of multiple-choice questions in a different order to each Player. */
    val shuffleChoices: Boolean = false,
    /** The most Players that can be in the session at one time, from 2 to 500. Null for no limit. */
    val maxPlayers: Int? = null,
    /** Host's bee avatar when creating a room as a guest or overriding the account default. */
    val hostAvatar: BeeAvatar? = null,
    /** Shows live standings between questions in Discussion mode when answers reveal after each question. */
    val showLeaderboardBetweenQuestions: Boolean = true,
)

/** What anyone with the room code may see before joining. It contains no answers. */
@Serializable
data class RoomSummary(
    val id: RoomId,
    val code: String,
    val title: String,
    val hostName: String,
    val mode: RoomMode,
    val admission: AdmissionPolicy,
    val status: RoomStatus,
    val questionCount: Int,
    val deadlineAt: Long? = null,
    val revealPolicy: RevealPolicy = RevealPolicy.AT_END,
    val speedScoring: Boolean = false,
    val timeTiebreak: Boolean = false,
    val shuffleQuestions: Boolean = false,
    val shuffleChoices: Boolean = false,
    /** The most Players that can be in the session at one time. Null for no limit. */
    val maxPlayers: Int? = null,
    /** False when the room server cannot verify accounts, such as a room hosted on a phone. */
    val acceptsAccounts: Boolean = true,
    /** Epoch milliseconds when the Host created the room. Null from servers that do not say. */
    val createdAt: Long? = null,
    val hostAvatar: BeeAvatar? = null,
    val showLeaderboardBetweenQuestions: Boolean = true,
)

@Serializable
data class ParticipantView(
    val id: ParticipantId,
    val displayName: String,
    val role: RoomRole,
    val isGuest: Boolean,
    /** True after the Player left the room. Their answers still count. */
    val left: Boolean = false,
    val avatar: BeeAvatar? = null,
)

@Serializable
data class JoinRoomRequest(
    /** Required to join as a guest. A signed-in Player defaults to the account name. */
    val displayName: String? = null,
    val asGuest: Boolean,
    /** Leave the account's current room first. Without it, joining a second room fails. */
    val leaveOtherRoom: Boolean = false,
    /** Guest's bee avatar. Signed-in Players use their account profile avatar unless omitted. */
    val avatar: BeeAvatar? = null,
)

/** Returned when a room is created or joined. Keep [participantToken] to reconnect. */
@Serializable
data class Membership(
    val room: RoomSummary,
    val participant: ParticipantView,
    val participantToken: String,
)

/** The room as one participant may currently see it. */
@Serializable
data class RoomState(
    val room: RoomSummary,
    val you: ParticipantView,
    val participants: List<ParticipantView>,
    val revision: Long,
    /** The current question while the room is live. In an Asynchronous room, it is the caller's own. */
    val live: LiveQuestion? = null,
    /** The caller's attempt in an Asynchronous room. */
    val attempt: AttemptView? = null,
    /** Every Player's progress, for the Host of an Asynchronous room. */
    val progress: List<PlayerProgressView> = emptyList(),
)
