package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.links.LinkProtocol
import com.kolyu4iy.vpn.core.links.ShareLinkParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ShareLinkParserTest {

    @Test
    fun parsesVlessLink() {
        val link = "vless://11111111-1111-1111-1111-111111111111@example.com:443?type=tcp&security=reality#My%20Node"
        val parsed = ShareLinkParser.parse(link)
        requireNotNull(parsed)
        assertEquals(LinkProtocol.VLESS, parsed.protocol)
        assertEquals("example.com", parsed.host)
        assertEquals(443, parsed.port)
        assertEquals("My Node", parsed.name)
    }

    @Test
    fun parsesVmessBase64Link() {
        val json = """{"v":"2","ps":"Test VMess","add":"vm.example.com","port":"10086","id":"abc","aid":"0","net":"ws","type":"none"}"""
        val b64 = Base64.getEncoder().encodeToString(json.toByteArray())
        val parsed = ShareLinkParser.parse("vmess://$b64")
        requireNotNull(parsed)
        assertEquals(LinkProtocol.VMESS, parsed.protocol)
        assertEquals("vm.example.com", parsed.host)
        assertEquals(10086, parsed.port)
        assertEquals("Test VMess", parsed.name)
    }

    @Test
    fun parsesSubscriptionBase64List() {
        val sub = listOf(
            "vless://11111111-1111-1111-1111-111111111111@a.example.com:443#A",
            "trojan://pass@b.example.com:443#B",
            "ss://YWVzLTI1Ni1nY206cGFzc0BjLmV4YW1wbGUuY29tOjgzODg=#C",
        ).joinToString("\n")
        val encoded = Base64.getEncoder().encodeToString(sub.toByteArray())
        val parsed = ShareLinkParser.parseSubscription(encoded)
        assertEquals(3, parsed.size)
        assertEquals(LinkProtocol.VLESS, parsed[0].protocol)
        assertEquals(LinkProtocol.TROJAN, parsed[1].protocol)
        assertEquals(LinkProtocol.SHADOWSOCKS, parsed[2].protocol)
    }

    @Test
    fun ignoresCommentsAndBlankLines() {
        val parsed = ShareLinkParser.parseSubscription("# comment\n\n  \nvless://11111111-1111-1111-1111-111111111111@a.example.com:443#A\n")
        assertEquals(1, parsed.size)
        assertNull(ShareLinkParser.parse("# not a link"))
        assertTrue(ShareLinkParser.parseSubscription("garbage").isEmpty())
    }
}
