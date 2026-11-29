package io.github.serogee.hive.core.api

import io.github.serogee.hive.core.engine.RoomCodes

/**
 * The link in the QR code of a lobby: `hive://join?code=XXXXXX`, and for a session on a phone also
 * `&host=192.168.43.1:8090`.
 *
 * A link can come from any QR code or any app, so [parse] accepts only a valid session code and a
 * private IPv4 address. Anything else is refused, so that a link can never point the app at a server
 * on the internet.
 */
data class JoinLink(
    /** A normalized session code of [RoomCodes.LENGTH] characters. */
    val code: String,
    /** The Host phone's private IPv4 address, with an optional port. Null for an online session. */
    val host: String? = null,
) {
    init {
        require(validCode(code)) { "Not a session code: $code" }
        require(host == null || validHost(host)) { "Not a private IPv4 address: $host" }
    }

    override fun toString(): String = "$SCHEME://$HOST?code=$code" + (host?.let { "&host=$it" } ?: "")

    companion object {
        const val SCHEME = "hive"
        const val HOST = "join"

        /** The link for [code], or null when the code or the host is not valid. */
        fun of(code: String, host: String? = null): JoinLink? {
            val normalized = RoomCodes.normalize(code)
            return if (validCode(normalized) && (host == null || validHost(host))) JoinLink(normalized, host) else null
        }

        /** Reads a scanned or opened link. Returns null for anything that is not a Hive join link. */
        fun parse(raw: String): JoinLink? {
            val text = raw.trim()
            val prefix = "$SCHEME://$HOST"
            if (!text.startsWith(prefix, ignoreCase = true)) return null
            val rest = text.substring(prefix.length).removePrefix("/")
            if (!rest.startsWith("?")) return null
            val values = mutableMapOf<String, String>()
            for (pair in rest.substring(1).split('&')) {
                val parts = pair.split('=')
                if (parts.size != 2) return null
                val (key, value) = parts
                if (key !in setOf("code", "host") || values.put(key, value) != null) return null
            }
            val code = values["code"] ?: return null
            // A typed code may have spaces or dashes, but a link must have the code itself.
            if (RoomCodes.normalize(code) != code.uppercase()) return null
            return of(code, values["host"])
        }

        private fun validCode(code: String) = code.length == RoomCodes.LENGTH && code.all { it in RoomCodes.ALPHABET }

        /** A private IPv4 address (10.x, 172.16 to 172.31, 192.168), with an optional port. */
        fun validHost(host: String): Boolean {
            val address = host.substringBefore(':')
            val port = if (':' in host) host.substringAfter(':') else null
            if (port != null && (port.isEmpty() || port.length > 5 || !port.all { it in '0'..'9' } || port.toInt() !in 1..65_535)) return false
            val parts = address.split('.')
            if (parts.size != 4) return false
            val bytes = parts.map { part ->
                if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' } || (part.length > 1 && part[0] == '0')) return false
                part.toInt().takeIf { it <= 255 } ?: return false
            }
            return when (bytes[0]) {
                10 -> true
                172 -> bytes[1] in 16..31
                192 -> bytes[1] == 168
                else -> false
            }
        }
    }
}
