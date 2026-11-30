package io.github.serogee.hive.ui.rooms

import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomStatus

/** Source filter for the Sessions tab list. */
enum class SessionFilter(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    LOCAL("Local"),
}

/** One hosted room entry annotated with whether it lives on the online server or this phone. */
data class SessionItem(
    val room: RoomSummary,
    val isOnline: Boolean,
)

/** Sessions partitioned by lifecycle rather than hosting location. */
data class SessionSections(
    val active: List<SessionItem>,
    val ended: List<SessionItem>,
)

/**
 * Combines phone-hosted and online rooms, deduplicates by room ID, applies [filter], sorts newest
 * first by [RoomSummary.createdAt], and separates active rooms from ended rooms.
 */
internal fun organizeSessions(
    local: List<RoomSummary>,
    online: List<RoomSummary>,
    filter: SessionFilter,
): SessionSections {
    val merged = LinkedHashMap<RoomId, SessionItem>(local.size + online.size)
    local.forEach { merged[it.id] = SessionItem(it, isOnline = false) }
    online.forEach { merged[it.id] = SessionItem(it, isOnline = true) }

    val sorted = merged.values
        .filter { item ->
            when (filter) {
                SessionFilter.ALL -> true
                SessionFilter.ONLINE -> item.isOnline
                SessionFilter.LOCAL -> !item.isOnline
            }
        }
        .sortedWith(
            compareByDescending<SessionItem> { it.room.createdAt ?: Long.MIN_VALUE }
                .thenBy { it.room.title.lowercase() },
        )

    val (ended, active) = sorted.partition { it.room.status == RoomStatus.ENDED }
    return SessionSections(active = active, ended = ended)
}
