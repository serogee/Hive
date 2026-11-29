package io.github.serogee.hive.evaluation

import java.io.File
import java.util.Properties

/** The Hive settings of this Windows user, from the same Gradle file that the app build reads. */
data class LocalSettings(val serverUrl: String?, val supabaseUrl: String?, val supabaseKey: String?) {
    companion object {
        fun file(): File {
            val home = System.getenv("GRADLE_USER_HOME")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), ".gradle").path
            return File(home, "gradle.properties")
        }

        fun read(file: File = file()): LocalSettings {
            val properties = Properties()
            if (file.isFile) file.inputStream().use { properties.load(it) }
            fun value(name: String) = properties.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }
            return LocalSettings(value("hive.serverUrl"), value("hive.supabaseUrl"), value("hive.supabaseKey"))
        }
    }
}

/** A typed phone address, such as 192.168.43.1:8090, as an http URL with the phone port. */
fun phoneUrl(raw: String): String {
    val text = raw.trim().removeSuffix("/")
    val withScheme = if (text.startsWith("http://") || text.startsWith("https://")) text else "http://$text"
    val authority = withScheme.substringAfter("://").substringBefore('/')
    return if (':' in authority) withScheme else withScheme.replaceFirst(authority, "$authority:$PHONE_PORT")
}

/** The port of the room server on a Host's phone. */
const val PHONE_PORT = 8090
