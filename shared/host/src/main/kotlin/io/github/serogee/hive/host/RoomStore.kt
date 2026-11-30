package io.github.serogee.hive.host

import io.github.serogee.hive.core.api.AnswerReceipt
import io.github.serogee.hive.core.api.ParticipantView
import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.core.engine.Progress
import io.github.serogee.hive.core.engine.SessionOrder
import io.github.serogee.hive.core.engine.Timing
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.ParticipantId
import io.github.serogee.hive.core.model.Question
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.RevealPolicy
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.RoomRole
import io.github.serogee.hive.core.model.RoomStatus
import io.github.serogee.hive.core.model.StackSnapshot
import io.github.serogee.hive.core.model.SubmissionId

data class RoomRecord(
    val id: RoomId,
    val code: String,
    val title: String,
    val hostName: String,
    val hostAccountId: AccountId?,
    val mode: RoomMode,
    val admission: AdmissionPolicy,
    val status: RoomStatus,
    val stack: StackSnapshot,
    val createdAt: Long,
    val deadlineAt: Long?,
    val revision: Long,
    val revealPolicy: RevealPolicy = RevealPolicy.AT_END,
    /** Position of the current question in [questionOrder], or null before the first one. */
    val questionIndex: Int? = null,
    val questionOpen: Boolean = false,
    /** When the room server opened the current question. */
    val questionOpenedAt: Long? = null,
    val speedScoring: Boolean = false,
    val timeTiebreak: Boolean = false,
    val shuffleQuestions: Boolean = false,
    val shuffleChoices: Boolean = false,
    /** The most Players that can be in the room at one time, or null for no limit. */
    val maxPlayers: Int? = null,
    val hostAvatar: BeeAvatar? = null,
    val showLeaderboardBetweenQuestions: Boolean = true,
) {
    val progress: Progress get() = Progress(status, questionIndex, questionOpen, questionOpenedAt)

    fun with(progress: Progress, revision: Long) = copy(
        status = progress.status,
        questionIndex = progress.questionIndex,
        questionOpen = progress.questionOpen,
        questionOpenedAt = progress.openedAt,
        revision = revision,
    )

    fun summary() = RoomSummary(
        id = id,
        code = code,
        title = title,
        hostName = hostName,
        mode = mode,
        admission = admission,
        status = status,
        questionCount = stack.questions.size,
        deadlineAt = deadlineAt,
        revealPolicy = revealPolicy,
        speedScoring = speedScoring,
        timeTiebreak = timeTiebreak,
        shuffleQuestions = shuffleQuestions,
        shuffleChoices = shuffleChoices,
        maxPlayers = maxPlayers,
        createdAt = createdAt,
        hostAvatar = hostAvatar,
        showLeaderboardBetweenQuestions = showLeaderboardBetweenQuestions,
    )

    /**
     * Stack indexes in the order that [player] gets the questions. A Discussion room has one order for
     * everyone, from the room ID. An Asynchronous room has one order for each Player, from the room ID
     * and the Player's ID. The order comes from the IDs only, so it stays the same after a restart.
     */
    fun questionOrder(player: ParticipantId? = null): List<Int> = when {
        !shuffleQuestions -> stack.questions.indices.toList()
        mode == RoomMode.ASYNCHRONOUS && player != null -> SessionOrder.permutation(stack.questions.size, SessionOrder.seed(id.value, player.value))
        else -> SessionOrder.permutation(stack.questions.size, SessionOrder.seed(id.value))
    }

    /** The question at [position] in the order of [player]. */
    fun questionAt(position: Int, player: ParticipantId? = null): Question = stack.questions[questionOrder(player)[position]]

    /** The current question of a Discussion room. */
    fun currentQuestion(): Question? = questionIndex?.let { questionAt(it) }

    /** When answers to the current question stop, from its time limit and the quiz deadline. */
    fun cutoff(): Long? = Timing.cutoff(questionOpenedAt, currentQuestion()?.durationSeconds, deadlineAt)

    /** A room whose deadline passed is over, even before the Host ends it. */
    fun effectiveStatus(now: Long): RoomStatus =
        if (status != RoomStatus.ENDED && !Timing.isBefore(now, deadlineAt)) RoomStatus.ENDED else status

    /** Whether the current question accepts answers at [now]. An expired timer or deadline closes it. */
    fun acceptsAnswers(now: Long): Boolean = effectiveStatus(now) == RoomStatus.LIVE && questionOpen && Timing.isBefore(now, cutoff())
}

data class ParticipantRecord(
    val id: ParticipantId,
    val roomId: RoomId,
    val displayName: String,
    val role: RoomRole,
    /** Null for a guest. */
    val accountId: AccountId?,
    /** SHA-256 of the reconnect credential. The credential itself is never stored. */
    val tokenHash: String,
    val joinedAt: Long,
    /** When the Player left the room, or null while they are in it. */
    val leftAt: Long? = null,
    val avatar: BeeAvatar? = null,
) {
    fun view() = ParticipantView(id, displayName, role, isGuest = accountId == null, left = leftAt != null, avatar = avatar)
}

