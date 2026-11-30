package io.github.serogee.hive.server

import io.github.serogee.hive.core.api.AccountProfile
import io.github.serogee.hive.core.api.ErrorCode
import io.github.serogee.hive.core.engine.DisplayNames
import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.host.AccountVerifier
import io.github.serogee.hive.host.HiveException
import io.github.serogee.hive.host.requireAccount
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put

/**
 * The signed-in account. Mount inside `route("/v1")`. [deleter] is null when this server cannot delete
 * accounts, and [profiles] is null when it keeps no accounts.
 */
fun Route.accountRoutes(
    accounts: AccountVerifier,
    deleter: AccountDeleter? = null,
    profiles: AccountProfiles? = null,
    withHostedRoomLocks: suspend (AccountId, suspend () -> List<EndedRoom>) -> List<EndedRoom> = { _, block -> block() },
    onRoomsEnded: suspend (List<EndedRoom>) -> Unit = {},
) {
    get("/me") {
        call.respond(call.requireAccount(accounts, "You are not signed in."))
    }

    get("/account/profile") {
        val account = call.requireAccount(accounts, "Sign in to see your display name.")
        val profile = profiles?.profile(account.id) ?: AccountProfile(account.displayName, account.avatar)
        call.respond(profile)
    }

    put("/account/profile") {
        val account = call.requireAccount(accounts, "Sign in to change your display name.")
        val keep = profiles ?: throw HiveException(ErrorCode.AUTH_NOT_CONFIGURED, "This server cannot keep display names.")
        val incoming = call.receive<AccountProfile>()
        val name = DisplayNames.normalize(incoming.displayName)
            ?: throw HiveException(ErrorCode.INVALID_REQUEST, "Enter a name of up to ${DisplayNames.MAX_LENGTH} characters.")
        val saved = AccountProfile(name, incoming.avatar?.sanitized())
        keep.setProfile(account.id, saved)
        call.respond(saved)
    }

    delete("/account") {
        val account = call.requireAccount(accounts, "Sign in to delete your account.")
        val delete = deleter ?: throw HiveException(ErrorCode.AUTH_NOT_CONFIGURED, "This server cannot delete accounts yet.")
        val ended = withHostedRoomLocks(account.id) { delete.delete(account.id) }
        onRoomsEnded(ended)
        call.respond(HttpStatusCode.NoContent)
    }
}
