package dn8245v

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import dn8245v.router.*
import dn8245v.ui.App
import dn8245v.ui.Tab
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.*
import kotlinx.coroutines.*
import org.jetbrains.skia.EncodedImageFormat

class MemoryPlatform(var secret: String? = null) : Platform {
    val saved = mutableMapOf<String, String>()
    override fun load(key: String) = saved[key]
    override fun save(key: String, value: String?) { if (value == null) saved.remove(key) else saved[key] = value }
    override fun loadSecret() = secret
    override fun saveSecret(value: String?) { secret = value }
    override fun openRouterPages(http: RouterHttp) = Unit
}

class AppTest {
    private val fake = FakeRouter()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @AfterTest fun stop() { scope.cancel(); fake.close() }

    private fun app(platform: MemoryPlatform) = AppState(platform, scope, { _, _, _ -> fake.client() })
    private fun waitFor(what: String, seconds: Int = 15, done: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!done()) { assertTrue(System.nanoTime() < end, "timed out waiting for $what"); Thread.sleep(20) }
    }

    @Test fun `signs in, saves the password only when asked, and forgets a refused one`() {
        val platform = MemoryPlatform()
        val app = app(platform)
        app.remember = false
        app.signIn("right-pass")
        waitFor("devices") { app.signedIn && app.devices.value != null && app.speed != null }
        assertNull(platform.secret)
        app.signOut()
        waitFor("sign out") { !app.signedIn }

        platform.secret = "stale"
        val again = app(platform)
        again.signIn(null)
        waitFor("refusal") { again.signInProblem != null }
        assertEquals(Problem.WrongPassword, again.signInProblem!!.problem)
        assertNull(platform.secret, "a refused password must not be tried again at the next start")
        assertTrue(platform.saved.values.none { "pass" in it }, "the password must not reach the plain settings")
    }

    @Test fun `a change reports what happened and refreshes the list`() {
        val app = app(MemoryPlatform())
        app.signIn("right-pass")
        waitFor("devices") { app.devices.value != null }
        app.change("Blocking", "Blocked.", app.devices) { it.setBlocked(FakeRouter.PHONE, true, "phone") }
        waitFor("block") { app.notice != null }
        assertEquals("Blocked.", app.notice!!.text)
        waitFor("list") { app.devices.value!!.first { it.mac == FakeRouter.PHONE }.blocked }
    }

    @Test fun `keeps what a screen knew and lets an open screen go first`() = runBlocking {
        val app = app(MemoryPlatform())
        app.signIn("right-pass")
        waitFor("every screen to be read ahead") { app.ddns.value != null && app.dmz.value != null }
        fake.asked.clear()
        app.show(app.wifi)
        assertTrue("WlanBasic.asp" !in fake.asked, "an answer from a moment ago is not asked for again")

        // Slow answers, caught while the app is reading its live numbers.
        fake.delayMs = 100
        fake.asked.clear()
        waitFor("a live read") { fake.asked.isNotEmpty() }
        val before = app.lan.value
        val already = fake.asked.size
        app.refresh(listOf(app.lan))
        waitFor("the refresh to start") { app.lan.loading }
        assertSame(before, app.lan.value, "the last answer must stay on screen during a refresh")
        waitFor("the refresh") { !app.lan.loading }
        val waitedFor = fake.asked.drop(already).takeWhile { it != "dhcp2.asp" }
        assertTrue(waitedFor.size <= 2, "the open screen waited for $waitedFor")

        app.signOut()
        waitFor("sign out") { !app.signedIn }
        assertFalse(app.signsInByItself, "signing out must last")
        assertNull(app.wifi.value, "nothing from the router may stay after sign-out")
    }

    @Test fun `remembers the chosen colors`() {
        val platform = MemoryPlatform()
        assertEquals(Look.Automatic, app(platform).look)
        app(platform).choose(Look.Light)
        assertEquals(Look.Light, app(platform).look)
    }

    @Test fun `the most urgent work goes next, and a cancelled one gives its turn away`() = runBlocking(Dispatchers.Default) {
        val turns = Turns()
        val order = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gate = CompletableDeferred<Unit>()
        val jobs = mutableListOf(launch { turns.take(Turn.Quiet) { gate.await(); order += "first" } })
        delay(50)
        suspend fun queue(name: String, turn: Turn) = launch { turns.take(turn) { order += name } }.also { jobs += it; delay(30) }
        queue("quiet", Turn.Quiet); queue("live", Turn.Live)
        val left = queue("left screen", Turn.Screen)
        queue("screen", Turn.Screen); queue("change", Turn.Change)
        left.cancelAndJoin()
        gate.complete(Unit)
        withTimeout(5000) { jobs.joinAll() }
        assertEquals(listOf("first", "change", "screen", "live", "quiet"), order.toList())
        withTimeout(1000) { turns.take(Turn.Quiet) { } }
    }

    @Test fun `the browser door only opens for the app's own link`() {
        val http = fake.http()
        HuaweiRouter(http).login(Credentials("admin", "right-pass"))
        RouterPages(http).use { pages ->
            val home = pages.entrance.substringBefore("/enter")
            fun get(url: String, cookie: String? = null, method: String = "GET") = (URI(url).toURL().openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
                requestMethod = method
                if (cookie != null) setRequestProperty("Cookie", cookie)
            }
            assertEquals(403, get("$home/index.asp").responseCode)
            assertEquals(403, get("$home/enter?key=guess").responseCode)
            val cookie = get(pages.entrance).getHeaderField("Set-Cookie").substringBefore(';')
            val page = get("$home/index.asp", cookie)
            assertEquals(200, page.responseCode)
            assertContains(page.inputStream.readBytes().decodeToString(), "router home")
            assertNull(page.getHeaderField("Set-Cookie"), "the router's session must stay inside the app")
        }
    }

    /** Draws every screen at phone and computer size into build/screens, and fails if one can't be drawn. */
    @Test fun `draws every screen`() {
        fake.sites += "${FakeRouter.SEC}.ParentalCtrl.Templates.1.UrlFilter.1" to "tiktok.com"
        fake.forwards += listOf("${FakeRouter.WAN}.PortMapping.1", "1", "192.168.1.4", "Minecraft", "TCP/UDP", "25565", "25565:25565")
        val app = app(MemoryPlatform())
        val out = File("build/screens").apply { mkdirs() }
        fun shoot(name: String, width: Int, height: Int, density: Float, tab: Tab, waitMs: Long, tap: Offset? = null) {
            val scene = ImageComposeScene(width, height, Density(density)) { App(app, tab) }
            var image = scene.render(System.nanoTime())
            fun run(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Thread.sleep(30); image = scene.render(System.nanoTime()) } }
            run(waitMs)
            if (tap != null) {
                scene.sendPointerEvent(PointerEventType.Press, tap)
                run(50)
                scene.sendPointerEvent(PointerEventType.Release, tap)
                run(1200)
            }
            File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
        app.choose(Look.Light)
        shoot("phone-signin", 780, 1600, 2f, Tab.Overview, 300)
        app.signIn("right-pass")
        waitFor("speed") { app.speedHistory.size >= 2 && app.line.value != null }
        fake.delayMs = 900
        app.wifi.clear()
        shoot("phone-loading", 780, 1600, 2f, Tab.Wifi, 600)
        fake.delayMs = 0
        repeat(60) { i -> app.speedHistory.add(0, Speed(22 + 9 * kotlin.math.sin(i / 4.0) + i % 3, 2.5 + kotlin.math.cos(i / 3.0))) }
        for (t in Tab.entries) {
            shoot("phone-$t", 780, 1600, 2f, t, 1200)
            shoot("wide-$t", 1000, 760, 1f, t, 900)
        }
        app.choose(Look.Dark)
        for (t in Tab.entries) shoot("dark-$t", 780, 1600, 2f, t, 900)
        app.choose(Look.Light)
        shoot("dialog-device", 780, 1600, 2f, Tab.Devices, 1500, tap = Offset(300f, 450f))
        shoot("dialog-wifi", 780, 1600, 2f, Tab.Wifi, 1500, tap = Offset(390f, 640f))
        shoot("dialog-forward", 780, 1600, 2f, Tab.Network, 1500, tap = Offset(690f, 965f))
        shoot("dialog-wide", 1000, 760, 1f, Tab.Wifi, 1200, tap = Offset(310f, 315f))
    }
}
