package io.github.serogee.hive.server.postgres

import io.github.serogee.hive.core.api.Account
import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.JoinRoomRequest
import io.github.serogee.hive.core.api.PlayerCommand
import io.github.serogee.hive.core.api.SubmitAnswerRequest
import io.github.serogee.hive.core.engine.Progress
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.Answer
import io.github.serogee.hive.core.model.ChoiceId
import io.github.serogee.hive.core.model.ParticipantId
import io.github.serogee.hive.core.model.QuestionId
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.RoomStatus
import io.github.serogee.hive.core.sample.SampleStacks
import io.github.serogee.hive.host.AttemptRecord
import io.github.serogee.hive.host.InMemoryRoomStore
import io.github.serogee.hive.host.ParticipantRecord
import io.github.serogee.hive.host.RoomRecord
import io.github.serogee.hive.host.RoomService
import io.github.serogee.hive.host.RoomStore
import io.github.serogee.hive.host.SubmissionRecord
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

class CachingRoomStoreTest {
    private val alex = Account(AccountId("account-alex"), "Alex Rivera")
    private val sam = Account(AccountId("account-sam"), "Sam Cruz")
    private val q1 = QuestionId("nf-q1")
    private val rightQ1 = Answer.SelectedChoice(ChoiceId("nf-q1-c3"))

    /** Counts delegate reads and optionally fails writes to test cache consistency. */
    private class CountingRoomStore(private val backing: RoomStore) : RoomStore {
        val reads = AtomicInteger(0)
        val batchReads = AtomicInteger(0)
        val writes = AtomicInteger(0)
        var failNextWrite: Boolean = false

        private fun checkWrite() {
            if (failNextWrite) {
                failNextWrite = false
                throw IllegalStateException("simulated write failure")
            }
            writes.incrementAndGet()
        }

        override suspend fun insertRoom(room: RoomRecord, host: ParticipantRecord) {
            checkWrite()
            backing.insertRoom(room, host)
        }

        override suspend fun findRoom(id: RoomId): RoomRecord? {
            reads.incrementAndGet()
            return backing.findRoom(id)
        }

        override suspend fun findRoomByCode(code: String): RoomRecord? {
            reads.incrementAndGet()
            return backing.findRoomByCode(code)
        }

        override suspend fun activeRooms(): List<RoomRecord> {
            reads.incrementAndGet()
            return backing.activeRooms()
        }

        override suspend fun roomsHostedBy(accountId: AccountId): List<RoomRecord> {
            reads.incrementAndGet()
            return backing.roomsHostedBy(accountId)
        }

        override suspend fun roomsPlayedBy(accountId: AccountId): List<RoomRecord> {
            reads.incrementAndGet()
            return backing.roomsPlayedBy(accountId)
        }

        override suspend fun updateProgress(roomId: RoomId, progress: Progress, revision: Long) {
            checkWrite()
            backing.updateProgress(roomId, progress, revision)
        }

        override suspend fun updateSettings(room: RoomRecord) {
            checkWrite()
            backing.updateSettings(room)
        }

        override suspend fun insertParticipant(participant: ParticipantRecord, revision: Long) {
            checkWrite()
            backing.insertParticipant(participant, revision)
        }

        override suspend fun replaceParticipantToken(participantId: ParticipantId, tokenHash: String) {
            checkWrite()
            backing.replaceParticipantToken(participantId, tokenHash)
        }

        override suspend fun findParticipantByToken(roomId: RoomId, tokenHash: String): ParticipantRecord? {
            reads.incrementAndGet()
            return backing.findParticipantByToken(roomId, tokenHash)
        }

        override suspend fun findParticipantByAccount(roomId: RoomId, accountId: AccountId): ParticipantRecord? {
            reads.incrementAndGet()
            return backing.findParticipantByAccount(roomId, accountId)
        }

        override suspend fun participants(roomId: RoomId): List<ParticipantRecord> {
            reads.incrementAndGet()
            return backing.participants(roomId)
        }

        override suspend fun participantsByRooms(roomIds: Collection<RoomId>): Map<RoomId, List<ParticipantRecord>> {
            batchReads.incrementAndGet()
            return backing.participantsByRooms(roomIds)
        }

        override suspend fun insertSubmission(submission: SubmissionRecord, revision: Long) {
            checkWrite()
            backing.insertSubmission(submission, revision)
        }

        override suspend fun findSubmissionByKey(roomId: RoomId, participantId: ParticipantId, idempotencyKey: String): SubmissionRecord? {
            reads.incrementAndGet()
            return backing.findSubmissionByKey(roomId, participantId, idempotencyKey)
        }

