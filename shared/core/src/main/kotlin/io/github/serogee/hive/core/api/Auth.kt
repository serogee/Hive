package io.github.serogee.hive.core.api

import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.BeeAvatar
import kotlinx.serialization.Serializable

@Serializable
data class Account(
    val id: AccountId,
    val displayName: String,
    val avatar: BeeAvatar? = null,
)

/** What an account shows to others. [displayName] and [avatar] appear in sessions, on every phone. */
@Serializable
data class AccountProfile(
    val displayName: String,
    val avatar: BeeAvatar? = null,
)

@Serializable
data class DemoLoginRequest(
    val username: String,
    val password: String,
)

/** A signed-in session. Send [accessToken] as a bearer token. */
@Serializable
data class AuthSession(
    val accessToken: String,
    val account: Account,
)
