package io.github.serogee.hive.core.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JoinLinkTest {
    @Test
    fun anOnlineSessionHasOnlyTheCode() {
        val link = JoinLink("NETDSC")
        assertEquals("hive://join?code=NETDSC", link.toString())
        assertEquals(link, JoinLink.parse(link.toString()))
    }

    @Test
    fun aSessionOnAPhoneHasTheHostAddress() {
        val link = JoinLink("NETDSC", "192.168.43.1:8090")
        assertEquals("hive://join?code=NETDSC&host=192.168.43.1:8090", link.toString())
        assertEquals(link, JoinLink.parse(link.toString()))
    }

    @Test
    fun validLinksAreRead() {
        assertEquals(JoinLink("NETDSC"), JoinLink.parse("  hive://join?code=netdsc "))
        assertEquals(JoinLink("NETDSC"), JoinLink.parse("HIVE://JOIN/?code=NETDSC"))
        assertEquals(JoinLink("NETDSC", "10.0.0.5"), JoinLink.parse("hive://join?host=10.0.0.5&code=NETDSC"))
        assertEquals(JoinLink("NETDSC", "172.16.0.1:1"), JoinLink.parse("hive://join?code=NETDSC&host=172.16.0.1:1"))
        assertEquals(JoinLink("NETDSC", "172.31.255.255:65535"), JoinLink.parse("hive://join?code=NETDSC&host=172.31.255.255:65535"))
    }

    @Test
    fun otherLinksAreRefused() {
        listOf(
            "",
            "NETDSC",
            "https://join?code=NETDSC",
            "hive://room?code=NETDSC",
            "hive://joined?code=NETDSC",
            "hive://join",
            "hive://join?",
            "hive://join?code=",
            "hive://join?code=NETDS",
            "hive://join?code=NETDSCX",
            "hive://join?code=NET-DS",
            "hive://join?code=NETDS0",
            "hive://join?code=NETDSC&code=NETASY",
            "hive://join?code=NETDSC&server=https://evil.example",
            "hive://join?code=NETDSC&host",
            "hive://join?code=NETDSC&host=",
            "hive://join?code=NETDSC#x",
        ).forEach { assertNull(JoinLink.parse(it), it) }
    }

    @Test
    fun onlyPrivateIpv4HostsAreAccepted() {
        listOf(
            "8.8.8.8",
            "172.15.0.1",
            "172.32.0.1",
            "192.169.0.1",
            "127.0.0.1",
            "169.254.0.1",
            "evil.example",
            "192.168.1",
            "192.168.1.1.1",
            "192.168.1.256",
            "192.168.01.1",
            "192.168.1.1:",
            "192.168.1.1:0",
            "192.168.1.1:65536",
            "192.168.1.1:80:80",
            "[fd00::1]:8090",
            "http://192.168.1.1:8090",
            "192.168.1.1/path",
        ).forEach { host ->
            assertNull(JoinLink.parse("hive://join?code=NETDSC&host=$host"), host)
            assertNull(JoinLink.of("NETDSC", host), host)
        }
    }

    @Test
    fun ofNormalizesATypedCode() {
        assertEquals(JoinLink("NETDSC"), JoinLink.of("net-dsc"))
        assertNull(JoinLink.of("NET"))
    }
}
