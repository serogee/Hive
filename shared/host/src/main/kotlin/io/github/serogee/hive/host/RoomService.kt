package io.github.serogee.hive.host

import io.github.serogee.hive.core.api.Account
import io.github.serogee.hive.core.api.AttemptView
import io.github.serogee.hive.core.api.PlayerCommand
import io.github.serogee.hive.core.api.PlayerProgressView
import io.github.serogee.hive.core.api.AnswerReceipt
import io.github.serogee.hive.core.api.AnswerResult
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.LiveQuestion
import io.github.serogee.hive.core.api.PlayerQuestion
import io.github.serogee.hive.core.api.QuestionResult
import io.github.serogee.hive.core.api.RoomResults
import io.github.serogee.hive.core.api.StandingsEntry
import io.github.serogee.hive.core.api.SubmitAnswerRequest
import io.github.serogee.hive.core.api.correctAnswer
import io.github.serogee.hive.core.api.describe
import io.github.serogee.hive.core.api.toPlayerQuestion
import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.ErrorCode
import io.github.serogee.hive.core.api.JoinRoomRequest
import io.github.serogee.hive.core.api.Membership
import io.github.serogee.hive.core.api.RoomEvent
import io.github.serogee.hive.core.api.RoomState
import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.core.engine.Admission
import io.github.serogee.hive.core.engine.AdmissionDecision
import io.github.serogee.hive.core.engine.Clock
import io.github.serogee.hive.core.engine.DisplayNames
import io.github.serogee.hive.core.engine.GradedAnswer
import io.github.serogee.hive.core.engine.Grading
import io.github.serogee.hive.core.engine.Leaderboard
import io.github.serogee.hive.core.engine.PlayerLimit
import io.github.serogee.hive.core.engine.Progress
import io.github.serogee.hive.core.engine.RankedPlayer
import io.github.serogee.hive.core.engine.RoomProgression
import io.github.serogee.hive.core.engine.SessionOrder
import io.github.serogee.hive.core.engine.SpeedBonus
import io.github.serogee.hive.core.engine.Timing
import io.github.serogee.hive.core.engine.Transition
import io.github.serogee.hive.core.editor.QuestionDraft
import io.github.serogee.hive.core.editor.StackValidation
import io.github.serogee.hive.core.editor.toDraft
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.withDuration
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.Question
import io.github.serogee.hive.core.engine.RoomCodes
import io.github.serogee.hive.core.model.ParticipantId
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.RoomRole
import io.github.serogee.hive.core.model.RevealPolicy
import io.github.serogee.hive.core.model.RoomStatus
import io.github.serogee.hive.core.model.SubmissionId
import java.security.SecureRandom
import java.util.UUID
import kotlin.random.Random
import kotlin.random.asKotlinRandom
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A timer can fail when storage is out of reach. Late answers are still refused, because every answer is
 * checked against the clock, so the failure only delays the message to the Players.
 */
private val IgnoreLateTimers = CoroutineExceptionHandler { _, _ -> }

/**
 * Room behavior shared by every hosting mode.
 *
 * The routes call this service, and this service calls the plain Kotlin rules in the core module.
 * It holds no HTTP or database details.
 */