        override suspend fun findSubmission(roomId: RoomId, participantId: ParticipantId, questionId: QuestionId): SubmissionRecord? {
            reads.incrementAndGet()
            return backing.findSubmission(roomId, participantId, questionId)
        }

        override suspend fun submissions(roomId: RoomId): List<SubmissionRecord> {
            reads.incrementAndGet()
            return backing.submissions(roomId)
        }

        override suspend fun submissionsByRooms(roomIds: Collection<RoomId>): Map<RoomId, List<SubmissionRecord>> {
            batchReads.incrementAndGet()
            return backing.submissionsByRooms(roomIds)
        }

        override suspend fun activeMembershipsOf(accountId: AccountId): List<ParticipantRecord> {
            reads.incrementAndGet()
            return backing.activeMembershipsOf(accountId)
        }

        override suspend fun setLeft(participant: ParticipantRecord, leftAt: Long?, revision: Long) {
            checkWrite()
            backing.setLeft(participant, leftAt, revision)
        }

        override suspend fun findAttempt(roomId: RoomId, participantId: ParticipantId): AttemptRecord? {
            reads.incrementAndGet()
            return backing.findAttempt(roomId, participantId)
        }

        override suspend fun attempts(roomId: RoomId): List<AttemptRecord> {
            reads.incrementAndGet()
            return backing.attempts(roomId)
        }

        override suspend fun saveAttempt(attempt: AttemptRecord, revision: Long) {
            checkWrite()
            backing.saveAttempt(attempt, revision)
        }
    }

    private fun withService(store: RoomStore, block: suspend (RoomService) -> Unit) = runBlocking {
        val timers = CoroutineScope(SupervisorJob())
        try {
            block(RoomService(store, clock = { 5_000L }, requireAccountToHost = true, timers = timers))
        } finally {
            timers.cancel()
        }
    }

    @Test
    fun discussionGameplayServesReadsFromMemoryWithoutDelegateReads() {
        val backing = InMemoryRoomStore()
        val spy = CountingRoomStore(backing)
        val cache = CachingRoomStore(spy)

        withService(cache) { service ->
            val host = service.createRoom(alex, CreateRoomRequest(SampleStacks.networkingFundamentals, RoomMode.DISCUSSION))
            // Reset counts after room creation (code uniqueness check reads once on creation).
            spy.reads.set(0)
            spy.writes.set(0)

            val players = (1..5).map { number ->
                service.join(host.room.id, null, JoinRoomRequest("Player $number", asGuest = true), null)
            }
            service.command(host.room.id, alex, null, HostCommand.Start)
            players.forEach { player ->
                val state = service.state(host.room.id, null, player.participantToken)
                assertEquals(1, state.live?.question?.number)
            }
            players.forEachIndexed { index, player ->
                service.submitAnswer(host.room.id, null, player.participantToken, SubmitAnswerRequest(q1, rightQ1, "key-$index"))
            }
            service.command(host.room.id, alex, null, HostCommand.CloseQuestion)
            service.command(host.room.id, alex, null, HostCommand.NextQuestion)
            players.forEach { player ->
                val state = service.state(host.room.id, null, player.participantToken)
                assertEquals(2, state.live?.question?.number)
            }
            service.command(host.room.id, alex, null, HostCommand.EndRoom)
            players.forEach { player ->
                val results = service.results(host.room.id, null, player.participantToken)
                assertEquals(5, results.leaderboard.size)
            }

            assertEquals(0, spy.reads.get(), "hot-path gameplay reads must stay in memory")
            assertTrue(spy.writes.get() > 0, "mutations must still write through to the delegate")
            assertEquals(RoomStatus.ENDED, backing.findRoom(host.room.id)?.status)
            assertEquals(5, backing.submissions(host.room.id).size)
        }
    }

