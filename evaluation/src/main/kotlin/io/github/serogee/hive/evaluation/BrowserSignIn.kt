package io.github.serogee.hive.evaluation

import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import java.awt.Desktop
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Signs in with Google through Supabase in the browser, with PKCE, and returns an access token.
 *
 * Supabase sends the browser back to [REDIRECT] with a one-time code, and this exchanges the code for
 * the token. The token stays in memory. It is never printed, written to a file, or sent anywhere but
 * to Supabase and the Hive server.
 */
class BrowserSignIn(private val supabaseUrl: String, private val publishableKey: String) {
    /** A random code verifier and its S256 challenge, as RFC 7636 describes. */
    data class Pkce(val verifier: String, val challenge: String) {
        companion object {
            fun challengeOf(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

            fun create(): Pkce {
                val bytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
                val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                return Pkce(verifier, challengeOf(verifier))
            }
        }
    }

    fun authorizeUrl(pkce: Pkce): String {
        fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8)
        return "${supabaseUrl.trimEnd('/')}/auth/v1/authorize?provider=google&redirect_to=${encode(REDIRECT)}" +
            "&code_challenge=${encode(pkce.challenge)}&code_challenge_method=s256"
    }

    /** Opens the browser and waits up to [timeoutMinutes] for the sign-in to come back. */
    suspend fun signIn(timeoutMinutes: Long = 3): String {
        val pkce = Pkce.create()
        val code = CompletableFuture<String>()
        val servers = listOf(InetAddress.getByName("127.0.0.1"), InetAddress.getByName("::1")).mapNotNull { address ->
            runCatching { HttpServer.create(InetSocketAddress(address, PORT), 0) }.getOrNull()
        }
        if (servers.isEmpty()) throw TrialException("Port $PORT is in use, so the browser cannot return the sign-in. Close the program that uses it.")
        servers.forEach { server ->
            server.createContext("/callback") { exchange ->
                val query = exchange.requestURI.rawQuery.orEmpty().split('&').filter { '=' in it }.associate {
                    it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
                }
                val received = query["code"]
                val page = if (received != null) {
                    code.complete(received)
                    "Signed in. You can close this tab and go back to the evaluation."
                } else {
                    code.completeExceptionally(TrialException("Sign-in did not finish: ${query["error_description"] ?: query["error"] ?: "no code"}"))
                    "Sign-in did not finish. Go back to the evaluation for details."
                }
                val bytes = "<!doctype html><meta charset=utf-8><title>Hive evaluation</title><p>$page</p>".toByteArray()
                exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
        }
        try {
            val url = authorizeUrl(pkce)
            val opened = runCatching {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(URI(url))
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (!opened) println("Open this address in a browser to sign in: $url")
            val received = runCatching { code.get(timeoutMinutes, TimeUnit.MINUTES) }.getOrElse {
                throw (it.cause as? TrialException) ?: TrialException("Sign-in did not come back within $timeoutMinutes minutes.")
            }
            return exchange(received, pkce.verifier)
        } finally {
            servers.forEach { it.stop(0) }
        }
    }

    private suspend fun exchange(code: String, verifier: String): String {
        HttpClient(OkHttp).use { http ->
            val body = buildJsonObject {
                put("auth_code", code)
                put("code_verifier", verifier)
            }
            val response = http.post("${supabaseUrl.trimEnd('/')}/auth/v1/token?grant_type=pkce") {
                header("apikey", publishableKey)
                setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
            val text = response.bodyAsText()
            if (!response.status.isSuccess()) throw TrialException("Supabase refused the sign-in code (HTTP ${response.status.value}).")
            return Json.parseToJsonElement(text).let { it as? JsonObject }?.get("access_token")?.jsonPrimitive?.content
                ?: throw TrialException("Supabase sent no access token.")
        }
    }

    companion object {
        const val PORT = 53682
        const val REDIRECT = "http://localhost:$PORT/callback"
    }
}
