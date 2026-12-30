/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.SecureDocument
import org.telegram.messenger.SecureDocumentKey
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.TLGen_InputPeer_inputPeerUser
import org.telegram.tlgen.TLGen_SecureFile_secureFile
import org.telegram.tlgen.TLGen_User_user
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class EasygramNetworkTest {

    @Test
    fun `SOCKS5 handshake parses IPv4 CONNECT target cleanly`() {
        val request = byteArrayOf(
            0x05, 0x01, 0x00, // greeting: v5, 1 method, NO_AUTH
            0x05, 0x01, 0x00, 0x01, // CONNECT, RSV=0, ATYP=IPv4
            149.toByte(), 154.toByte(), 167.toByte(), 50.toByte(), // 149.154.167.50
            0x01, 0xBB.toByte(), // port 443
        )
        val out = ByteArrayOutputStream()
        val target = EasygramLocalTunnelProxy.performSocks5Handshake(ByteArrayInputStream(request), out)

        assertNotNull(target)
        assertEquals("149.154.167.50", target?.host)
        assertEquals(443, target?.port)
        assertArrayEquals(byteArrayOf(0x05, 0x00), out.toByteArray())
    }

    @Test
    fun `SOCKS5 handshake parses domain and IPv6 CONNECT targets and rejects UDP associate`() {
        val domainBytes = "kws2.web.telegram.org".toByteArray(StandardCharsets.US_ASCII)
        val domainReq = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x05, 0x01, 0x00))
            write(byteArrayOf(0x05, 0x01, 0x00, 0x03, domainBytes.size.toByte()))
            write(domainBytes)
            write(byteArrayOf(0x01, 0xBB.toByte()))
        }.toByteArray()
        val domainOut = ByteArrayOutputStream()
        val domainTarget = EasygramLocalTunnelProxy.performSocks5Handshake(
            ByteArrayInputStream(domainReq),
            domainOut,
        )
        assertEquals("kws2.web.telegram.org", domainTarget?.host)
        assertEquals(443, domainTarget?.port)

        // Unsupported UDP ASSOCIATE (0x03) must fail with REP_CMD_NOT_SUPPORTED (0x07)
        val udpReq = byteArrayOf(
            0x05, 0x01, 0x00,
            0x05, 0x03, 0x00, 0x01,
            127, 0, 0, 1,
            0x01, 0xBB.toByte(),
        )
        val udpOut = ByteArrayOutputStream()
        val udpTarget = EasygramLocalTunnelProxy.performSocks5Handshake(ByteArrayInputStream(udpReq), udpOut)
        assertNull(udpTarget)
        val reply = udpOut.toByteArray()
        // 2-byte auth choice + 10-byte SOCKS5 error reply
        assertEquals(12, reply.size)
        assertEquals(EasygramLocalTunnelProxy.REP_CMD_NOT_SUPPORTED, reply[3].toInt() and 0xFF)
    }

    @Test
    fun `HTTP Upgrade request and 101 response parsing round-trip headers and tier`() {
        val creds = EasygramLocalTunnelProxy.TunnelCredentials(
            gatewayHost = "net.easygram.app",
            gatewayPort = 443,
            tunnelPath = "/v1/tunnel",
            clientPreauthKey = "secret-key-123",
            telegramInitDataList = listOf("query_id=AAH&user=%7B%22id%22%3A42%7D&hash=abcd"),
            playPurchaseJson = """{"productId":"easygram_support_monthly","purchaseState":0}""",
            playPurchaseSignature = "sigBase64==",
        )
        val rawReq = EasygramLocalTunnelProxy.buildUpgradeRequest(
            creds,
            EasygramLocalTunnelProxy.SocksTarget("149.154.167.91", 443),
        )
        assertTrue(rawReq.startsWith("GET /v1/tunnel HTTP/1.1\r\n"))
        assertTrue(rawReq.contains("Upgrade: easygram-tunnel/1\r\n"))
        assertTrue(rawReq.contains("X-Target: 149.154.167.91:443\r\n"))
        assertTrue(rawReq.contains("X-Client-Key: secret-key-123\r\n"))
        assertTrue(rawReq.contains("X-Tg-Init-Data: "))
        assertTrue(rawReq.contains("X-Play-Purchase-B64: eyJwcm9kdWN0SWQiOiJlYXN5Z3JhbV9zdXBwb3J0X21vbnRobHkiLCJwdXJjaGFzZVN0YXRlIjowfQ==\r\n"))
        assertTrue(rawReq.contains("X-Play-Sig: sigBase64==\r\n"))

        val wireResp = (
            "HTTP/1.1 101 Switching Protocols\r\n" +
                "Connection: Upgrade\r\n" +
                "Upgrade: easygram-tunnel/1\r\n" +
                "X-Easygram-Tier: plus\r\n\r\n" +
                "MTPROTO"
            ).toByteArray(StandardCharsets.ISO_8859_1)
        val stream = ByteArrayInputStream(wireResp)
        val parsed = EasygramLocalTunnelProxy.readHttpUpgradeResponse(stream)
        assertEquals(101, parsed.statusCode)
        assertEquals(EasygramNetworkTier.PLUS, EasygramNetworkTier.fromWire(parsed.headers["x-easygram-tier"]))
        // Remaining bytes in stream must remain untouched for MTProto piping
        val remaining = ByteArray(7)
        assertEquals(7, stream.read(remaining))
        assertEquals("MTPROTO", String(remaining, StandardCharsets.US_ASCII))
    }

    @Test
    fun `extractTgWebAppData extracts URL-decoded initData from fragment and query`() {
        val rawInitData = "query_id=AAE123&user={\"id\":777,\"first_name\":\"Alex+Pro\"}&auth_date=1735000000&hash=deadbeef"
        val fragmentUrl =
            "https://net.easygram.app/auth#tgWebAppData=query_id%3DAAE123%26user%3D%257B%2522id%2522%253A777%252C%2522first_name%2522%253A%2522Alex%252BPro%2522%257D%26auth_date%3D1735000000%26hash%3Ddeadbeef&tgWebAppVersion=7.10"
        // First decode gives the WebApp initData string where inner JSON remains query-encoded as Telegram signed it
        val extracted = EasygramSubscriptionAuthHelper.extractTgWebAppData(fragmentUrl)
        assertEquals(
            "query_id=AAE123&user=%7B%22id%22%3A777%2C%22first_name%22%3A%22Alex%2BPro%22%7D&auth_date=1735000000&hash=deadbeef",
            extracted,
        )

        val queryUrl = "https://net.easygram.app/auth?tgWebAppData=auth_date%3D100%26hash%3Dff00"
        assertEquals("auth_date=100&hash=ff00", EasygramSubscriptionAuthHelper.extractTgWebAppData(queryUrl))
        assertNull(EasygramSubscriptionAuthHelper.extractTgWebAppData("https://net.easygram.app/auth#other=1"))
        assertEquals(rawInitData.isNotEmpty(), true)
    }

    @Test
    fun `computeDesiredState enforces Cora-style device VPN auto-bypass and custom proxy precedence`() {
        assertEquals(
            EasygramNetworkState.DISABLED,
            EasygramNetworkController.computeDesiredState(
                enabled = false,
                autoBypassVpn = true,
                systemVpnActive = true,
                manualProxyActive = false,
                gatewayConfigured = true,
            ),
        )
        assertEquals(
            EasygramNetworkState.BYPASSED_BY_CUSTOM_PROXY,
            EasygramNetworkController.computeDesiredState(
                enabled = true,
                autoBypassVpn = true,
                systemVpnActive = false,
                manualProxyActive = true,
                gatewayConfigured = true,
            ),
        )
        assertEquals(
            EasygramNetworkState.BYPASSED_BY_SYSTEM_VPN,
            EasygramNetworkController.computeDesiredState(
                enabled = true,
                autoBypassVpn = true,
                systemVpnActive = true,
                manualProxyActive = false,
                gatewayConfigured = true,
            ),
        )
        // When user disables auto-bypass, EasyGram Network stays ACTIVE even if device VPN is on
        assertEquals(
            EasygramNetworkState.ACTIVE,
            EasygramNetworkController.computeDesiredState(
                enabled = true,
                autoBypassVpn = false,
                systemVpnActive = true,
                manualProxyActive = false,
                gatewayConfigured = true,
            ),
        )
        // When device VPN turns off, EasyGram Network resumes ACTIVE automatically
        assertEquals(
            EasygramNetworkState.ACTIVE,
            EasygramNetworkController.computeDesiredState(
                enabled = true,
                autoBypassVpn = true,
                systemVpnActive = false,
                manualProxyActive = false,
                gatewayConfigured = true,
            ),
        )
        assertEquals(
            EasygramNetworkState.NOT_CONFIGURED,
            EasygramNetworkController.computeDesiredState(
                enabled = true,
                autoBypassVpn = true,
                systemVpnActive = false,
                manualProxyActive = false,
                gatewayConfigured = false,
            ),
        )
    }

    @Test
    fun `media gate allows avatars stickers and custom emoji while blocking heavy media`() {
        val user = TLGen_User_user()
        val avatarLoc = ImageLocation().apply {
            photoPeer = TLGen_InputPeer_inputPeerUser()
        }
        assertFalse(
            EasygramNetworkMediaGate.isHeavyMediaLoad(
                document = null,
                secureDocument = null,
                webDocument = null,
                imageLocation = avatarLoc,
                parentObject = user,
                locationSize = 48_000L,
            )
        )

        val stickerDoc = TLRPC.TL_document().apply {
            mime_type = "image/webp"
            attributes.add(TLRPC.TL_documentAttributeSticker())
        }
        assertFalse(
            EasygramNetworkMediaGate.isHeavyMediaLoad(
                document = stickerDoc,
                secureDocument = null,
                webDocument = null,
                imageLocation = null,
                parentObject = TLRPC.TL_message(),
                locationSize = 64_000L,
            )
        )

        val customEmojiDoc = TLRPC.TL_document().apply {
            mime_type = "video/webm"
            attributes.add(TLRPC.TL_documentAttributeCustomEmoji())
        }
        assertFalse(
            EasygramNetworkMediaGate.isHeavyMediaLoad(
                document = customEmojiDoc,
                secureDocument = null,
                webDocument = null,
                imageLocation = null,
                parentObject = TLRPC.TL_message(),
                locationSize = 35_000L,
            )
        )

        // Round video / regular video / voice / document must be gated in Free mode
        val videoDoc = TLRPC.TL_document().apply {
            mime_type = "video/mp4"
            attributes.add(TLRPC.TL_documentAttributeVideo().apply { round_message = true })
        }
        assertTrue(
            EasygramNetworkMediaGate.isHeavyMediaLoad(
                document = videoDoc,
                secureDocument = null,
                webDocument = null,
                imageLocation = null,
                parentObject = TLRPC.TL_message(),
                locationSize = 2_500_000L,
            )
        )

        // Full-size message photo must be gated in Free mode
        val messagePhotoLoc = ImageLocation()
        assertTrue(
            EasygramNetworkMediaGate.isHeavyMediaLoad(
                document = null,
                secureDocument = null,
                webDocument = null,
                imageLocation = messagePhotoLoc,
                parentObject = TLRPC.TL_message(),
                locationSize = 420_000L,
            )
        )

        // Encrypted passport SecureDocument must be gated in Free mode
        val secureDoc = SecureDocument(
            SecureDocumentKey(ByteArray(32), ByteArray(16)),
            TLGen_SecureFile_secureFile(),
            "",
            ByteArray(32),
            ByteArray(32),
        )
        assertTrue(
            EasygramNetworkMediaGate.isHeavyMediaLoad(
                document = null,
                secureDocument = secureDoc,
                webDocument = null,
                imageLocation = null,
                parentObject = null,
                locationSize = 100_000L,
            )
        )
    }
}
