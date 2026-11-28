package ai.opencode.server.live

import ai.opencode.core.dependencies.DependencyKey
import ai.opencode.server.OpenCodeClientError
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.model.OpenCodeConnectionCheck
import ai.opencode.server.model.OpenCodeConnectionReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.system.measureTimeMillis
import kotlin.time.Duration.Companion.seconds

/** DNS → TCP → TLS → OpenCode API, for Settings' connection doctor. */
interface OpenCodeConnectionDoctor {
    suspend fun check(server: OpenCodeServer): OpenCodeConnectionReport

    companion object Key : DependencyKey<OpenCodeConnectionDoctor> {
        override val liveValue: OpenCodeConnectionDoctor = LiveOpenCodeConnectionDoctor
        override val testValue: OpenCodeConnectionDoctor = object : OpenCodeConnectionDoctor {
            override suspend fun check(server: OpenCodeServer) = OpenCodeConnectionReport(
                server.url, emptyList(), null, emptyList(),
            )
        }
    }
}

private object LiveOpenCodeConnectionDoctor : OpenCodeConnectionDoctor {
    override suspend fun check(server: OpenCodeServer): OpenCodeConnectionReport = withContext(Dispatchers.IO) {
        val checks = mutableListOf<OpenCodeConnectionCheck>()
        val uri = runCatching { URI(server.url) }.getOrNull()
        if (uri?.host == null) {
            return@withContext OpenCodeConnectionReport(
                server.url,
                listOf(OpenCodeConnectionCheck("Address", OpenCodeConnectionCheck.Status.failed, "The server address is not a valid URL.")),
                null,
                emptyList(),
            )
        }
        val host = uri.host
        val secure = uri.scheme.equals("https", ignoreCase = true)
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 80

        var addresses: List<InetAddress> = emptyList()
        var resolveMillis: Long? = null
        val resolveError = runCatching {
            var resolved: List<InetAddress> = emptyList()
            resolveMillis = measureTimeMillis { resolved = InetAddress.getAllByName(host).toList() }
            addresses = resolved
        }.exceptionOrNull()
        checks += OpenCodeConnectionCheck(
            "DNS",
            if (addresses.isNotEmpty()) OpenCodeConnectionCheck.Status.ok else OpenCodeConnectionCheck.Status.failed,
            addresses.joinToString(", ") { it.hostAddress ?: it.hostName }.ifEmpty { resolveError?.message ?: "No address answered." },
            resolveMillis,
        )

        var tcpMillis: Long? = null
        var tcpError: String? = null
        val tcp = addresses.firstOrNull()?.let { address ->
            runCatching {
                tcpMillis = measureTimeMillis {
                    Socket().use { socket -> socket.connect(InetSocketAddress(address, port), 5000) }
                }
            }.exceptionOrNull().also { tcpError = it?.message }
        }
        checks += OpenCodeConnectionCheck(
            "TCP :$port",
            if (tcp == null && addresses.isNotEmpty()) OpenCodeConnectionCheck.Status.ok else OpenCodeConnectionCheck.Status.failed,
            if (tcp == null && addresses.isNotEmpty()) (addresses.firstOrNull()?.hostAddress ?: host) else (tcpError ?: "Couldn't connect."),
            tcpMillis,
        )

        if (!secure) {
            checks += OpenCodeConnectionCheck(
                "TLS",
                OpenCodeConnectionCheck.Status.skipped,
                "Plain HTTP (allowed for LAN and tailnet addresses).",
            )
        } else {
            var tlsMillis: Long? = null
            var tlsDetail = "TLS handshake failed."
            var hostnameOk = false
            val tlsError = runCatching {
                tlsMillis = measureTimeMillis {
                    val socket = SSLSocketFactory.getDefault().createSocket() as SSLSocket
                    socket.use {
                        it.connect(InetSocketAddress(host, port), 5000)
                        val params = it.sslParameters
                        params.serverNames = listOf(SNIHostName(host))
                        it.sslParameters = params
                        it.startHandshake()
                        hostnameOk = HttpsURLConnection.getDefaultHostnameVerifier().verify(host, it.session)
                        val certificate = it.session.peerCertificates.firstOrNull() as? X509Certificate
                        tlsDetail = buildString {
                            append(it.session.protocol).append(" · ").append(it.session.cipherSuite)
                            if (!hostnameOk) append(" · hostname mismatch")
                            certificate?.let { cert ->
                                append("\n").append(cert.subjectX500Principal.name)
                                append("\nIssuer: ").append(cert.issuerX500Principal.name)
                                append("\nExpires: ").append(cert.notAfter.toInstant())
                            }
                        }
                    }
                }
            }.exceptionOrNull()
            checks += OpenCodeConnectionCheck(
                "TLS",
                if (tlsError == null && hostnameOk) OpenCodeConnectionCheck.Status.ok else OpenCodeConnectionCheck.Status.failed,
                tlsError?.message?.let { "$it\n$tlsDetail" } ?: tlsDetail,
                tlsMillis,
            )
        }

        var version: String? = null
        var apiMillis: Long? = null
        var apiError: String? = null
        val api = runCatching {
            val started = System.nanoTime()
            val info = request<ServerInfoPayload>(
                "/api/info", timeout = 10.seconds, followsRedirects = false,
                isConnectionProbe = true, server = server,
            )
            apiMillis = (System.nanoTime() - started) / 1_000_000
            if (!info.identifies(server)) throw OpenCodeClientError("A different OpenCode server answered at this address.")
            version = info.version
        }.exceptionOrNull().also { apiError = it?.message }
        checks += OpenCodeConnectionCheck(
            "OpenCode API",
            if (api == null) OpenCodeConnectionCheck.Status.ok else OpenCodeConnectionCheck.Status.failed,
            if (api == null) "Server ${version ?: ""} answered /api/info.".trim() else (apiError ?: "The server didn't answer."),
            apiMillis,
        )

        OpenCodeConnectionReport(server.url, checks, version, addresses.mapNotNull { it.hostAddress })
    }
}
