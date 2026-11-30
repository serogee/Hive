package io.github.serogee.hive.server.demo

import io.github.serogee.hive.core.api.Account
import io.github.serogee.hive.core.api.AccountProfile
import io.github.serogee.hive.core.api.AuthSession
import io.github.serogee.hive.core.api.ErrorCode
import io.github.serogee.hive.core.api.HiveJson
import io.github.serogee.hive.core.engine.Clock
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.host.AccountVerifier
import io.github.serogee.hive.host.HiveException
import io.github.serogee.hive.host.Tokens
import io.github.serogee.hive.server.AccountProfiles
import java.sql.Types

/**
 * Simulated sign-in for the fictional demo accounts.
 *
 * Sessions are opaque tokens stored in the demo database, so they work only on this server.
 */
class DemoAccounts(private val db: DemoDatabase, private val clock: Clock = Clock.System) : AccountVerifier, AccountProfiles {
    suspend fun login(username: String, password: String): AuthSession {
        val account = db.read { connection ->
            connection.prepareStatement(
                "SELECT id, display_name, password_hash, avatar_json FROM accounts WHERE username = ?",
            ).use { statement ->
                statement.setString(1, username.trim().lowercase())
                statement.executeQuery().use { row ->
                    if (row.next() && row.getString("password_hash") == Tokens.hash(password)) {
                        Account(AccountId(row.getString("id")), row.getString("display_name"), decodeAvatar(row.getString("avatar_json")))
                    } else {
                        null
                    }
                }
            }
        } ?: throw HiveException(ErrorCode.INVALID_CREDENTIALS, "The username or password is incorrect.")

        val token = Tokens.newToken()
        db.write { connection ->
            connection.prepareStatement(
                "INSERT INTO sessions (token_hash, account_id, created_at) VALUES (?, ?, ?)",
            ).use {
                it.setString(1, Tokens.hash(token))
                it.setString(2, account.id.value)
                it.setLong(3, clock.nowMillis())
                it.executeUpdate()
            }
        }
        return AuthSession(token, account)
    }

    suspend fun logout(accessToken: String) {
        db.write { connection ->
            connection.prepareStatement("DELETE FROM sessions WHERE token_hash = ?").use {
                it.setString(1, Tokens.hash(accessToken))
                it.executeUpdate()
            }
        }
    }

    override suspend fun verify(accessToken: String): Account? = db.read { connection ->
        connection.prepareStatement(
            """
            SELECT accounts.id, accounts.display_name, accounts.avatar_json FROM sessions
            JOIN accounts ON accounts.id = sessions.account_id
            WHERE sessions.token_hash = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setString(1, Tokens.hash(accessToken))
            statement.executeQuery().use { row ->
                if (row.next()) Account(AccountId(row.getString(1)), row.getString(2), decodeAvatar(row.getString(3))) else null
            }
        }
    }

    override suspend fun displayName(accountId: AccountId): String? = profile(accountId)?.displayName

    /** A demo account has no other name, so the chosen name replaces it. */
    override suspend fun setDisplayName(accountId: AccountId, name: String) {
        db.write { connection ->
            connection.prepareStatement("UPDATE accounts SET display_name = ? WHERE id = ?").use {
                it.setString(1, name)
                it.setString(2, accountId.value)
                it.executeUpdate()
            }
        }
    }

    override suspend fun profile(accountId: AccountId): AccountProfile? = db.read { connection ->
        connection.prepareStatement("SELECT display_name, avatar_json FROM accounts WHERE id = ?").use {
            it.setString(1, accountId.value)
            it.executeQuery().use { rows ->
                if (rows.next()) AccountProfile(rows.getString(1), decodeAvatar(rows.getString(2))) else null
            }
        }
    }

    override suspend fun setProfile(accountId: AccountId, profile: AccountProfile) {
        db.write { connection ->
            connection.prepareStatement("UPDATE accounts SET display_name = ?, avatar_json = ? WHERE id = ?").use {
                it.setString(1, profile.displayName)
                val encoded = profile.avatar?.sanitized()?.let { avatar -> HiveJson.encodeToString(BeeAvatar.serializer(), avatar) }
                if (encoded != null) it.setString(2, encoded) else it.setNull(2, Types.VARCHAR)
                it.setString(3, accountId.value)
                it.executeUpdate()
            }
        }
    }

    private fun decodeAvatar(raw: String?): BeeAvatar? = raw?.let {
        runCatching { HiveJson.decodeFromString(BeeAvatar.serializer(), it).sanitized() }.getOrNull()
    }
}
