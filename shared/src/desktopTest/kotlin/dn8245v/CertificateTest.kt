package dn8245v

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import dn8245v.router.Problem
import dn8245v.router.RouterException
import dn8245v.router.RouterHttp
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.test.*

/** The router signs its own certificate, so remembering the first one is all that protects the password. */
class CertificateTest {
    private val servers = mutableListOf<HttpsServer>()
    @AfterTest fun stop() = servers.forEach { it.stop(0) }

    private fun router(): Int {
        val file = File(Files.createTempDirectory("cert").toFile(), "k.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        ProcessBuilder(keytool, "-genkeypair", "-keystore", file.path, "-storetype", "PKCS12", "-storepass", "secret", "-alias", "r", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=ont.huawei.com", "-validity", "1")
            .redirectErrorStream(true).start().let { it.inputStream.readBytes(); assertEquals(0, it.waitFor()) }
        val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "secret".toCharArray()) } }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "secret".toCharArray()) }
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) })
        server.createContext("/") { x -> x.sendResponseHeaders(200, 2); x.responseBody.write("ok".toByteArray()); x.close() }
        server.start()
        servers += server
        return server.address.port
    }

    @Test fun `remembers the first certificate and refuses another`() {
        var pin: String? = null
        val port = router()
        assertEquals("ok", RouterHttp("127.0.0.1", null, { pin = it }, httpsPort = port).get("/").text)
        assertEquals(64, pin!!.length)
        assertEquals("ok", RouterHttp("127.0.0.1", pin, httpsPort = port).get("/").text)
        assertEquals(Problem.IdentityChanged, assertFailsWith<RouterException> { RouterHttp("127.0.0.1", pin, httpsPort = router()).get("/") }.problem)
    }

    @Test fun `never falls back to plain HTTP once a certificate is known`() {
        FakeRouter().use { plain ->
            val http = RouterHttp("127.0.0.1", pin = "known", httpPort = plain.port, httpsPort = java.net.ServerSocket(0).use { it.localPort })
            assertEquals(Problem.Unreachable, assertFailsWith<RouterException> { http.get("/") }.problem)
        }
    }
}
