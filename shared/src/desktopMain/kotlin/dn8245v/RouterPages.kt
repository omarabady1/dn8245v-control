package dn8245v

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dn8245v.router.RouterException
import dn8245v.router.RouterHttp
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * Serves the router's own pages to the browser on this computer, using the app's session, so there is no certificate
 * warning and no second sign-in. Only a browser that came in through [entrance] is answered: without that check, any
 * website open on this computer could send changes to the router through here.
 */
class RouterPages(private val http: RouterHttp) : AutoCloseable {
    private val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val threads = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
        executor = threads
        createContext("/") { x -> x.use(::answer) }
        start()
    }
    private val home = "http://127.0.0.1:${server.address.port}"
    val entrance = "$home/enter?key=$key"

    override fun close() {
        server.stop(0)
        threads.shutdown()
    }

    private inline fun HttpExchange.use(block: (HttpExchange) -> Unit) = try { block(this) } finally { close() }

    private fun answer(x: HttpExchange) {
        if (x.requestHeaders.getFirst("Host") != home.removePrefix("http://")) return x.say(403, "Not allowed")
        if (x.requestURI.toString() == entrance.removePrefix(home)) {
            x.responseHeaders.add("Set-Cookie", "$COOKIE=$key; Path=/; HttpOnly; SameSite=Strict")
            // A page of our own first: a strict cookie is not sent along a redirect that began outside the browser.
            x.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            return x.say(200, "<!doctype html><meta http-equiv=refresh content='0;url=/index.asp'><title>Router</title>")
        }
        if (x.requestHeaders["Cookie"].orEmpty().flatMap { it.split(';') }.none { it.trim() == "$COOKIE=$key" }) {
            return x.say(403, "Open this page from the Router Control app.")
        }
        val origin = x.requestHeaders.getFirst("Origin")
        if (origin != null && origin != home) return x.say(403, "Not allowed")

        val path = x.requestURI.rawPath + (x.requestURI.rawQuery?.let { "?$it" } ?: "")
        val headers = buildMap {
            x.requestHeaders.getFirst("X-Requested-With")?.let { put("X-Requested-With", it) }
            put("Referer", x.requestHeaders.getFirst("Referer")?.replace(home, http.origin) ?: "${http.origin}/index.asp")
            if (origin != null) put("Origin", http.origin)
        }
        val reply = try {
            if (x.requestMethod == "POST") http.postRaw(path, x.requestBody.readBytes(), x.requestHeaders.getFirst("Content-Type"), headers) else http.get(path, headers = headers)
        } catch (e: RouterException) {
            return x.say(502, e.message)
        }
        reply.contentType?.let { x.responseHeaders.add("Content-Type", it) }
        reply.location?.let { x.responseHeaders.add("Location", it.replace(http.origin, home)) }
        x.responseHeaders.add("Cache-Control", "no-store")
        x.sendResponseHeaders(reply.status, if (reply.body.isEmpty()) -1 else reply.body.size.toLong())
        x.responseBody.write(reply.body)
    }

    private fun HttpExchange.say(status: Int, text: String) {
        val bytes = text.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }

    private companion object { const val COOKIE = "routercontrol" }
}
