package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.awg.WarpConfig
import com.kolyu4iy.vpn.core.warp.WarpAccount
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.Key
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class ConfigGeneratorTest {

    private val serverKeys = KeyPair()

    private fun parse(text: String): Config = Config.parse(BufferedReader(StringReader(text)))

    private fun validRequest(
        mask: PacketMask = PacketMask.QUIC,
        jc: Int = 4,
    ) = CustomServerRequest(
        name = "Тест",
        host = "vpn.example.com",
        port = 51820,
        serverPublicKey = serverKeys.publicKey.toBase64(),
        address = "10.8.0.2/32",
        dns = "1.1.1.1, 1.0.0.1",
        mtu = 1280,
        jc = jc,
        jmin = 40,
        jmax = 70,
        s1 = 0,
        s2 = 0,
        h1 = 1,
        h2 = 2,
        h3 = 3,
        h4 = 4,
        mask = mask,
    )

    @Test
    fun customConfigIsAcceptedByAmneziaWgParser() {
        val generated = ConfigGenerator.generateCustom(validRequest())

        assertTrue(generated.config.contains("[Interface]"))
        assertTrue(generated.config.contains("[Peer]"))
        assertTrue(generated.config.contains("Endpoint = vpn.example.com:51820"))
        assertTrue(generated.config.contains("Jc = 4"))
        assertTrue(generated.config.contains("Jmin = 40"))
        assertTrue(generated.config.contains("Jmax = 70"))
        assertTrue(generated.config.contains("S1 = 0"))
        assertTrue(generated.config.contains("S2 = 0"))
        assertTrue(generated.config.contains("H1 = 1"))
        assertTrue(generated.config.contains("H2 = 2"))
        assertTrue(generated.config.contains("H3 = 3"))
        assertTrue(generated.config.contains("H4 = 4"))
        assertTrue(generated.config.contains("I1 = <b 0x"))
        assertTrue(generated.config.contains("AllowedIPs = 0.0.0.0/0, ::/0"))

        val config = parse(generated.config)
        val iface = config.getInterface()
        val peer = config.peers.single()

        assertEquals(4, iface.junkPacketCount.get())
        assertEquals(40, iface.junkPacketMinSize.get())
        assertEquals(70, iface.junkPacketMaxSize.get())
        // S1 = S2 = 0 means "no junk"; the parser stores zero as an absent value.
        assertEquals(0, iface.initPacketJunkSize.orElse(0))
        assertEquals(0, iface.responsePacketJunkSize.orElse(0))
        assertEquals("1", iface.initPacketMagicHeader.get())
        assertEquals("4", iface.transportPacketMagicHeader.get())
        assertEquals(1280, iface.mtu.get())
        assertTrue(iface.specialJunkI1.isPresent)
        assertTrue(iface.specialJunkI1.get().startsWith("<b 0x"))
        assertEquals(serverKeys.publicKey, peer.publicKey)
        assertEquals("vpn.example.com:51820", peer.endpoint.get().toString())
        assertTrue(peer.allowedIps.any { it.toString() == "0.0.0.0/0" })
    }

    @Test
    fun generatedClientPublicKeyMatchesPrivateKey() {
        val generated = ConfigGenerator.generateCustom(validRequest())
        val config = parse(generated.config)
        val clientPrivate = config.getInterface().keyPair.privateKey
        val derivedPublic = KeyPair(clientPrivate).publicKey.toBase64()

        assertEquals(derivedPublic, generated.clientPublicKey)
        assertTrue(generated.serverSnippet.contains("PublicKey = ${generated.clientPublicKey}"))
        assertTrue(generated.serverSnippet.contains("Jc = 4"))
        assertTrue(generated.obfuscationSummary.contains("QUIC"))
    }

    @Test
    fun plainWireGuardModeOmitsObfuscationLines() {
        val generated = ConfigGenerator.generateCustom(
            validRequest(mask = PacketMask.NONE, jc = 0)
        )
        val config = parse(generated.config)
        val iface = config.getInterface()

        assertFalse(generated.config.contains("I1 ="))
        assertFalse(generated.config.contains("Jc ="))
        assertTrue(iface.junkPacketCount.isEmpty)
        assertTrue(iface.specialJunkI1.isEmpty)
        assertEquals("WireGuard", generated.obfuscationSummary)
    }

    @Test
    fun everyPacketMaskProducesParsableConfig() {
        PacketMask.entries.forEach { mask ->
            val config = ConfigGenerator.generateCustom(validRequest(mask = mask))
            parse(config.config)
            if (mask != PacketMask.NONE) {
                assertTrue("I1 missing for $mask", config.config.contains("I1 = <b 0x"))
            }
        }
    }

    @Test
    fun presharedKeyIsRenderedWhenGiven() {
        val psk = KeyPair().privateKey.toBase64()
        val config = ConfigGenerator.generateCustom(
            validRequest().copy(presharedKey = psk)
        )
        val peer = parse(config.config).peers.single()
        assertEquals(psk, peer.preSharedKey.get().toBase64())
        assertTrue(config.serverSnippet.contains("PresharedKey = $psk"))
    }

    @Test
    fun ipv6HostGetsBracketedEndpoint() {
        val config = ConfigGenerator.generateCustom(validRequest().copy(host = "2001:db8::1", port = 51820))
        assertEquals("[2001:db8::1]:51820", config.endpoint)
        val peer = parse(config.config).peers.single()
        assertEquals("[2001:db8::1]", peer.endpoint.get().host)
        assertEquals(51820, peer.endpoint.get().port)
        assertEquals("[2001:db8::1]:51820", peer.endpoint.get().toString())
    }

    @Test
    fun invalidInputsAreRejectedWithReadableMessages() {
        fun failure(request: CustomServerRequest): String {
            val error = runCatching { ConfigGenerator.generateCustom(request) }.exceptionOrNull()
            assertNotNull("expected failure", error)
            return error!!.message.orEmpty()
        }

        assertTrue(failure(validRequest().copy(host = " ")).contains("адрес сервера", ignoreCase = true))
        assertTrue(failure(validRequest().copy(port = 0)).contains("Порт"))
        assertTrue(failure(validRequest().copy(serverPublicKey = "not-a-key")).contains("ключ", ignoreCase = true))
        assertTrue(failure(validRequest().copy(jmin = 70, jmax = 60)).contains("Jmax"))
        assertTrue(failure(validRequest().copy(h2 = 1)).contains("различаться"))
        assertTrue(failure(validRequest().copy(s1 = 100, s2 = 156)).contains("S2"))
        assertTrue(failure(validRequest().copy(mtu = 2000)).contains("MTU"))
        assertTrue(failure(validRequest().copy(dns = "not a dns")).contains("DNS"))
    }

    @Test
    fun importedConfigRoundTrip() {
        val generated = ConfigGenerator.generateCustom(validRequest())
        val parsed = ConfigGenerator.parseImported(generated.config)

        assertEquals("vpn.example.com:51820", parsed.endpoint)
        assertEquals("vpn.example.com", parsed.host)
        assertEquals(51820, parsed.port)
        assertTrue(parsed.obfuscationSummary.contains("I1-маска"))

        val plain = ConfigGenerator.generateCustom(validRequest(mask = PacketMask.NONE, jc = 0))
        assertEquals("WireGuard / AmneziaWG", ConfigGenerator.parseImported(plain.config).obfuscationSummary)
    }

    @Test
    fun malformedImportIsRejected() {
        val error = runCatching { ConfigGenerator.parseImported("hello world") }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message.orEmpty().contains("[Interface]"))

        val noPeer = """
            [Interface]
            PrivateKey = ${KeyPair().privateKey.toBase64()}
            Address = 10.0.0.2/32
        """.trimIndent()
        assertNotNull(runCatching { ConfigGenerator.parseImported(noPeer) }.exceptionOrNull())
    }

    @Test
    fun warpConfigIsValidForStockWireGuardServer() {
        val account = WarpAccount(
            id = "test-id",
            token = "test-token",
            privateKey = KeyPair().privateKey.toBase64(),
            peerPublicKey = serverKeys.publicKey.toBase64(),
            addressV4 = "172.16.0.2",
            addressV6 = "2606:4700:110:8a36:df92:102a:9602:fa18",
        )
        val params = MaskMode.QUIC.params("yandex.ru")
        val text = WarpConfig.render(account, "162.159.192.1:2408", params)

        assertTrue(text.contains("Address = 172.16.0.2/32, 2606:4700:110:8a36:df92:102a:9602:fa18/128"))
        assertTrue(text.contains("DNS = 1.1.1.1, 1.0.0.1"))
        assertTrue(text.contains("Endpoint = 162.159.192.1:2408"))
        assertTrue(text.contains("S1 = 0"))
        assertTrue(text.contains("S2 = 0"))
        assertTrue(text.contains("H1 = 1"))
        assertTrue(text.contains("H4 = 4"))
        assertTrue(text.contains("I1 = <b 0x"))
        assertTrue(params.jc in 3..6)
        assertTrue(params.jmin in 40..64)
        assertTrue(params.jmax > params.jmin)

        val config = parse(text)
        val iface = config.getInterface()
        assertEquals(params.jc, iface.junkPacketCount.get())
        assertEquals("1", iface.initPacketMagicHeader.get())
        assertEquals("4", iface.transportPacketMagicHeader.get())
        assertEquals(0, iface.initPacketJunkSize.orElse(0))
        assertEquals(0, iface.responsePacketJunkSize.orElse(0))
        assertTrue(iface.specialJunkI1.isPresent)
        assertEquals("162.159.192.1:2408", WarpConfig.endpointOf(text))
        assertTrue(WarpConfig.withEndpoint(text, "1.2.3.4:500").contains("Endpoint = 1.2.3.4:500"))

        // Every preset the app can pick must produce a config the core accepts.
        MaskMode.entries.forEach { mode ->
            val p = mode.params(null)
            val rendered = WarpConfig.render(account, "162.159.192.1:2408", p)
            val config = parse(rendered)
            if (mode == MaskMode.PLAIN) {
                // Plain WireGuard: no junk, no signature packets, no obfuscation header lines.
                assertEquals(0, p.jc)
                assertEquals(0, p.jmin)
                assertEquals(0, p.jmax)
                assertNull(p.i1)
                assertTrue(p.cps.isEmpty())
                assertFalse(p.hasI1)
                assertFalse(rendered.contains("Jc ="))
                assertFalse(rendered.contains("Jmin ="))
                assertFalse(rendered.contains("Jmax ="))
                assertFalse(rendered.contains("S1 ="))
                assertFalse(rendered.contains("H1 ="))
                assertFalse(rendered.contains("I1 ="))
                assertEquals(0, config.getInterface().junkPacketCount.orElse(0))
                assertFalse(config.getInterface().specialJunkI1.isPresent)
            } else {
                assertTrue("Jc out of range for $mode", p.jc in 1..128)
                assertTrue("Jmin too small for $mode", p.jmin in 0..1279)
                assertTrue("Jmax out of range for $mode", p.jmax in (p.jmin + 1)..1280)
                if (mode.expanded().first().firstPacket == com.kolyu4iy.vpn.core.awg.FirstPacket.NONE) {
                    assertTrue("HEAVY must not send I1", p.i1 == null)
                } else {
                    val i1 = p.i1
                    assertNotNull("I1 missing for $mode", i1)
                    if (mode == MaskMode.AUTO || mode == MaskMode.QUIC || mode == MaskMode.AWG2) {
                        assertEquals(1200, i1!!.size)
                    } else {
                        assertTrue("I1 too short for $mode: ${i1!!.size}", i1.size >= 32)
                    }
                }
            }
        }
    }

    @Test
    fun awg2WarpPresetIsAcceptedAndCarriesDynamicI1ToI5() {
        val account = WarpAccount(
            id = "test-id",
            token = "test-token",
            privateKey = KeyPair().privateKey.toBase64(),
            peerPublicKey = serverKeys.publicKey.toBase64(),
            addressV4 = "172.16.0.2",
            addressV6 = "2606:4700:110:8a36:df92:102a:9602:fa18",
        )
        val params = MaskMode.AWG2.params("yandex.ru")

        assertEquals(MaskMode.AWG2, params.mode)
        assertEquals(5, params.cps.size)
        assertTrue(params.jc in 4..8)
        assertTrue(params.jmin in 10..40)
        assertTrue(params.jmax in (params.jmin + 20)..(params.jmin + 60))
        assertTrue(params.cps[0].startsWith("<b 0x"))
        assertTrue(params.cps[0].contains("><r 32><b 0x"))

        val text = WarpConfig.render(account, "162.159.192.1:500", params)
        assertTrue(text.contains("S1 = 0"))
        assertTrue(text.contains("S2 = 0"))
        assertTrue(text.contains("S3 = 0"))
        assertTrue(text.contains("S4 = 0"))
        assertTrue(text.contains("H1 = 1"))
        assertTrue(text.contains("H4 = 4"))
        for (index in 0..4) {
            assertTrue("I${index + 1} missing", text.contains("I${index + 1} = ${params.cps[index]}"))
        }
        assertFalse(text.contains("I6 ="))

        val iface = parse(text).getInterface()
        assertEquals(params.jc, iface.junkPacketCount.get())
        assertEquals(0, iface.initPacketJunkSize.orElse(0))
        assertEquals(0, iface.responsePacketJunkSize.orElse(0))
        assertEquals(0, iface.cookieReplyPacketJunkSize.orElse(0))
        assertEquals(0, iface.transportPacketJunkSize.orElse(0))
        assertEquals("1", iface.initPacketMagicHeader.get())
        assertEquals("4", iface.transportPacketMagicHeader.get())
        assertEquals(params.cps[0], iface.specialJunkI1.get())
        assertEquals(params.cps[1], iface.specialJunkI2.get())
        assertEquals(params.cps[2], iface.specialJunkI3.get())
        assertEquals(params.cps[3], iface.specialJunkI4.get())
        assertEquals(params.cps[4], iface.specialJunkI5.get())

        // Decoded signature packets fit into a datagram and I1 is a valid-length QUIC Initial.
        val packets = params.signaturePackets()
        assertEquals(5, packets.size)
        assertEquals(1200, packets[0].size)
        assertEquals(0xC0, packets[0][0].toInt() and 0xF0) // long header
        assertEquals(1, packets[0][4].toInt()) // QUIC v1
        packets.forEach { assertTrue("signature packet too big: ${it.size}", it.size in 1..1280) }

        // I1 is dynamic: repeated evaluation keeps everything except the 32-byte TLS random.
        val again = com.kolyu4iy.vpn.core.awg.Cps.evaluate(params.cps[0])!!
        assertEquals(1200, again.size)
        assertFalse(packets[0].contentEquals(again))
        val diff = packets[0].indices.filter { packets[0][it] != again[it] }
        assertTrue(diff.isNotEmpty() && diff.all { it in 32 until 64 })

        // AUTO tries the AmneziaWG 2.0 preset first and uses the same mode for its first params.
        assertEquals(MaskMode.AWG2, MaskMode.AUTO.expanded().first())
        assertEquals(MaskMode.AWG2, MaskMode.AUTO.params(null).mode)
        assertTrue(MaskMode.AWG2.usesQuicSni)

        // Configs exported/imported keep the AWG 2.0 summary.
        assertEquals("AmneziaWG 2.0 · Jc ${params.jc} · I1–I5", ConfigGenerator.describeObfuscation(text))
    }

    @Test
    fun obfuscationSummaryIsHumanReadable() {
        val text = """
            [Interface]
            PrivateKey = ${KeyPair().privateKey.toBase64()}
            Address = 10.0.0.2/32
            Jc = 5
            Jmin = 50
            Jmax = 100
            I1 = <b 0x0102>
            [Peer]
            PublicKey = ${serverKeys.publicKey.toBase64()}
            AllowedIPs = 0.0.0.0/0
            Endpoint = 1.2.3.4:51820
        """.trimIndent()
        assertEquals("Jc 5 · I1-маска", ConfigGenerator.describeObfuscation(text))
    }

    @Test
    fun formatBytesUsesReadableUnits() {
        assertEquals("0 Б", ConfigGenerator.formatBytes(0))
        assertEquals("999 Б", ConfigGenerator.formatBytes(999))
        assertEquals("1.0 КБ", ConfigGenerator.formatBytes(1024))
        assertEquals("1.5 МБ", ConfigGenerator.formatBytes(1024L * 1024 + 512 * 1024))
        assertEquals("2.0 ГБ", ConfigGenerator.formatBytes(2L * 1024 * 1024 * 1024))
    }
}
