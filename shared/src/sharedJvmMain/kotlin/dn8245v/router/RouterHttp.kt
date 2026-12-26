package dn8245v.router

import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Duration
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.X509TrustManager
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

class Reply(val status: Int, val body: ByteArray, val contentType: String?, val location: String?) {
    val text: String by lazy { String(body, Charsets.UTF_8).removePrefix("\uFEFF") }
}

/** SHA-256 of a certificate, in hex. */
fun X509Certificate.fingerprint(): String =
    MessageDigest.getInstance("SHA-256").digest(encoded).joinToString("") { "%02x".format(it) }

/**
 * HTTP for one router. Requests run one at a time, because the router's small web server drops parallel ones.
 *
 * The router signs its own certificate, so no authority can vouch for it. The first certificate seen is remembered
 * instead ([pin]), and a different one later is refused before the password is sent.
 */
class RouterHttp(
    val host: String,
    @Volatile var pin: String? = null,
    private val onPin: (String) -> Unit = {},
    sockets: SocketFactory = SocketFactory.getDefault(),
    private val httpPort: Int = 80,
    private val httpsPort: Int = 443,
) {
    private var secure: Boolean? = null
    private val cookies = linkedMapOf<String, String>()

    private inner class PinnedTrust : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("not a server")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val seen = chain.first().fingerprint()
            val known = pin
            if (known == null) {
                pin = seen
                onPin(seen)
            } else if (known != seen) {
                throw CertificateException(CHANGED)
            }
        }
    }

    private val client: OkHttpClient = run {
        val trust = PinnedTrust()
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        OkHttpClient.Builder()
            .proxy(java.net.Proxy.NO_PROXY)
            .socketFactory(sockets)
            .sslSocketFactory(tls.socketFactory, trust)
            .hostnameVerifier { name, _ -> name == host } // the pin is what identifies the router
            .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.COMPATIBLE_TLS).allEnabledCipherSuites().build(), ConnectionSpec.CLEARTEXT))
            .connectionPool(ConnectionPool(0, 1, java.util.concurrent.TimeUnit.SECONDS))
            .retryOnConnectionFailure(false) // a change must never be sent twice
            .followRedirects(false)
            .connectTimeout(Duration.ofSeconds(6))
            .build()
    }

    val origin: String get() = if (secure != false) url("https", httpsPort, 443) else url("http", httpPort, 80)
    private fun url(scheme: String, port: Int, usual: Int) = "$scheme://$host" + if (port == usual) "" else ":$port"

    fun cookie(name: String): String? = synchronized(this) { cookies[name] }
    fun setCookie(name: String, value: String) = synchronized(this) { cookies[name] = value }
    fun clearCookies() = synchronized(this) { cookies.clear() }

    fun get(path: String, withSession: Boolean = true, headers: Map<String, String> = emptyMap()) = send(path, null, withSession, headers, 15)

    fun post(path: String, form: Map<String, String>, headers: Map<String, String> = emptyMap(), timeoutSeconds: Long = 15): Reply =
        send(path, FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build(), true, headers, timeoutSeconds)

    fun postRaw(path: String, body: ByteArray, contentType: String?, headers: Map<String, String>): Reply =
        send(path, body.toRequestBody(contentType?.toMediaTypeOrNull()), true, headers, 60)

    @Synchronized
    private fun send(path: String, body: RequestBody?, withSession: Boolean, headers: Map<String, String>, timeoutSeconds: Long): Reply {
        if (secure == null) secure = findScheme()
        val request = Request.Builder().url("$origin/${path.removePrefix("/")}")
            .header("User-Agent", "Mozilla/5.0")
            .header("Referer", "$origin/")
            .header("Connection", "close")
            .apply {
                if (withSession && cookies.isNotEmpty()) header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                headers.forEach { (k, v) -> header(k, v) }
                if (body != null) post(body)
            }.build()
        try {
            client.newBuilder().readTimeout(Duration.ofSeconds(timeoutSeconds)).build().newCall(request).execute().use { r ->
                for (line in r.headers("Set-Cookie")) {
                    val pair = line.substringBefore(';')
                    if ('=' in pair) cookies[pair.substringBefore('=').trim()] = pair.substringAfter('=')
                }
                return Reply(r.code, r.body.bytes(), r.header("Content-Type"), r.header("Location"))
            }
        } catch (e: IOException) {
            throw explain(e)
        }
    }

    /** HTTPS first. Plain HTTP only for a router that never showed a certificate, so nobody can talk us down to it. */
    private fun findScheme(): Boolean {
        val probe = Request.Builder().url(url("https", httpsPort, 443) + "/").header("Connection", "close").build()
        return try {
            client.newBuilder().readTimeout(Duration.ofSeconds(10)).build().newCall(probe).execute().close()
            true
        } catch (e: IOException) {
            val failure = explain(e)
            if (failure.problem == Problem.IdentityChanged || pin != null || e is SSLException) throw failure
            false
        }
    }

    private fun explain(e: IOException): RouterException {
        if (generateSequence<Throwable>(e) { it.cause }.any { it.message == CHANGED }) {
            return RouterException(
                Problem.IdentityChanged,
                "The device at $host is not the router this app signed in to before. This happens after a factory reset or a new router. If neither is true, do not continue.",
            )
        }
        return RouterException(Problem.Unreachable, "Can't reach the router at $host. Check that this device is on your home network.")
    }

    private companion object { const val CHANGED = "router certificate changed" }
}
