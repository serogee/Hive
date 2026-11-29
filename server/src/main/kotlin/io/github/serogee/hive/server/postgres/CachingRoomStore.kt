package io.github.serogee.hive.server.postgres

import io.github.serogee.hive.core.engine.Progress
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.ParticipantId
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomStatus
import io.github.serogee.hive.host.AttemptRecord
import io.github.serogee.hive.host.ParticipantRecord
import io.github.serogee.hive.host.RoomRecord
import io.github.serogee.hive.host.RoomStore
import io.github.serogee.hive.host.SubmissionRecord
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Write-through in-memory cache in front of a persistent [RoomStore], for a single server process.
 *
 * Every mutation commits to [delegate] first and updates the cache only after it succeeds, so rooms
 * still survive restarts and deploys while hot-path reads (state, authorization, answers, results)
 * stay in memory. Ended rooms are bounded by [maxEndedRooms] so long-lived instances do not grow
 * without limit.
 */
class CachingRoomStore(
    private val delegate: RoomStore,
    private val maxEndedRooms: Int = DEFAULT_MAX_ENDED_ROOMS,
) : RoomStore {
    private data class CachedRoom(
        val room: RoomRecord,
        val participants: List<ParticipantRecord>,
        val submissions: List<SubmissionRecord>,
        val attempts: Map<ParticipantId, AttemptRecord>,
    )

    private val rooms = ConcurrentHashMap<RoomId, CachedRoom>()
    private val roomIdByCode = ConcurrentHashMap<String, RoomId>()
    private val roomIdByParticipant = ConcurrentHashMap<ParticipantId, RoomId>()
    private val locks = ConcurrentHashMap<RoomId, Mutex>()
    private val endedLock = Any()
    private val endedOrder = ArrayDeque<RoomId>()
    private val generation = AtomicLong(0)

    /** Drops all cached rooms after an out-of-band SQL mutation, such as account deletion. */
    fun invalidateAll() {
        generation.incrementAndGet()
        rooms.clear()
        roomIdByCode.clear()
        roomIdByParticipant.clear()
        synchronized(endedLock) { endedOrder.clear() }
    }

    private fun lockOf(roomId: RoomId): Mutex = locks.computeIfAbsent(roomId) { Mutex() }

    private suspend fun ensureLoaded(roomId: RoomId): CachedRoom? {
        rooms[roomId]?.let { return it }
        return lockOf(roomId).withLock {
            rooms[roomId]?.let { return@withLock it }
            val gen = generation.get()
            val room = delegate.findRoom(roomId) ?: return@withLock null
            val participants = delegate.participants(roomId)
            val submissions = delegate.submissions(roomId)
            val attempts = delegate.attempts(roomId).associateBy { it.participantId }
            val loaded = CachedRoom(room, participants, submissions, attempts)
            if (generation.get() == gen) store(loaded)
            loaded
        }
    }

    private fun store(entry: CachedRoom) {
        val roomId = entry.room.id
        if (entry.room.status == RoomStatus.ENDED && maxEndedRooms <= 0) {
            evict(roomId)
            return
        }
        rooms[roomId] = entry
        roomIdByCode[entry.room.code] = roomId
        entry.participants.forEach { roomIdByParticipant[it.id] = roomId }
        if (entry.room.status == RoomStatus.ENDED) {
            trackEnded(roomId)
        } else {
            synchronized(endedLock) { endedOrder.remove(roomId) }
        }
    }

    private fun trackEnded(roomId: RoomId) {
        val toEvict = mutableListOf<RoomId>()
        synchronized(endedLock) {
            endedOrder.remove(roomId)
            endedOrder.addLast(roomId)
            while (endedOrder.size > maxEndedRooms) {
                toEvict += endedOrder.removeFirst()
            }
        }
        toEvict.forEach(::evict)
    }

    private fun evict(roomId: RoomId) {
        val removed = rooms.remove(roomId) ?: return
        roomIdByCode.remove(removed.room.code, roomId)
        removed.participants.forEach { roomIdByParticipant.remove(it.id, roomId) }
        val lock = locks[roomId]
        if (lock != null && !lock.isLocked) locks.remove(roomId, lock)
    }

    private suspend fun updateCached(roomId: RoomId, write: suspend () -> Unit, transform: (CachedRoom) -> CachedRoom) {
        lockOf(roomId).withLock {
            val gen = generation.get()
            write()
            if (generation.get() != gen) return@withLock
            rooms[roomId]?.let { store(transform(it)) }
        }
    }

    override suspend fun insertRoom(room: RoomRecord, host: ParticipantRecord) {
        lockOf(room.id).withLock {
            val gen = generation.get()
            delegate.insertRoom(room, host)
            if (generation.get() == gen) {
                store(CachedRoom(room, listOf(host), emptyList(), emptyMap()))
            }
        }
    }

    override suspend fun findRoom(id: RoomId): RoomRecord? = ensureLoaded(id)?.room

    override suspend fun findRoomByCode(code: String): RoomRecord? {
        roomIdByCode[code]?.let { id ->
            rooms[id]?.room?.takeIf { it.code == code }?.let { return it }
        }
        val found = delegate.findRoomByCode(code) ?: return null
        return ensureLoaded(found.id)?.room ?: found
    }

    override suspend fun activeRooms(): List<RoomRecord> = delegate.activeRooms()

    override suspend fun roomsHostedBy(accountId: AccountId): List<RoomRecord> = delegate.roomsHostedBy(accountId)

    override suspend fun roomsPlayedBy(accountId: AccountId): List<RoomRecord> = delegate.roomsPlayedBy(accountId)

    override suspend fun updateProgress(roomId: RoomId, progress: Progress, revision: Long) {
        updateCached(
            roomId,
            write = { delegate.updateProgress(roomId, progress, revision) },
            transform = { current -> current.copy(room = current.room.with(progress, revision)) },
        )
    }

    override suspend fun updateSettings(room: RoomRecord) {
        updateCached(
            room.id,
            write = { delegate.updateSettings(room) },
            transform = { current -> current.copy(room = room) },
        )
    }

    override suspend fun insertParticipant(participant: ParticipantRecord, revision: Long) {
        updateCached(
            participant.roomId,
            write = { delegate.insertParticipant(participant, revision) },
            transform = { current ->
                current.copy(
                    room = current.room.copy(revision = revision),
                    participants = current.participants + participant,
                )
            },
        )
    }

    override suspend fun replaceParticipantToken(participantId: ParticipantId, tokenHash: String) {
        val roomId = roomIdByParticipant[participantId]
        if (roomId == null) {
            delegate.replaceParticipantToken(participantId, tokenHash)
            return
        }
        updateCached(
            roomId,
            write = { delegate.replaceParticipantToken(participantId, tokenHash) },
            transform = { current ->
                current.copy(
                    participants = current.participants.map { participant ->
                        if (participant.id == participantId) participant.copy(tokenHash = tokenHash) else participant
                    },
                )
            },
        )
    }

    override suspend fun findParticipantByToken(roomId: RoomId, tokenHash: String): ParticipantRecord? =
        ensureLoaded(roomId)?.participants?.firstOrNull { it.tokenHash == tokenHash }

    override suspend fun findParticipantByAccount(roomId: RoomId, accountId: AccountId): ParticipantRecord? =
        ensureLoaded(roomId)?.participants?.firstOrNull { it.accountId == accountId }

    override suspend fun participants(roomId: RoomId): List<ParticipantRecord> =
        ensureLoaded(roomId)?.participants.orEmpty()

    override suspend fun participantsByRooms(roomIds: Collection<RoomId>): Map<RoomId, List<ParticipantRecord>> {
        val distinct = roomIds.distinct()
        if (distinct.isEmpty()) return emptyMap()
        val result = mutableMapOf<RoomId, List<ParticipantRecord>>()
        val missing = mutableListOf<RoomId>()
        for (id in distinct) {
            val cached = rooms[id]
            if (cached != null) result[id] = cached.participants else missing += id
        }
        if (missing.isNotEmpty()) result.putAll(delegate.participantsByRooms(missing))
        return result
    }

    override suspend fun insertSubmission(submission: SubmissionRecord, revision: Long) {
        updateCached(
            submission.roomId,
            write = { delegate.insertSubmission(submission, revision) },
            transform = { current ->
                current.copy(
                    room = current.room.copy(revision = revision),
                    submissions = current.submissions + submission,
                )
            },
        )
    }

    override suspend fun findSubmissionByKey(roomId: RoomId, participantId: ParticipantId, idempotencyKey: String): SubmissionRecord? =
        ensureLoaded(roomId)?.submissions?.firstOrNull { it.participantId == participantId && it.idempotencyKey == idempotencyKey }

    override suspend fun findSubmission(roomId: RoomId, participantId: ParticipantId, questionId: QuestionId): SubmissionRecord? =
        ensureLoaded(roomId)?.submissions?.firstOrNull { it.participantId == participantId && it.questionId == questionId }

    override suspend fun submissions(roomId: RoomId): List<SubmissionRecord> =
        ensureLoaded(roomId)?.submissions.orEmpty()

    override suspend fun submissionsByRooms(roomIds: Collection<RoomId>): Map<RoomId, List<SubmissionRecord>> {
        val distinct = roomIds.distinct()
        if (distinct.isEmpty()) return emptyMap()
        val result = mutableMapOf<RoomId, List<SubmissionRecord>>()
        val missing = mutableListOf<RoomId>()
        for (id in distinct) {
            val cached = rooms[id]
            if (cached != null) result[id] = cached.submissions else missing += id
        }
        if (missing.isNotEmpty()) result.putAll(delegate.submissionsByRooms(missing))
        return result
    }

    override suspend fun activeMembershipsOf(accountId: AccountId): List<ParticipantRecord> =
        delegate.activeMembershipsOf(accountId)

    override suspend fun setLeft(participant: ParticipantRecord, leftAt: Long?, revision: Long) {
        updateCached(
            participant.roomId,
            write = { delegate.setLeft(participant, leftAt, revision) },
            transform = { current ->
                current.copy(
                    room = current.room.copy(revision = revision),
                    participants = current.participants.map { existing ->
                        if (existing.id == participant.id) existing.copy(leftAt = leftAt) else existing
                    },
                )
            },
        )
    }

    override suspend fun findAttempt(roomId: RoomId, participantId: ParticipantId): AttemptRecord? =
        ensureLoaded(roomId)?.attempts?.get(participantId)

    override suspend fun attempts(roomId: RoomId): List<AttemptRecord> =
        ensureLoaded(roomId)?.attempts?.values?.sortedBy { it.participantId.value }.orEmpty()

    override suspend fun saveAttempt(attempt: AttemptRecord, revision: Long) {
        updateCached(
            attempt.roomId,
            write = { delegate.saveAttempt(attempt, revision) },
            transform = { current ->
                current.copy(
                    room = current.room.copy(revision = revision),
                    attempts = current.attempts + (attempt.participantId to attempt),
                )
            },
        )
    }

    companion object {
        const val DEFAULT_MAX_ENDED_ROOMS = 64
    }
}