/** One accepted answer. A participant has at most one per question. */
data class SubmissionRecord(
    val id: SubmissionId,
    val roomId: RoomId,
    val participantId: ParticipantId,
    val questionId: QuestionId,
    val answer: Answer,
    val correct: Boolean,
    val points: Int,
    val idempotencyKey: String,
    val acceptedAt: Long,
    /** Time from the question opening to the answer arriving, when the opening time is known. */
    val responseMillis: Long? = null,
    val speedBonusTenths: Int = 0,
) {
    fun receipt() = AnswerReceipt(id, questionId, answer, acceptedAt)
}

/**
 * One Player's attempt in an Asynchronous room. [questionIndex] is the position in the Player's own
 * [RoomRecord.questionOrder]. [openedAt] is when the room server opened the Player's current question,
 * so the Player's timer survives reconnects and restarts.
 */
data class AttemptRecord(
    val roomId: RoomId,
    val participantId: ParticipantId,
    val questionIndex: Int,
    val openedAt: Long,
    val finished: Boolean,
) {
    fun cutoff(room: RoomRecord): Long? =
        Timing.cutoff(openedAt, question(room)?.durationSeconds, room.deadlineAt)

    /** The Player's current question, or null when [questionIndex] is past the stack. */
    fun question(room: RoomRecord): Question? =
        room.questionOrder(participantId).getOrNull(questionIndex)?.let { room.stack.questions[it] }
}

/**
 * Persistence for rooms owned by one server.
 *
 * The Android host, the demo server, and the production server each provide an implementation.
 * [RoomService] serializes writes for a room, so implementations need only be safe for concurrent
 * calls on different rooms.
 */
interface RoomStore {
    suspend fun insertRoom(room: RoomRecord, host: ParticipantRecord)

    suspend fun findRoom(id: RoomId): RoomRecord?

    suspend fun findRoomByCode(code: String): RoomRecord?

    /** All rooms whose stored status is not ENDED, for restoring timers on startup. */
    suspend fun activeRooms(): List<RoomRecord>

    suspend fun roomsHostedBy(accountId: AccountId): List<RoomRecord>

    /** Rooms where the account is a Player, left or not. */
    suspend fun roomsPlayedBy(accountId: AccountId): List<RoomRecord>

    /** Stores the room's new progress and revision. */
    suspend fun updateProgress(roomId: RoomId, progress: Progress, revision: Long)

    /** Stores the settings of [room] that the Host can change, its stack, and its revision. */
    suspend fun updateSettings(room: RoomRecord)

    /** Adds [participant] and stores [revision] as the room's new revision. */
    suspend fun insertParticipant(participant: ParticipantRecord, revision: Long)

    /** Replaces a participant's reconnect credential, for example when an account rejoins. */
    suspend fun replaceParticipantToken(participantId: ParticipantId, tokenHash: String)

    suspend fun findParticipantByToken(roomId: RoomId, tokenHash: String): ParticipantRecord?

    suspend fun findParticipantByAccount(roomId: RoomId, accountId: AccountId): ParticipantRecord?

    /** Returns participants in join order. */
    suspend fun participants(roomId: RoomId): List<ParticipantRecord>

    /** Batch-loads participants for [roomIds], grouped by room ID in join order. */
    suspend fun participantsByRooms(roomIds: Collection<RoomId>): Map<RoomId, List<ParticipantRecord>> =
        roomIds.distinct().associateWith { participants(it) }

    /** Saves an accepted answer and stores [revision] as the room's new revision. */
    suspend fun insertSubmission(submission: SubmissionRecord, revision: Long)

    suspend fun findSubmissionByKey(roomId: RoomId, participantId: ParticipantId, idempotencyKey: String): SubmissionRecord?

    suspend fun findSubmission(roomId: RoomId, participantId: ParticipantId, questionId: QuestionId): SubmissionRecord?

    /** Returns accepted answers in the order they arrived. */
    suspend fun submissions(roomId: RoomId): List<SubmissionRecord>

    /** Batch-loads accepted answers for [roomIds], grouped by room ID in arrival order. */
    suspend fun submissionsByRooms(roomIds: Collection<RoomId>): Map<RoomId, List<SubmissionRecord>> =
        roomIds.distinct().associateWith { submissions(it) }

    /** The account's Player memberships that it has not left, in any room on this server. */
    suspend fun activeMembershipsOf(accountId: AccountId): List<ParticipantRecord>

    /** Marks a participant as left, or back in the room when [leftAt] is null, and stores [revision]. */
    suspend fun setLeft(participant: ParticipantRecord, leftAt: Long?, revision: Long)

    suspend fun findAttempt(roomId: RoomId, participantId: ParticipantId): AttemptRecord?

    suspend fun attempts(roomId: RoomId): List<AttemptRecord>

    /** Adds or replaces a Player's attempt and stores [revision] as the room's new revision. */
    suspend fun saveAttempt(attempt: AttemptRecord, revision: Long)
}