class RoomService(
    private val store: RoomStore,
    private val hub: RoomEventHub = RoomEventHub(),
    private val clock: Clock = Clock.System,
    private val random: Random = SecureRandom().asKotlinRandom(),
    /** True on the online server. A local host lets anyone host. */
    private val requireAccountToHost: Boolean,
    /** False on a server that cannot verify accounts. Players then join as guests. */
    private val accountsSupported: Boolean = true,
    /** Runs question timers. Each timer closes its question when time runs out. */
    private val timers: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + IgnoreLateTimers),
) {
    private val createLock = Mutex()

    /** One lock for each room that a call holds or waits for. Guarded by itself. */
    private val roomLocks = HashMap<RoomId, RoomLock>()

    private class RoomLock {
        val mutex = Mutex()

        /** Calls that hold or wait for [mutex]. The lock leaves [roomLocks] when the last one is done. */
        var users = 0
    }

    private fun enterLock(roomId: RoomId): RoomLock = synchronized(roomLocks) {
        roomLocks.getOrPut(roomId) { RoomLock() }.also { it.users++ }
    }

    private fun exitLock(roomId: RoomId, lock: RoomLock) = synchronized(roomLocks) {
        lock.users--
        if (lock.users == 0) roomLocks.remove(roomId)
    }

    /**
     * Runs [block] with the lock of [roomId]. A lock stays only while a call holds or waits for it,
     * so ended rooms leave nothing behind, and two calls for one room never get different locks.
     */
    private suspend inline fun <T> withRoomLock(roomId: RoomId, block: () -> T): T {
        val lock = enterLock(roomId)
        try {
            return lock.mutex.withLock(action = block)
        } finally {
            exitLock(roomId, lock)
        }
    }

    /** Acquires locks for [roomIds] in ascending ID order so concurrent cross-room operations never deadlock. */
    private suspend fun <T> withRoomLocks(roomIds: Collection<RoomId>, block: suspend () -> T): T {
        val ordered = roomIds.distinct().sortedBy { it.value }
        suspend fun acquire(index: Int): T =
            if (index >= ordered.size) block() else withRoomLock(ordered[index]) { acquire(index + 1) }
        return acquire(0)
    }

    /** A join found a room to leave that it holds no lock for. The join starts again with that room. */
    private class LockSetChanged(val rooms: Set<RoomId>) : RuntimeException(null, null, false, false)

    /** Holds locks on every open room hosted by [accountId] while [block] runs (such as account deletion). */
    suspend fun <T> withHostedRoomLocks(accountId: AccountId, block: suspend () -> T): T {
        val openHosted = store.roomsHostedBy(accountId).filter { it.status != RoomStatus.ENDED }.map { it.id }
        return withRoomLocks(openHosted, block)
    }

    /** Evicts the event flow of an ended room to prevent unbounded memory growth. Locks leave by themselves. */
    fun evictEndedRoom(roomId: RoomId) {
        hub.evict(roomId)
    }

    internal fun trackedLockCount(): Int = synchronized(roomLocks) { roomLocks.size }

    /**
     * Restores deadline and open-question timers after a server or app restart, and immediately closes
     * any room or question whose cutoff already passed while the process was down.
     */
    suspend fun recoverTimers() {
        val now = clock.nowMillis()
        store.activeRooms().forEach { room ->
            withRoomLock(room.id) {
                val current = store.findRoom(room.id) ?: return@withRoomLock
                if (current.status == RoomStatus.ENDED) return@withRoomLock
                if (current.effectiveStatus(now) == RoomStatus.ENDED) {
                    val revision = current.revision + 1
                    store.updateProgress(current.id, Progress(RoomStatus.ENDED, null, false), revision)
                    hub.publish(RoomEvent.RoomEnded(current.id, revision))
                    evictEndedRoom(current.id)
                    return@withRoomLock
                }
                if (current.deadlineAt != null) scheduleDeadline(current)
                if (current.mode == RoomMode.DISCUSSION && current.status == RoomStatus.LIVE && current.questionOpen) {
                    if (!current.acceptsAnswers(now)) {
                        val revision = current.revision + 1
                        store.updateProgress(current.id, current.progress.copy(questionOpen = false), revision)
                        hub.publish(RoomEvent.QuestionClosed(current.id, revision, (current.questionIndex ?: 0) + 1))
                    } else {
                        scheduleClose(current)
                    }
                }
            }
        }
    }

    fun events(roomId: RoomId): SharedFlow<RoomEvent> = hub.events(roomId)

    suspend fun createRoom(caller: Account?, request: CreateRoomRequest): Membership {
        if (requireAccountToHost && caller == null) {
            throw HiveException(ErrorCode.SIGN_IN_REQUIRED, "Sign in to host an online session.")
        }
        if (request.stack.questions.isEmpty()) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "The stack has no questions.")
        }
        if (request.stack.questions.size > MAX_QUESTIONS) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "A session can have at most $MAX_QUESTIONS questions.")
        }
        if (!accountsSupported && request.admission == AdmissionPolicy.SIGNED_IN_ONLY) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "This session cannot check accounts.")
        }
        val hostName = DisplayNames.normalize(caller?.displayName ?: request.hostDisplayName)
            ?: throw HiveException(ErrorCode.INVALID_REQUEST, "Enter a host name.")
        val title = request.title?.trim()?.takeIf { it.isNotEmpty() } ?: request.stack.title.trim()
        if (title.isEmpty() || title.length > MAX_TITLE_LENGTH) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "The session needs a name of up to $MAX_TITLE_LENGTH characters.")
        }
        StackValidation.validate(request.stack.toDraft().copy(title = title)).firstOrNull()?.let { issue ->
            throw HiveException(ErrorCode.INVALID_REQUEST, issue.message)
        }
        val now = clock.nowMillis()
        if ((request.deadlineAt ?: Long.MAX_VALUE) <= now) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "The quiz deadline has already passed.")
        }
        request.maxPlayers?.let(::checkPlayerLimit)
        val token = Tokens.newToken()

        return createLock.withLock {
            var code = RoomCodes.generate(random)
            while (store.findRoomByCode(code) != null) code = RoomCodes.generate(random)
            val hostAvatar = (caller?.avatar ?: request.hostAvatar)?.sanitized()

            val room = RoomRecord(
                id = RoomId(UUID.randomUUID().toString()),
                code = code,
                title = title,
                hostName = hostName,
                hostAccountId = caller?.id,
                mode = request.mode,
                admission = request.admission,
                status = RoomStatus.LOBBY,
                stack = request.stack,
                createdAt = now,
                deadlineAt = request.deadlineAt,
                revision = 1,
                revealPolicy = request.revealPolicy,
                speedScoring = request.speedScoring,
                timeTiebreak = request.timeTiebreak ?: (request.mode == RoomMode.DISCUSSION),
                shuffleQuestions = request.shuffleQuestions,
                shuffleChoices = request.shuffleChoices,
                maxPlayers = request.maxPlayers,
                hostAvatar = hostAvatar,
                showLeaderboardBetweenQuestions = request.showLeaderboardBetweenQuestions,
            )
            val host = ParticipantRecord(
                id = ParticipantId(UUID.randomUUID().toString()),
                roomId = room.id,
                displayName = hostName,
                role = RoomRole.HOST,
                accountId = caller?.id,
                tokenHash = Tokens.hash(token),
                joinedAt = now,
                avatar = hostAvatar,
            )
            store.insertRoom(room, host)
            if (room.deadlineAt != null) scheduleDeadline(room)
            Membership(room.publicSummary(now), host.view(), token)
        }
    }

    suspend fun lookup(rawCode: String): RoomSummary {
        val room = store.findRoomByCode(RoomCodes.normalize(rawCode))
            ?: throw HiveException(ErrorCode.ROOM_NOT_FOUND, "No session uses that code.")
        return room.publicSummary(clock.nowMillis())
    }

    suspend fun hostedRooms(caller: Account): List<RoomSummary> {
        val now = clock.nowMillis()
        return store.roomsHostedBy(caller.id).sortedByDescending { it.createdAt }.map { it.publicSummary(now) }
    }

    /**
     * Admits a participant, or returns the existing membership.
     *
     * Retrying with [existingToken], or joining again with the same account, never creates a
     * second participant.
     */
    suspend fun join(
        roomId: RoomId,
        caller: Account?,
        request: JoinRoomRequest,
        existingToken: String?,
    ): Membership {
        var locks: Set<RoomId> = buildSet {
            add(roomId)
            if (request.leaveOtherRoom && caller != null) {
                store.activeMembershipsOf(caller.id).forEach { add(it.roomId) }
            }
        }
        repeat(MAX_JOIN_ATTEMPTS) {
            try {
                return joinWithLocks(roomId, caller, request, existingToken, locks)
            } catch (changed: LockSetChanged) {
                locks = locks + changed.rooms
            }
        }
        throw HiveException(ErrorCode.INVALID_REQUEST, "Your sessions changed while joining. Try again.")
    }

    /** [join] while it holds the locks of [heldLocks], which include [roomId]. */
    private suspend fun joinWithLocks(
        roomId: RoomId,
        caller: Account?,
        request: JoinRoomRequest,
        existingToken: String?,
        heldLocks: Set<RoomId>,
    ): Membership {
        return withRoomLocks(heldLocks) {
            val room = requireRoom(roomId)
            val now = clock.nowMillis()
            val ended = room.effectiveStatus(now) == RoomStatus.ENDED
            if (existingToken != null) {
                val existing = store.findParticipantByToken(roomId, Tokens.hash(existingToken))
                if (existing != null) {
                    if (existing.leftAt != null) {
                        if (ended) throw HiveException(ErrorCode.ROOM_CLOSED, "This session has ended.")
                        if (existing.role == RoomRole.PLAYER) {
                            existing.accountId?.let { leaveOtherRooms(it, roomId, request.leaveOtherRoom, now, heldLocks) }
                        }
                        val back = rejoin(existing, room)
                        return@withRoomLocks Membership(room.copy(revision = room.revision + 1).publicSummary(now), back.view(), existingToken)
                    }
                    return@withRoomLocks Membership(room.publicSummary(now), existing.view(), existingToken)
                }
            }
            if (ended) {
                throw HiveException(ErrorCode.ROOM_CLOSED, "This session has ended.")
            }

            val decision = Admission.decide(room.admission, signedIn = caller != null, asGuest = request.asGuest)
            val name: String
            val accountId = when (decision) {
                is AdmissionDecision.Denied -> throw HiveException(decision.reason, deniedMessage(decision.reason))
                AdmissionDecision.AsGuest -> {
                    name = DisplayNames.normalize(request.displayName)
                        ?: throw HiveException(ErrorCode.INVALID_REQUEST, "Enter a display name.")
                    null
                }
                AdmissionDecision.AsAccount -> {
                    val account = checkNotNull(caller)
                    name = DisplayNames.normalize(request.displayName) ?: account.displayName
                    account.id
                }
            }

            val token = Tokens.newToken()
            // An account that was in the room before comes back below, even when the room is full.
            val returning = accountId?.let { store.findParticipantByAccount(roomId, it) }
            val limit = room.maxPlayers
            if (returning == null && limit != null && activePlayers(roomId) >= limit) {
                throw HiveException(ErrorCode.FORBIDDEN, PlayerLimit.fullMessage(limit))
            }
            if (accountId != null) {
                val existing = returning
                if (existing == null || existing.role == RoomRole.PLAYER) {
                    leaveOtherRooms(accountId, roomId, request.leaveOtherRoom, now, heldLocks)
                }
                if (existing != null) {
                    store.replaceParticipantToken(existing.id, Tokens.hash(token))
                    if (existing.leftAt != null) {
                        val back = rejoin(existing, room)
                        return@withRoomLocks Membership(room.copy(revision = room.revision + 1).publicSummary(now), back.view(), token)
                    }
                    return@withRoomLocks Membership(room.publicSummary(now), existing.view(), token)
                }
            }

            val avatar = when (decision) {
                AdmissionDecision.AsGuest -> request.avatar?.sanitized()
                AdmissionDecision.AsAccount -> (caller?.avatar ?: request.avatar)?.sanitized()
                is AdmissionDecision.Denied -> null
            }
            val participant = ParticipantRecord(
                id = ParticipantId(UUID.randomUUID().toString()),
                roomId = roomId,
                displayName = name,
                role = RoomRole.PLAYER,
                accountId = accountId,
                tokenHash = Tokens.hash(token),
                joinedAt = now,
                avatar = avatar,
            )
            val revision = room.revision + 1
            store.insertParticipant(participant, revision)
            hub.publish(RoomEvent.ParticipantJoined(roomId, revision, participant.view()))
            Membership(room.copy(revision = revision).publicSummary(now), participant.view(), token)
        }
    }

    /**
     * Keeps an account in one active room as a Player. Joining another room fails unless the
     * Player chose to leave the current one. A room to leave that [heldLocks] lacks ends the call with
     * [LockSetChanged] before any change, because locking it now could deadlock two crossing joins.
     */
    private suspend fun leaveOtherRooms(
        accountId: AccountId,
        joining: RoomId,
        leave: Boolean,
        now: Long,
        heldLocks: Set<RoomId>,
    ) {
        val others = store.activeMembershipsOf(accountId).filter { membership ->
            membership.roomId != joining && store.findRoom(membership.roomId)?.effectiveStatus(now)?.let { it != RoomStatus.ENDED } == true
        }
        if (others.isEmpty()) return
        if (!leave) {
            val title = store.findRoom(others.first().roomId)?.title ?: "another session"
            throw HiveException(ErrorCode.ALREADY_IN_ROOM, "You are in $title. Leave it to join this session.")
        }
        val unlocked = others.map { it.roomId }.filterNot { it in heldLocks }.toSet()
        if (unlocked.isNotEmpty()) throw LockSetChanged(unlocked)
        others.forEach { markLeft(it) }
    }

    /** Marks a Player as left. Callers hold the lock for [participant.roomId]. */
    private suspend fun markLeft(participant: ParticipantRecord) {
        val room = store.findRoom(participant.roomId) ?: return
        val revision = room.revision + 1
        store.setLeft(participant, clock.nowMillis(), revision)
        hub.publish(RoomEvent.ParticipantLeft(room.id, revision, participant.id))
    }

    private suspend fun rejoin(participant: ParticipantRecord, room: RoomRecord): ParticipantRecord {
        store.setLeft(participant, null, room.revision + 1)
        hub.publish(RoomEvent.ParticipantJoined(room.id, room.revision + 1, participant.copy(leftAt = null).view()))
        return participant.copy(leftAt = null)
    }

    /** A Player leaves the room. Their answers still count, and they can rejoin with the code. */
    suspend fun leave(roomId: RoomId, caller: Account?, participantToken: String?) = withRoomLock(roomId) {
        val participant = authorize(roomId, caller, participantToken)
        if (participant.role != RoomRole.PLAYER) throw HiveException(ErrorCode.FORBIDDEN, "The Host ends the session instead.")
        if (participant.leftAt == null) markLeft(participant)
    }
    suspend fun state(roomId: RoomId, caller: Account?, participantToken: String?): RoomState {
        val room = requireRoom(roomId)
        val you = authorize(roomId, caller, participantToken)
        return stateFor(room, you)
    }

    /** Applies a Host command and returns the Host's new view of the room. */
    suspend fun command(
        roomId: RoomId,
        caller: Account?,
        participantToken: String?,
        command: HostCommand,
    ): RoomState = withRoomLock(roomId) {
        val room = requireRoom(roomId)
        val host = authorize(roomId, caller, participantToken)
        if (host.role != RoomRole.HOST) throw HiveException(ErrorCode.FORBIDDEN, "Only the Host can do this.")

        val now = clock.nowMillis()
        if (command is HostCommand.UpdateSettings) return updateSettings(room, host, command, now)
        if (room.mode == RoomMode.ASYNCHRONOUS) return asyncCommand(room, host, command, now)
        // A room past its deadline is ended; a question whose time ran out counts as closed.
        val current = room.progress.copy(status = room.effectiveStatus(now))
            .let { if (it.questionOpen && !room.acceptsAnswers(now)) it.copy(questionOpen = false) else it }
        val progress = when (val transition = RoomProgression.apply(current, command, room.stack.questions.size)) {
            is Transition.Rejected -> throw HiveException(ErrorCode.INVALID_COMMAND, transition.reason)
            is Transition.Accepted -> transition.progress
        }.let { if (command == HostCommand.Start || command == HostCommand.NextQuestion) it.copy(openedAt = now) else it }
        val revision = room.revision + 1
        store.updateProgress(roomId, progress, revision)
        val updated = room.with(progress, revision)
        val number = (progress.questionIndex ?: 0) + 1
        hub.publish(
            when (command) {
                HostCommand.Start, HostCommand.NextQuestion -> RoomEvent.QuestionOpened(roomId, revision, number)
                HostCommand.CloseQuestion -> RoomEvent.QuestionClosed(roomId, revision, number)
                HostCommand.EndRoom -> RoomEvent.RoomEnded(roomId, revision)
                is HostCommand.UpdateSettings -> RoomEvent.SettingsChanged(roomId, revision)
            },
        )
        if (progress.status == RoomStatus.ENDED) evictEndedRoom(roomId)
        if (progress.questionOpen) scheduleClose(updated)
        stateFor(updated, host)
    }

    /** The Host changes the room in the lobby, before anyone has seen a question. */
    private suspend fun updateSettings(room: RoomRecord, host: ParticipantRecord, command: HostCommand.UpdateSettings, now: Long): RoomState {
        if (room.effectiveStatus(now) != RoomStatus.LOBBY) {
            throw HiveException(ErrorCode.INVALID_COMMAND, "Settings can change only before the quiz starts.")
        }
        val title = command.title.trim()
        if (title.isEmpty() || title.length > MAX_TITLE_LENGTH) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "The session needs a name of up to $MAX_TITLE_LENGTH characters.")
        }
        if ((command.deadlineAt ?: Long.MAX_VALUE) <= now) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "The quiz deadline has already passed.")
        }
        if (!accountsSupported && command.admission == AdmissionPolicy.SIGNED_IN_ONLY) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "This session cannot check accounts.")
        }
        val seconds = command.questionSeconds
        if (seconds != null && seconds != 0 && seconds !in QuestionDraft.MIN_DURATION_SECONDS..QuestionDraft.MAX_DURATION_SECONDS) {
            throw HiveException(
                ErrorCode.INVALID_REQUEST,
                "A time limit is between ${QuestionDraft.MIN_DURATION_SECONDS} and ${QuestionDraft.MAX_DURATION_SECONDS} seconds.",
            )
        }
        val newLimit = command.maxPlayers
        val maxPlayers = when {
            command.clearMaxPlayers -> null
            newLimit != null -> {
                checkPlayerLimit(newLimit)
                val players = activePlayers(room.id)
                if (newLimit < players) {
                    throw HiveException(ErrorCode.INVALID_REQUEST, "$players Players are already in the session. Set a limit of at least $players.")
                }
                newLimit
            }
            else -> room.maxPlayers
        }
        val stack = if (seconds == null) {
            room.stack
        } else {
            room.stack.copy(questions = room.stack.questions.map { it.withDuration(seconds.takeIf { limit -> limit > 0 }) })
        }
        val updated = room.copy(
            title = title,
            admission = command.admission,
            stack = stack,
            deadlineAt = command.deadlineAt,
            revealPolicy = command.revealPolicy ?: room.revealPolicy,
            speedScoring = command.speedScoring,
            timeTiebreak = command.timeTiebreak,
            shuffleQuestions = command.shuffleQuestions ?: room.shuffleQuestions,
            shuffleChoices = command.shuffleChoices ?: room.shuffleChoices,
            maxPlayers = maxPlayers,
            showLeaderboardBetweenQuestions = command.showLeaderboardBetweenQuestions ?: room.showLeaderboardBetweenQuestions,
            revision = room.revision + 1,
        )
        store.updateSettings(updated)
        hub.publish(RoomEvent.SettingsChanged(room.id, updated.revision))
        if (updated.deadlineAt != null && updated.deadlineAt != room.deadlineAt) scheduleDeadline(updated)
        return stateFor(updated, host)
    }

    /** In an Asynchronous room, the Host only opens and ends the room. Players set their own pace. */
    private suspend fun asyncCommand(room: RoomRecord, host: ParticipantRecord, command: HostCommand, now: Long): RoomState {
        val effective = room.effectiveStatus(now)
        val progress = when {
            command == HostCommand.Start && effective == RoomStatus.LOBBY -> Progress(RoomStatus.LIVE, null, false)
            command == HostCommand.EndRoom && effective != RoomStatus.ENDED ->
                Progress(RoomStatus.ENDED, null, false)
            command == HostCommand.Start || command == HostCommand.EndRoom ->
                throw HiveException(ErrorCode.INVALID_COMMAND, "The session is already ${if (effective == RoomStatus.ENDED) "closed" else "open"}.")
            else -> throw HiveException(ErrorCode.INVALID_COMMAND, "Players move through this session at their own pace.")
        }
        val revision = room.revision + 1
        store.updateProgress(room.id, progress, revision)
        val updated = room.with(progress, revision)
        hub.publish(
            if (progress.status == RoomStatus.ENDED) RoomEvent.RoomEnded(room.id, revision) else RoomEvent.QuestionOpened(room.id, revision, 1),
        )
        if (progress.status == RoomStatus.ENDED) evictEndedRoom(room.id)
        return stateFor(updated, host)
    }

    /** Ends a room (Discussion, Asynchronous, or unstarted Lobby) for everyone when its deadline passes. */
    private fun scheduleDeadline(room: RoomRecord) {
        val deadline = room.deadlineAt ?: return
        timers.launch {
            delay((deadline - clock.nowMillis()).coerceAtLeast(0))
            withRoomLock(room.id) {
                val current = store.findRoom(room.id) ?: return@withRoomLock
                if (current.status == RoomStatus.ENDED || current.deadlineAt != deadline) return@withRoomLock
                val revision = current.revision + 1
                store.updateProgress(room.id, Progress(RoomStatus.ENDED, null, false), revision)
                hub.publish(RoomEvent.RoomEnded(room.id, revision))
                evictEndedRoom(room.id)
            }
        }
    }

    /**
     * Starts or advances a Player's own attempt in an Asynchronous room. The room server records
     * when it opens each question for the Player, and that time sets the Player's timer.
     */
    suspend fun attempt(
        roomId: RoomId,
        caller: Account?,
        participantToken: String?,
        command: PlayerCommand,
    ): RoomState = withRoomLock(roomId) {
        val room = requireRoom(roomId)
        val player = authorize(roomId, caller, participantToken)
        val now = clock.nowMillis()
        if (player.role != RoomRole.PLAYER) throw HiveException(ErrorCode.FORBIDDEN, "Only Players take attempts.")
        if (player.leftAt != null) throw HiveException(ErrorCode.FORBIDDEN, "You left this session. Join it again to continue.")
        if (room.mode != RoomMode.ASYNCHRONOUS) {
            throw HiveException(ErrorCode.INVALID_COMMAND, "The Host moves this session from question to question.")
        }
        if (room.effectiveStatus(now) != RoomStatus.LIVE) {
            throw HiveException(ErrorCode.ROOM_CLOSED, if (room.status == RoomStatus.LOBBY) "The Host has not opened this session yet." else "This session has closed.")
        }

        val current = store.findAttempt(roomId, player.id)
        val next = when (command) {
            PlayerCommand.StartAttempt -> current ?: AttemptRecord(roomId, player.id, 0, now, finished = false)
            PlayerCommand.NextQuestion -> when {
                current == null -> throw HiveException(ErrorCode.INVALID_COMMAND, "Start the attempt first.")
                current.finished -> current
                current.questionIndex + 1 < room.stack.questions.size ->
                    current.copy(questionIndex = current.questionIndex + 1, openedAt = now)
                else -> current.copy(finished = true)
            }
        }
        if (next != current) {
            val revision = room.revision + 1
            store.saveAttempt(next, revision)
            hub.publish(RoomEvent.AttemptUpdated(roomId, revision, player.id))
            return stateFor(room.copy(revision = revision), player)
        }
        stateFor(room, player)
    }
    /** Closes the current question when its time runs out, and tells everyone in the room. */
    private fun scheduleClose(room: RoomRecord) {
        val cutoff = room.cutoff() ?: return
        val index = room.questionIndex
        val openedAt = room.questionOpenedAt
        timers.launch {
            delay((cutoff - clock.nowMillis()).coerceAtLeast(0))
            withRoomLock(room.id) {
                val current = store.findRoom(room.id) ?: return@withRoomLock
                if (current.status != RoomStatus.LIVE || current.questionIndex != index || current.questionOpenedAt != openedAt || !current.questionOpen) {
                    return@withRoomLock
                }
                if (current.effectiveStatus(clock.nowMillis()) == RoomStatus.ENDED) return@withRoomLock
                val revision = current.revision + 1
                store.updateProgress(room.id, current.progress.copy(questionOpen = false), revision)
                hub.publish(RoomEvent.QuestionClosed(room.id, revision, (index ?: 0) + 1))
            }
        }
    }

    /**
     * Records a Player's answer to the open question.
     *
     * The answer is saved before the receipt returns. A retry with the same idempotency key returns
     * the first receipt, even after the question closes, so a lost receipt never adds points twice.
     * The room server's clock decides whether an answer arrived in time.
     */
    suspend fun submitAnswer(
        roomId: RoomId,
        caller: Account?,
        participantToken: String?,
        request: SubmitAnswerRequest,
    ): AnswerReceipt = withRoomLock(roomId) {
        val room = requireRoom(roomId)
        val player = authorize(roomId, caller, participantToken)
        if (player.role != RoomRole.PLAYER) throw HiveException(ErrorCode.FORBIDDEN, "The Host does not answer questions.")
        if (player.leftAt != null) throw HiveException(ErrorCode.FORBIDDEN, "You left this session. Join it again to answer.")
        if (request.idempotencyKey.isBlank() || request.idempotencyKey.length > 100) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "The answer needs an idempotency key of up to 100 characters.")
        }

        store.findSubmissionByKey(roomId, player.id, request.idempotencyKey)?.let { return it.receipt() }

        val now = clock.nowMillis()
        val attempt = if (room.mode == RoomMode.ASYNCHRONOUS) store.findAttempt(roomId, player.id) else null
        val index = if (room.mode == RoomMode.ASYNCHRONOUS) attempt?.questionIndex else room.questionIndex
        val open = if (room.mode == RoomMode.ASYNCHRONOUS) {
            attempt != null && !attempt.finished && room.effectiveStatus(now) == RoomStatus.LIVE && Timing.isBefore(now, attempt.cutoff(room))
        } else {
            room.acceptsAnswers(now)
        }
        // The position is in the order that the Player gets the questions, which can be shuffled.
        val question = if (room.mode == RoomMode.ASYNCHRONOUS) attempt?.question(room) else room.currentQuestion()
        if (!open || index == null || question == null || question.id != request.questionId) {
            throw HiveException(ErrorCode.QUESTION_NOT_OPEN, "This question is no longer accepting answers.")
        }
        store.findSubmission(roomId, player.id, question.id)?.let {
            throw HiveException(ErrorCode.ANSWER_ALREADY_RECORDED, "Your answer to this question is already recorded.")
        }
        validate(question, request.answer)

        val correct = Grading.isCorrect(question, request.answer)
        // Time between a Player's questions never counts, because each question has its own opening time.
        val openedAt = if (room.mode == RoomMode.ASYNCHRONOUS) attempt?.openedAt else room.questionOpenedAt
        val responseMillis = openedAt?.let { (now - it).coerceAtLeast(0) }
        val submission = SubmissionRecord(
            id = SubmissionId(UUID.randomUUID().toString()),
            roomId = roomId,
            participantId = player.id,
            questionId = question.id,
            answer = request.answer,
            correct = correct,
            points = Grading.points(question, correct),
            idempotencyKey = request.idempotencyKey,
            acceptedAt = now,
            responseMillis = responseMillis,
            speedBonusTenths = if (room.speedScoring) {
                SpeedBonus.tenths(question.points, question.durationSeconds, responseMillis, correct)
            } else {
                0
            },
        )
        val revision = room.revision + 1
        store.insertSubmission(submission, revision)
        val answered = store.submissions(roomId).count { it.questionId == question.id }
        hub.publish(RoomEvent.AnswerRecorded(roomId, revision, index + 1, answered))
        submission.receipt()
    }

    /** The Host can see results at any time. Players see them after the room ends. */
    suspend fun results(roomId: RoomId, caller: Account?, participantToken: String?): RoomResults {
        val room = requireRoom(roomId)
        val you = authorize(roomId, caller, participantToken)
        val now = clock.nowMillis()
        if (you.role == RoomRole.PLAYER && room.effectiveStatus(now) != RoomStatus.ENDED) {
            throw HiveException(ErrorCode.RESULTS_NOT_READY, "Results appear when the quiz ends.")
        }

        val players = store.participants(roomId).filter { it.role == RoomRole.PLAYER }
        val submissions = store.submissions(roomId)
        val leaderboard = Leaderboard.build(
            players.map { RankedPlayer(it.id, it.displayName, isGuest = it.accountId == null, avatar = it.avatar) },
            submissions.map { GradedAnswer(it.participantId, it.correct, it.points, it.speedBonusTenths, it.responseMillis) },
            timeTiebreak = room.timeTiebreak,
        )
        val questions = room.stack.questions.mapIndexed { index, question ->
            val answers = submissions.filter { it.questionId == question.id }
            QuestionResult(
                questionId = question.id,
                number = index + 1,
                prompt = question.prompt,
                answeredCount = answers.size,
                correctCount = answers.count { it.correct },
                correctAnswer = question.correctAnswer(),
                correctAnswerText = question.describe(question.correctAnswer()),
                explanation = question.explanation,
            )
        }
        val yourAnswers = if (you.role == RoomRole.PLAYER) {
            room.stack.questions.map { question ->
                val own = submissions.firstOrNull { it.participantId == you.id && it.questionId == question.id }
                AnswerResult(
                    questionId = question.id,
                    answer = own?.answer,
                    answerText = own?.answer?.let(question::describe),
                    correct = own?.correct == true,
                    points = own?.points ?: 0,
                    speedBonusTenths = own?.speedBonusTenths ?: 0,
                )
            }
        } else {
            emptyList()
        }
        return RoomResults(room.publicSummary(now), leaderboard, questions, yourAnswers)
    }

    private suspend fun stateFor(room: RoomRecord, you: ParticipantRecord): RoomState {
        if (room.mode == RoomMode.ASYNCHRONOUS) return asyncStateFor(room, you)
        val participants = store.participants(room.id)
        val index = room.questionIndex
        val now = clock.nowMillis()
        val status = room.effectiveStatus(now)
        val live = if (status == RoomStatus.LIVE && index != null) {
            val question = room.questionAt(index)
            val allSubmissions = store.submissions(room.id)
            val answers = allSubmissions.filter { it.questionId == question.id }
            val open = room.acceptsAnswers(now)
            val reveal = you.role == RoomRole.HOST || (room.revealPolicy == RevealPolicy.AFTER_EACH_QUESTION && !open)
            val showStandings = !open && (you.role == RoomRole.HOST || (room.showLeaderboardBetweenQuestions && room.revealPolicy == RevealPolicy.AFTER_EACH_QUESTION))
            val standings = if (showStandings) {
                buildStandings(room, participants, allSubmissions, question.id, index)
            } else {
                emptyList()
            }
            LiveQuestion(
                question = room.playerQuestion(question, index + 1, you),
                isOpen = open,
                questionCount = room.stack.questions.size,
                answeredCount = answers.size,
                playerCount = participants.count { it.role == RoomRole.PLAYER && it.leftAt == null },
                yourAnswer = answers.firstOrNull { it.participantId == you.id }?.receipt(),
                closesAt = if (room.questionOpen) room.cutoff() else null,
                serverTime = now,
                correctAnswer = if (reveal) question.correctAnswer() else null,
                explanation = if (reveal) question.explanation else null,
                standings = standings,
            )
        } else {
            null
        }
        return RoomState(
            room = room.publicSummary(now),
            you = you.view(),
            participants = participants.map { it.view() },
            revision = room.revision,
            live = live,
        )
    }
    private suspend fun asyncStateFor(room: RoomRecord, you: ParticipantRecord): RoomState {
        val now = clock.nowMillis()
        val status = room.effectiveStatus(now)
        val participants = store.participants(room.id)
        val submissions = store.submissions(room.id)
        val players = participants.filter { it.role == RoomRole.PLAYER }
        val attempts = store.attempts(room.id).associateBy { it.participantId }

        val own = attempts[you.id]
        val live = if (status == RoomStatus.LIVE && own != null && !own.finished) {
            val question = room.questionAt(own.questionIndex, you.id)
            val cutoff = own.cutoff(room)
            val open = Timing.isBefore(now, cutoff)
            val yourAnswer = submissions.firstOrNull { it.participantId == you.id && it.questionId == question.id }?.receipt()
            val reveal = room.revealPolicy == RevealPolicy.AFTER_EACH_QUESTION && (!open || yourAnswer != null)
            LiveQuestion(
                question = room.playerQuestion(question, own.questionIndex + 1, you),
                isOpen = open,
                questionCount = room.stack.questions.size,
                answeredCount = submissions.count { it.questionId == question.id },
                playerCount = players.count { it.leftAt == null },
                yourAnswer = yourAnswer,
                closesAt = cutoff,
                serverTime = now,
                correctAnswer = if (reveal) question.correctAnswer() else null,
                explanation = if (reveal) question.explanation else null,
            )
        } else {
            null
        }
        val attempt = if (you.role == RoomRole.PLAYER) {
            AttemptView(
                started = own != null,
                finished = own?.finished == true,
                answeredCount = submissions.count { it.participantId == you.id },
            )
        } else {
            null
        }
        val progress = if (you.role == RoomRole.HOST) {
            val rankedPlayers = players.map { RankedPlayer(it.id, it.displayName, isGuest = it.accountId == null, avatar = it.avatar) }
            val graded = submissions.map { GradedAnswer(it.participantId, it.correct, it.points, it.speedBonusTenths, it.responseMillis) }
            val boardByPlayer = Leaderboard.build(rankedPlayers, graded, timeTiebreak = room.timeTiebreak).associateBy { it.participantId }
            players.map { player ->
                val attemptOf = attempts[player.id]
                val board = boardByPlayer[player.id]
                PlayerProgressView(
                    participantId = player.id,
                    displayName = player.displayName,
                    currentQuestion = attemptOf?.takeIf { !it.finished }?.let { it.questionIndex + 1 },
                    answeredCount = submissions.count { it.participantId == player.id },
                    finished = attemptOf?.finished == true,
                    avatar = player.avatar,
                    correctCount = board?.correctCount ?: 0,
                    score = board?.score ?: 0,
                    speedBonusTenths = board?.speedBonusTenths ?: 0,
                    totalTenths = board?.totalTenths ?: 0,
                    rank = board?.rank ?: 0,
                )
            }
        } else {
            emptyList()
        }
        return RoomState(
            room = room.publicSummary(now),
            you = you.view(),
            participants = participants.map { it.view() },
            revision = room.revision,
            live = live,
            attempt = attempt,
            progress = progress,
        )
    }

    private fun buildStandings(
        room: RoomRecord,
        participants: List<ParticipantRecord>,
        allSubmissions: List<SubmissionRecord>,
        currentQuestionId: QuestionId,
        currentIndex: Int,
    ): List<StandingsEntry> {
        val players = participants.filter { it.role == RoomRole.PLAYER }
        if (players.isEmpty()) return emptyList()
        val rankedPlayers = players.map { RankedPlayer(it.id, it.displayName, isGuest = it.accountId == null, avatar = it.avatar) }
        val gradedAll = allSubmissions.map { GradedAnswer(it.participantId, it.correct, it.points, it.speedBonusTenths, it.responseMillis) }
        val currentBoard = Leaderboard.build(rankedPlayers, gradedAll, timeTiebreak = room.timeTiebreak)
        val previousRanks = if (currentIndex > 0) {
            val priorGraded = allSubmissions
                .filter { it.questionId != currentQuestionId }
                .map { GradedAnswer(it.participantId, it.correct, it.points, it.speedBonusTenths, it.responseMillis) }
            Leaderboard.build(rankedPlayers, priorGraded, timeTiebreak = room.timeTiebreak).associate { it.participantId to it.rank }
        } else {
            emptyMap()
        }
        val lastByPlayer = allSubmissions.filter { it.questionId == currentQuestionId }.associateBy { it.participantId }
        return currentBoard.map { entry ->
            val last = lastByPlayer[entry.participantId]
            StandingsEntry(
                participantId = entry.participantId,
                displayName = entry.displayName,
                isGuest = entry.isGuest,
                score = entry.score,
                rank = entry.rank,
                correctCount = entry.correctCount,
                answeredCount = entry.answeredCount,
                speedBonusTenths = entry.speedBonusTenths,
                totalTenths = entry.totalTenths,
                previousRank = previousRanks[entry.participantId],
                lastPointsTenths = last?.let { it.points * 10 + it.speedBonusTenths } ?: 0,
                avatar = entry.avatar,
            )
        }
    }
    /**
     * [question] as [you] see it at [number]. When the room shuffles choices, each Player gets the choices
     * of a multiple-choice question in their own order. True or false questions have no choices to shuffle.
     * Answers name a choice by its ID, so the order never changes the score.
     */
    private fun RoomRecord.playerQuestion(question: Question, number: Int, you: ParticipantRecord): PlayerQuestion {
        val shown = question.toPlayerQuestion(number)
        if (!shuffleChoices || you.role != RoomRole.PLAYER || shown !is PlayerQuestion.MultipleChoice) return shown
        return shown.copy(choices = SessionOrder.shuffle(shown.choices, SessionOrder.seed(id.value, you.id.value, question.id.value)))
    }

    /** Players who are in the room now. The Host never counts. */
    private suspend fun activePlayers(roomId: RoomId): Int =
        store.participants(roomId).count { it.role == RoomRole.PLAYER && it.leftAt == null }

    private fun checkPlayerLimit(limit: Int) {
        if (limit !in PlayerLimit.MIN..PlayerLimit.MAX) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "A Player limit is between ${PlayerLimit.MIN} and ${PlayerLimit.MAX}.")
        }
    }

    private fun validate(question: Question, answer: Answer) {
        if (answer is Answer.Text && answer.text.length > MAX_ANSWER_LENGTH) {
            throw HiveException(ErrorCode.INVALID_REQUEST, "Answers can be at most $MAX_ANSWER_LENGTH characters.")
        }
        val valid = when (question) {
            is Question.MultipleChoice -> answer is Answer.Text ||
                (answer is Answer.SelectedChoice && question.choices.any { it.id == answer.choiceId })
            is Question.TrueFalse -> answer is Answer.TrueFalse || answer is Answer.Text
            is Question.Identification -> answer is Answer.Text
        }
        if (!valid) throw HiveException(ErrorCode.INVALID_REQUEST, "That answer does not fit this question.")
    }

    /** Identifies the caller by reconnect credential first, then by account. */
    suspend fun authorize(roomId: RoomId, caller: Account?, participantToken: String?): ParticipantRecord {
        requireRoom(roomId)
        val participant = participantToken?.let { store.findParticipantByToken(roomId, Tokens.hash(it)) }
            ?: caller?.let { store.findParticipantByAccount(roomId, it.id) }
        return participant ?: throw HiveException(ErrorCode.NOT_A_PARTICIPANT, "Join this session first.")
    }

    private fun RoomRecord.publicSummary(now: Long = clock.nowMillis()) =
        summary().copy(status = effectiveStatus(now), acceptsAccounts = accountsSupported)

    private suspend fun requireRoom(roomId: RoomId) =
        store.findRoom(roomId) ?: throw HiveException(ErrorCode.ROOM_NOT_FOUND, "This session no longer exists.")

    private fun deniedMessage(code: ErrorCode) = when (code) {
        ErrorCode.SIGN_IN_REQUIRED -> "Sign in to join with an account, or join as a guest."
        ErrorCode.GUESTS_NOT_ALLOWED -> "This session accepts signed-in Players only."
        ErrorCode.GUESTS_ONLY -> "This session accepts guests only. Join as a guest."
        else -> "You cannot join this session."
    }

    private companion object {
        const val MAX_TITLE_LENGTH = 100
        const val MAX_QUESTIONS = 1_000
        const val MAX_ANSWER_LENGTH = QuestionDraft.MAX_ANSWER_LENGTH
        const val MAX_JOIN_ATTEMPTS = 3
    }
}
