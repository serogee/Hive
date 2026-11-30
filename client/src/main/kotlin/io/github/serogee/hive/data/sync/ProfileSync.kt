package io.github.serogee.hive.data.sync

import io.github.serogee.hive.core.api.AccountProfile
import io.github.serogee.hive.core.model.BeeAvatar
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * The display name and optional custom bee avatar of a signed-in account, as this phone knows it.
 * [pending] / [avatarPending] stay true until the server has the local change.
 */
@Serializable
data class SavedAccountName(
    val accountId: String,
    val name: String,
    val pending: Boolean = false,
    val avatar: BeeAvatar? = null,
    val avatarPending: Boolean = false,
)

interface AccountNameStore {
    suspend fun accountName(): SavedAccountName?

    suspend fun setAccountName(name: SavedAccountName?)
}

/** The account's display name and bee avatar on the server. */
interface ProfileRemote {
    suspend fun profile(): AccountProfile

    suspend fun setProfile(profile: AccountProfile)
}

/**
 * Keeps the account's display name and bee avatar the same on the server and every phone. Changes made
 * offline wait on this phone and go to the server with the next sync.
 */
class ProfileSync(private val remote: ProfileRemote, private val store: AccountNameStore) {
    /** Sends waiting local profile edits, or else takes the profile that the server keeps. */
    suspend fun sync(accountId: String) {
        val saved = store.accountName()?.takeIf { it.accountId == accountId }
        if (saved != null && (saved.pending || saved.avatarPending)) {
            val remoteProfile = if (!saved.pending || !saved.avatarPending) remote.profile() else null
            val mergedName = if (saved.pending) saved.name else remoteProfile?.displayName ?: saved.name
            val mergedAvatar = if (saved.avatarPending) saved.avatar?.sanitized() else remoteProfile?.avatar?.sanitized()
            remote.setProfile(AccountProfile(mergedName, mergedAvatar))
            store.setAccountName(
                SavedAccountName(
                    accountId = accountId,
                    name = mergedName,
                    pending = false,
                    avatar = mergedAvatar,
                    avatarPending = false,
                ),
            )
        } else {
            val remoteProfile = remote.profile()
            store.setAccountName(
                SavedAccountName(
                    accountId = accountId,
                    name = remoteProfile.displayName,
                    avatar = remoteProfile.avatar?.sanitized(),
                ),
            )
        }
    }

    /** Saves [name] on this phone at once, and on the server when it answers. Returns whether the server has it. */
    suspend fun rename(accountId: String, name: String): Boolean {
        val existing = store.accountName()?.takeIf { it.accountId == accountId }
        val saved = SavedAccountName(
            accountId = accountId,
            name = name,
            pending = true,
            avatar = existing?.avatar,
            avatarPending = existing?.avatarPending ?: false,
        )
        store.setAccountName(saved)
        return try {
            val remoteAvatar = if (saved.avatarPending) saved.avatar else existing?.avatar ?: remote.profile().avatar
            val sanitizedAvatar = remoteAvatar?.sanitized()
            remote.setProfile(AccountProfile(name, sanitizedAvatar))
            store.setAccountName(saved.copy(pending = false, avatar = sanitizedAvatar, avatarPending = false))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline. The next sync sends it.
            false
        }
    }

    /** Saves [avatar] on this phone at once, and on the server when it answers. Returns whether the server has it. */
    suspend fun saveAvatar(accountId: String, fallbackName: String, avatar: BeeAvatar?): Boolean {
        val existing = store.accountName()?.takeIf { it.accountId == accountId }
        val currentName = existing?.name ?: fallbackName
        val sanitized = avatar?.sanitized()
        val saved = SavedAccountName(
            accountId = accountId,
            name = currentName,
            pending = existing?.pending ?: false,
            avatar = sanitized,
            avatarPending = true,
        )
        store.setAccountName(saved)
        return try {
            val targetName = if (saved.pending) currentName else existing?.name ?: remote.profile().displayName
            remote.setProfile(AccountProfile(targetName, sanitized))
            store.setAccountName(saved.copy(name = targetName, pending = false, avatarPending = false))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline. The next sync sends it.
            false
        }
    }

    /** After sign-out, so that the next account starts from its own profile. */
    suspend fun forget() = store.setAccountName(null)
}
