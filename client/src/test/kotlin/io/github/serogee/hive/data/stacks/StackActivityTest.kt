package io.github.serogee.hive.data.stacks

import io.github.serogee.hive.core.model.StackId
import kotlin.test.Test
import kotlin.test.assertEquals

class StackActivityTest {
    @Test
    fun `mergeStackActivity picks the newest timestamp without mutating sync updatedAt`() {
        val editedOnly = StackSummary(
            id = StackId("s-edit"),
            title = "Edited",
            description = "",
            questionCount = 4,
            updatedAt = 5_000L,
            lastOpenedAt = 5_000L,
        )
        val reviewedMoreRecently = StackSummary(
            id = StackId("s-review"),
            title = "Reviewed",
            description = "",
            questionCount = 6,
            updatedAt = 2_000L,
            lastOpenedAt = 8_000L,
        )
        val hostedMostRecently = StackSummary(
            id = StackId("s-host"),
            title = "Hosted",
            description = "",
            questionCount = 10,
            updatedAt = 3_000L,
            lastOpenedAt = 4_000L,
        )

        val merged = mergeStackActivity(
            stacks = listOf(editedOnly, reviewedMoreRecently, hostedMostRecently),
            openedAt = mapOf(
                "s-edit" to 1_000L,
                "s-review" to 6_000L,
                "s-host" to 9_500L,
            ),
        )

        assertEquals(5_000L, merged[0].lastOpenedAt)
        assertEquals(5_000L, merged[0].updatedAt)

        assertEquals(8_000L, merged[1].lastOpenedAt)
        assertEquals(2_000L, merged[1].updatedAt)

        assertEquals(9_500L, merged[2].lastOpenedAt)
        assertEquals(3_000L, merged[2].updatedAt)
    }
}