    @Test
    fun coldCacheLoadsOnceAfterRestartAndTracksTokenReplacementsAndAttempts() {
        val backing = InMemoryRoomStore()
        var roomId: RoomId? = null
        var roomCode = ""
        var guestToken = ""
        withService(CachingRoomStore(backing)) { service ->
            val host = service.createRoom(alex, CreateRoomRequest(SampleStacks.networkingFundamentals, RoomMode.ASYNCHRONOUS))
            roomId = host.room.id
            roomCode = host.room.code
            service.command(host.room.id, alex, null, HostCommand.Start)
            val guest = service.join(host.room.id, null, JoinRoomRequest("Jamie", asGuest = true), null)
            guestToken = guest.participantToken
            service.join(host.room.id, sam, JoinRoomRequest("Sam", asGuest = false), null)
            service.attempt(host.room.id, null, guestToken, PlayerCommand.StartAttempt)
            service.attempt(host.room.id, null, guestToken, PlayerCommand.NextQuestion)
        }

        // Simulate a server restart with a fresh cache in front of the same persistent store.
        val spy = CountingRoomStore(backing)
        val fresh = CachingRoomStore(spy)
        withService(fresh) { service ->
            val id = assertNotNull(roomId)
            assertEquals(id, service.lookup(roomCode).id)
            val readsAfterLoad = spy.reads.get()
            assertTrue(readsAfterLoad > 0)

            // Subsequent room reads stay in memory.
            val state = service.state(id, null, guestToken)
            assertEquals(2, state.live?.question?.number)
            assertEquals(readsAfterLoad, spy.reads.get())

            // Rejoining as a signed-in account checks active memberships across rooms, then token auth stays in memory.
            val rejoined = service.join(id, sam, JoinRoomRequest("Sam", asGuest = false), null)
            val readsAfterRejoin = spy.reads.get()
            assertEquals(rejoined.participant.id, service.authorize(id, null, rejoined.participantToken).id)
            assertEquals(readsAfterRejoin, spy.reads.get())
        }
    }

    @Test
    fun failedWritesDoNotDirtyCachedState() {
        val backing = InMemoryRoomStore()
        val spy = CountingRoomStore(backing)
        val cache = CachingRoomStore(spy)

        withService(cache) { service ->
            val host = service.createRoom(alex, CreateRoomRequest(SampleStacks.networkingFundamentals, RoomMode.DISCUSSION))
            spy.failNextWrite = true
            assertFailsWith<IllegalStateException> {
                service.command(host.room.id, alex, null, HostCommand.Start)
            }
            assertEquals(RoomStatus.LOBBY, cache.findRoom(host.room.id)?.status)

            spy.failNextWrite = true
            assertFailsWith<IllegalStateException> {
                service.command(
                    host.room.id,
                    alex,
                    null,
                    HostCommand.UpdateSettings(
                        "Should Not Stick",
                        AdmissionPolicy.GUESTS_ONLY,
                        speedScoring = false,
                        timeTiebreak = true,
                    ),
                )
            }
            assertEquals(host.room.title, cache.findRoom(host.room.id)?.title)
        }
    }

    @Test
    fun endedRoomsEvictOldestBeyondTheLimitWhileActiveRoomsStayCached() {
        val backing = InMemoryRoomStore()
        val spy = CountingRoomStore(backing)
        val cache = CachingRoomStore(spy, maxEndedRooms = 2)

        withService(cache) { service ->
            val active = service.createRoom(alex, CreateRoomRequest(SampleStacks.networkingFundamentals, RoomMode.DISCUSSION))
            val ended = (1..3).map {
                val created = service.createRoom(alex, CreateRoomRequest(SampleStacks.networkingFundamentals, RoomMode.DISCUSSION))
                service.command(created.room.id, alex, null, HostCommand.EndRoom)
                created.room.id
            }
            spy.reads.set(0)

            // Active room and the two most recently ended rooms are still cached.
            assertNotNull(cache.findRoom(active.room.id))
            assertNotNull(cache.findRoom(ended[1]))
            assertNotNull(cache.findRoom(ended[2]))
            assertEquals(0, spy.reads.get())

            // The oldest ended room was evicted, so reading it hits the delegate again.
            assertNotNull(cache.findRoom(ended[0]))
            assertTrue(spy.reads.get() > 0)
        }
    }

    @Test
    fun batchReadsUseCacheAndFetchOnlyMissingRooms() = runBlocking {
        val backing = InMemoryRoomStore()
        var cachedId: RoomId? = null
        var uncachedId: RoomId? = null
        withService(CachingRoomStore(backing)) { service ->
            cachedId = service.createRoom(alex, CreateRoomRequest(SampleStacks.networkingFundamentals, RoomMode.DISCUSSION)).room.id
            uncachedId = service.createRoom(alex, CreateRoomRequest(SampleStacks.networkingFundamentals, RoomMode.DISCUSSION)).room.id
        }

        val spy = CountingRoomStore(backing)
        val cache = CachingRoomStore(spy)
        val first = assertNotNull(cachedId)
        val second = assertNotNull(uncachedId)

        // Warm only the first room.
        assertNotNull(cache.findRoom(first))
        spy.batchReads.set(0)

        val participants = cache.participantsByRooms(listOf(first, second))
        assertEquals(setOf(first, second), participants.keys)
        assertEquals(1, spy.batchReads.get())

        val cachedOnly = cache.participantsByRooms(listOf(first))
        assertEquals(setOf(first), cachedOnly.keys)
        assertEquals(1, spy.batchReads.get(), "all-cached batch read must not hit the delegate")
    }
}
