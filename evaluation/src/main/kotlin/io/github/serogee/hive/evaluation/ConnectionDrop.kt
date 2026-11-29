package io.github.serogee.hive.evaluation

import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

/** How the reconnect test takes the network away from the benchmark. */
interface ConnectionDrop {
    val label: String

    /** Takes the network to [baseUrl] away. */
    fun cut(baseUrl: String)

    /** Gives the network back. */
    fun restore()

    /** Drops nothing but the WebSocket. The network itself stays up. */
    object Software : ConnectionDrop {
        override val label = "software (the benchmark closes its connection)"

        override fun cut(baseUrl: String) = Unit

        override fun restore() = Unit
    }

    /**
     * Blocks this Java program's traffic to the server with a Windows Firewall rule, as when the
     * network goes away. The rule has one clear name, so that a leftover rule is easy to find, and
     * [restore], a shutdown hook, and the start of the next run all remove it.
     */
    class Firewall : ConnectionDrop {
        override val label = "Windows Firewall rule \"$RULE_NAME\" blocks this program's traffic"

        private val program = ProcessHandle.current().info().command().orElse(null)

        init {
            check(program != null) { "The path of this Java program is unknown, so the firewall rule cannot name it." }
            Runtime.getRuntime().addShutdownHook(Thread { removeRule() })
        }

        override fun cut(baseUrl: String) {
            val host = URI(baseUrl).host
            val addresses = InetAddress.getAllByName(host).joinToString(",") { it.hostAddress.substringBefore('%') }
            val created = netsh(
                "add", "rule", "name=$RULE_NAME", "dir=out", "action=block", "enable=yes", "program=$program", "remoteip=$addresses",
            )
            if (!created) throw TrialException("Windows Firewall did not add the rule \"$RULE_NAME\".")
        }

        override fun restore() {
            if (!removeRule()) throw TrialException("Windows Firewall did not remove the rule \"$RULE_NAME\". Remove it in Windows Defender Firewall.")
        }

        companion object {
            const val RULE_NAME = "Hive evaluation reconnect drop"

            /** Removes the rule. Returns false only when a rule stays. */
            fun removeRule(): Boolean {
                netsh("delete", "rule", "name=$RULE_NAME")
                return !netsh("show", "rule", "name=$RULE_NAME")
            }

            /** Whether this program runs with administrator rights, which firewall rules need. */
            fun isAdministrator(): Boolean = run("net", "session")

            private fun netsh(vararg arguments: String) = run("netsh", "advfirewall", "firewall", *arguments)

            private fun run(vararg command: String): Boolean = runCatching {
                val process = ProcessBuilder(*command).redirectErrorStream(true).start()
                process.inputStream.readAllBytes()
                process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0
            }.getOrDefault(false)
        }
    }
}
