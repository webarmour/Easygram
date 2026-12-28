/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import android.os.Build
import org.telegram.messenger.FileLog
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Process-local loopback SOCKS5 proxy (`127.0.0.1:<ephemeral_port>`) that wraps `tgnet` /
 * `ConnectionsManagerEngine` TCP connections inside standard TLS 1.3 (`HTTP/1.1 101 Upgrade`)
 * to the EasyGram Network Gateway on port 443.
 *
 * Never binds externally (`InetAddress.getLoopbackAddress()` only) and never touches Android's
 * system-wide `VpnService`.
 */
class EasygramLocalTunnelProxy(
    private val credentialsProvider: () -> TunnelCredentials,
    private val onTierReported: (EasygramNetworkTier) -> Unit,
) {

    data class TunnelCredentials(
        val gatewayHost: String,
        val gatewayPort: Int,
        val tunnelPath: String,
        val clientPreauthKey: String,
        val telegramInitDataList: List<String>,
        val playPurchaseJson: String?,
        val playPurchaseSignature: String?,
    )

    data class SocksTarget(
        val host: String,
        val port: Int,
    )

    private val lock = Any()
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val ioPool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "EasygramTunnelIO").apply { isDaemon = true }
    }
    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)

    val localPort: Int
        get() = synchronized(lock) { serverSocket?.localPort ?: 0 }

    fun start(): Int {
        synchronized(lock) {
            val existing = serverSocket
            if (running.get() && existing != null && !existing.isClosed) {
                return existing.localPort
            }
            stopLocked()
            val loopbackV4 = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            val bound = ServerSocket(0, 64, loopbackV4)
            serverSocket = bound
            running.set(true)
            val port = bound.localPort
            Thread({ acceptLoop(bound) }, "EasygramTunnelAccept").apply {
                isDaemon = true
                start()
            }
            return port
        }
    }

    fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    /**
     * Drops any in-flight tunnel sockets without closing the listening loopback ServerSocket,
     * forcing `tgnet` to immediately re-dial over a freshly switched underlying network.
     */
    fun closeActiveConnections() {
        val snapshot = activeSockets.toList()
        activeSockets.clear()
        for (sock in snapshot) {
            closeQuietly(sock)
        }
    }

    private fun stopLocked() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
        val snapshot = activeSockets.toList()
        activeSockets.clear()
        for (sock in snapshot) {
            closeQuietly(sock)
        }
    }

    private fun acceptLoop(bound: ServerSocket) {
        while (running.get() && !bound.isClosed) {
            val client = try {
                bound.accept()
            } catch (_: Throwable) {
                if (!running.get() || bound.isClosed) return
                continue
            }
            if (!running.get()) {
                closeQuietly(client)
                return
            }
            activeSockets.add(client)
            ioPool.execute { handleClient(client) }
        }
    }

    private fun handleClient(clientSocket: Socket) {
        var remoteSocket: SSLSocket? = null
        try {
            clientSocket.tcpNoDelay = true
            clientSocket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val clientIn = clientSocket.getInputStream()
            val clientOut = clientSocket.getOutputStream()

            val target = performSocks5Handshake(clientIn, clientOut) ?: return
            val creds = credentialsProvider()
            if (creds.gatewayHost.isBlank()) {
                sendSocks5Reply(clientOut, REP_GENERAL_FAILURE)
                return
            }

            val opened = openTlsUpgradeTunnel(creds, target)
            remoteSocket = opened.socket
            activeSockets.add(opened.socket)
            opened.reportedTier?.let(onTierReported)

            // Tell tgnet the tunnel is ready, then switch to long-lived streaming timeout.
            sendSocks5Reply(clientOut, REP_SUCCEEDED)
            clientSocket.soTimeout = STREAM_IDLE_TIMEOUT_MS
            opened.socket.soTimeout = STREAM_IDLE_TIMEOUT_MS

            val remoteOut = opened.socket.getOutputStream()
            if (opened.initialPayload.isNotEmpty()) {
                clientOut.write(opened.initialPayload)
                clientOut.flush()
            }

            val upstreamDone = AtomicBoolean(false)
            ioPool.execute {
                try {
                    pipeBytes(clientIn, remoteOut)
                } catch (_: Throwable) {
                } finally {
                    upstreamDone.set(true)
                    closeQuietly(opened.socket)
                    closeQuietly(clientSocket)
                }
            }

            pipeBytes(opened.bufferedInput, clientOut)
        } catch (e: Throwable) {
            if (running.get()) {
                FileLog.d("EasygramLocalTunnelProxy: stream closed (${e.javaClass.simpleName}: ${e.message})")
            }
        } finally {
            activeSockets.remove(clientSocket)
            if (remoteSocket != null) {
                activeSockets.remove(remoteSocket)
                closeQuietly(remoteSocket)
            }
            closeQuietly(clientSocket)
        }
    }

    private data class OpenedTunnel(
        val socket: SSLSocket,
        val bufferedInput: InputStream,
        val initialPayload: ByteArray,
        val reportedTier: EasygramNetworkTier?,
    )

    private fun openTlsUpgradeTunnel(creds: TunnelCredentials, target: SocksTarget): OpenedTunnel {
        val rawSocket = Socket()
        var sslSocket: SSLSocket? = null
        try {
            rawSocket.tcpNoDelay = true
            rawSocket.connect(InetSocketAddress(creds.gatewayHost, creds.gatewayPort), CONNECT_TIMEOUT_MS)
            rawSocket.soTimeout = HANDSHAKE_TIMEOUT_MS

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val upgraded = factory.createSocket(rawSocket, creds.gatewayHost, creds.gatewayPort, true) as SSLSocket
            sslSocket = upgraded
            upgraded.tcpNoDelay = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                upgraded.sslParameters = upgraded.sslParameters.apply {
                    endpointIdentificationAlgorithm = "HTTPS"
                }
            }
            upgraded.startHandshake()
            val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
            if (!verifier.verify(creds.gatewayHost, upgraded.session)) {
                throw SSLHandshakeException("Hostname verification failed for ${creds.gatewayHost}")
            }

            val requestHeaders = buildUpgradeRequest(creds, target)
            val out = upgraded.getOutputStream()
            out.write(requestHeaders.toByteArray(StandardCharsets.US_ASCII))
            out.flush()

            val bufferedIn = BufferedInputStream(upgraded.getInputStream(), 16 * 1024)
            val parsed = readHttpUpgradeResponse(bufferedIn)
            if (parsed.statusCode != 101) {
                throw IOException("Gateway rejected tunnel with HTTP ${parsed.statusCode}")
            }
            val tier = parsed.headers["x-easygram-tier"]?.let(EasygramNetworkTier::fromWire)
            return OpenedTunnel(
                socket = upgraded,
                bufferedInput = bufferedIn,
                initialPayload = parsed.leftoverBytes,
                reportedTier = tier,
            )
        } catch (e: Throwable) {
            closeQuietly(sslSocket)
            closeQuietly(rawSocket)
            throw e
        }
    }

    internal data class HttpUpgradeResponse(
        val statusCode: Int,
        val headers: Map<String, String>,
        val leftoverBytes: ByteArray,
    )

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val STREAM_IDLE_TIMEOUT_MS = 15 * 60 * 1_000
        private const val MAX_HTTP_HEADER_BYTES = 16 * 1024

        internal const val SOCKS_VERSION = 0x05
        internal const val AUTH_NO_AUTH = 0x00
        internal const val AUTH_NO_ACCEPTABLE = 0xFF
        internal const val CMD_CONNECT = 0x01
        internal const val ATYP_IPV4 = 0x01
        internal const val ATYP_DOMAIN = 0x03
        internal const val ATYP_IPV6 = 0x04
        internal const val REP_SUCCEEDED = 0x00
        internal const val REP_GENERAL_FAILURE = 0x01
        internal const val REP_CMD_NOT_SUPPORTED = 0x07
        internal const val REP_ATYP_NOT_SUPPORTED = 0x08

        internal fun performSocks5Handshake(input: InputStream, output: OutputStream): SocksTarget? {
            val ver = input.read()
            if (ver != SOCKS_VERSION) return null
            val methodCount = input.read()
            if (methodCount <= 0) return null
            val methods = readExact(input, methodCount)
            if (methods.none { (it.toInt() and 0xFF) == AUTH_NO_AUTH }) {
                output.write(byteArrayOf(SOCKS_VERSION.toByte(), AUTH_NO_ACCEPTABLE.toByte()))
                output.flush()
                return null
            }
            output.write(byteArrayOf(SOCKS_VERSION.toByte(), AUTH_NO_AUTH.toByte()))
            output.flush()

            val header = readExact(input, 4)
            if ((header[0].toInt() and 0xFF) != SOCKS_VERSION) return null
            val cmd = header[1].toInt() and 0xFF
            if (cmd != CMD_CONNECT) {
                sendSocks5Reply(output, REP_CMD_NOT_SUPPORTED)
                return null
            }
            val atyp = header[3].toInt() and 0xFF
            val host = when (atyp) {
                ATYP_IPV4 -> {
                    val addr = readExact(input, 4)
                    InetAddress.getByAddress(addr).hostAddress ?: return null
                }
                ATYP_DOMAIN -> {
                    val len = input.read()
                    if (len <= 0) return null
                    val domainBytes = readExact(input, len)
                    String(domainBytes, StandardCharsets.US_ASCII)
                }
                ATYP_IPV6 -> {
                    val addr = readExact(input, 16)
                    "[${InetAddress.getByAddress(addr).hostAddress ?: return null}]"
                }
                else -> {
                    sendSocks5Reply(output, REP_ATYP_NOT_SUPPORTED)
                    return null
                }
            }
            val portBytes = readExact(input, 2)
            val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
            if (port <= 0) {
                sendSocks5Reply(output, REP_GENERAL_FAILURE)
                return null
            }
            return SocksTarget(host = host, port = port)
        }

        internal fun sendSocks5Reply(output: OutputStream, replyCode: Int) {
            output.write(
                byteArrayOf(
                    SOCKS_VERSION.toByte(),
                    replyCode.toByte(),
                    0x00,
                    ATYP_IPV4.toByte(),
                    0, 0, 0, 0,
                    0, 0,
                )
            )
            output.flush()
        }

        internal fun buildUpgradeRequest(creds: TunnelCredentials, target: SocksTarget): String {
            val sb = StringBuilder(512)
            val path = if (creds.tunnelPath.startsWith("/")) creds.tunnelPath else "/${creds.tunnelPath}"
            sb.append("GET ").append(path).append(" HTTP/1.1\r\n")
            sb.append("Host: ").append(creds.gatewayHost).append("\r\n")
            sb.append("Connection: Upgrade\r\n")
            sb.append("Upgrade: easygram-tunnel/1\r\n")
            sb.append("X-Target: ").append(sanitizeHeader(target.host)).append(':').append(target.port).append("\r\n")
            if (creds.clientPreauthKey.isNotBlank()) {
                sb.append("X-Client-Key: ").append(sanitizeHeader(creds.clientPreauthKey)).append("\r\n")
            }
            if (creds.telegramInitDataList.isNotEmpty()) {
                val joined = creds.telegramInitDataList.joinToString(",") { raw ->
                    URLEncoder.encode(raw, "UTF-8")
                }
                sb.append("X-Tg-Init-Data: ").append(joined).append("\r\n")
            }
            if (!creds.playPurchaseJson.isNullOrBlank() && !creds.playPurchaseSignature.isNullOrBlank()) {
                val jsonB64 = encodeBase64NoWrap(creds.playPurchaseJson.toByteArray(StandardCharsets.UTF_8))
                sb.append("X-Play-Purchase-B64: ").append(jsonB64).append("\r\n")
                sb.append("X-Play-Sig: ").append(sanitizeHeader(creds.playPurchaseSignature)).append("\r\n")
            }
            sb.append("\r\n")
            return sb.toString()
        }

        internal fun readHttpUpgradeResponse(input: InputStream): HttpUpgradeResponse {
            val headerBuf = ByteArrayOutputStream(512)
            var state = 0
            while (headerBuf.size() < MAX_HTTP_HEADER_BYTES) {
                val b = input.read()
                if (b < 0) throw EOFException("Unexpected EOF during HTTP Upgrade")
                headerBuf.write(b)
                state = when {
                    state == 0 && b == '\r'.code -> 1
                    state == 1 && b == '\n'.code -> 2
                    state == 2 && b == '\r'.code -> 3
                    state == 3 && b == '\n'.code -> 4
                    b == '\r'.code -> 1
                    else -> 0
                }
                if (state == 4) break
            }
            if (state != 4) {
                throw IOException("HTTP Upgrade headers exceeded $MAX_HTTP_HEADER_BYTES bytes")
            }

            val rawHeaders = String(headerBuf.toByteArray(), StandardCharsets.ISO_8859_1)
            val lines = rawHeaders.split("\r\n")
            val statusLine = lines.firstOrNull().orEmpty()
            val parts = statusLine.split(' ')
            val statusCode = parts.getOrNull(1)?.toIntOrNull()
                ?: throw IOException("Malformed HTTP status line: $statusLine")

            val headers = HashMap<String, String>()
            for (i in 1 until lines.size) {
                val line = lines[i]
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.US)
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }
            return HttpUpgradeResponse(
                statusCode = statusCode,
                headers = headers,
                leftoverBytes = ByteArray(0),
            )
        }

        private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        internal fun encodeBase64NoWrap(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val out = StringBuilder(((bytes.size + 2) / 3) * 4)
            var i = 0
            while (i < bytes.size) {
                val b0 = bytes[i].toInt() and 0xFF
                val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
                val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
                val triple = (b0 shl 16) or (b1 shl 8) or b2
                out.append(B64_ALPHABET[(triple ushr 18) and 0x3F])
                out.append(B64_ALPHABET[(triple ushr 12) and 0x3F])
                out.append(if (i + 1 < bytes.size) B64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
                out.append(if (i + 2 < bytes.size) B64_ALPHABET[triple and 0x3F] else '=')
                i += 3
            }
            return out.toString()
        }

        private fun sanitizeHeader(value: String): String =
            value.replace("\r", "").replace("\n", "")

        private fun readExact(input: InputStream, length: Int): ByteArray {
            val out = ByteArray(length)
            var offset = 0
            while (offset < length) {
                val read = input.read(out, offset, length - offset)
                if (read < 0) throw EOFException("Unexpected EOF")
                offset += read
            }
            return out
        }

        private fun pipeBytes(input: InputStream, output: OutputStream) {
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) {
                    output.write(buf, 0, n)
                    output.flush()
                }
            }
        }

        private fun closeQuietly(socket: Socket?) {
            try {
                socket?.close()
            } catch (_: Throwable) {
            }
        }
    }
}
