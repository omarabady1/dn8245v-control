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
        waitFor("devices") { app.signedIn && app.devices != null && app.speed != null }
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
        waitFor("devices") { app.devices != null }
        app.change("Blocking", "Blocked.") { it.setBlocked(FakeRouter.PHONE, true, "phone") }
        waitFor("block") { app.notice != null }
        assertEquals("Blocked.", app.notice!!.text)
        waitFor("list") { app.devices!!.first { it.mac == FakeRouter.PHONE }.blocked }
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
        shoot("phone-signin", 780, 1600, 2f, Tab.Overview, 300)
        app.signIn("right-pass")
        waitFor("speed") { app.speedHistory.size >= 2 && app.line != null }
        for (t in Tab.entries) {
            shoot("phone-$t", 780, 1600, 2f, t, 1200)
            shoot("wide-$t", 1000, 760, 1f, t, 900)
        }
        shoot("dialog-device", 780, 1600, 2f, Tab.Devices, 1500, tap = Offset(300f, 380f))
        shoot("dialog-wifi", 780, 1600, 2f, Tab.Wifi, 1500, tap = Offset(690f, 90f))
        shoot("dialog-forward", 780, 1600, 2f, Tab.Network, 1500, tap = Offset(690f, 830f))
    }
}
