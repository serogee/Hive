package io.github.serogee.hive.server

import io.github.serogee.hive.core.api.AccountProfile
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.BeeAvatar

/** Where the server keeps the name and bee avatar that each account shows in sessions. */
interface AccountProfiles {
    /** The account's display name, or null for an account the server has not seen. */
    suspend fun displayName(accountId: AccountId): String?

    /** Saves a display name that [io.github.serogee.hive.core.engine.DisplayNames] already accepted. */
    suspend fun setDisplayName(accountId: AccountId, name: String)

    /** The account's saved profile, or null for an account the server has not seen. */
    suspend fun profile(accountId: AccountId): AccountProfile? =
        displayName(accountId)?.let { AccountProfile(it, null) }

    /** Saves the account's validated display name and optional sanitized [BeeAvatar]. */
    suspend fun setProfile(accountId: AccountId, profile: AccountProfile) {
        setDisplayName(accountId, profile.displayName)
    }
}
