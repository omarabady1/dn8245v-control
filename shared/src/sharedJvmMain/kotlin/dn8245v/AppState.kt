package dn8245v

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dn8245v.router.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Speed(val downMbps: Double, val upMbps: Double)
enum class Look(val label: String) { Automatic("Automatic"), Light("Light"), Dark("Dark") }
class Notice(val text: String, val isError: Boolean)

/** Everything the screens show, and the one place that talks to the router. */
class AppState(
    private val platform: Platform,
    private val scope: CoroutineScope,
    private val connect: (host: String, pin: String?, onPin: (String) -> Unit) -> HuaweiRouter = { host, pin, onPin -> HuaweiRouter(RouterHttp(host, pin, onPin, platform.sockets())) },
) {
    @Volatile private var router: HuaweiRouter? = null
    private val turns = Turns()
    private var polling: Job? = null

    var host by mutableStateOf(platform.load(HOST) ?: "192.168.1.1")
    var username by mutableStateOf(platform.load(USER) ?: "admin")
    /** Light or dark, kept on this device. Automatic follows the phone or computer. */
    var look by mutableStateOf(Look.entries.firstOrNull { it.name == platform.load(LOOK) } ?: Look.Automatic); private set
    fun choose(new: Look) { look = new; platform.save(LOOK, new.name) }

    var remember by mutableStateOf(true)
    var signedIn by mutableStateOf(false); private set
    /** True from the start until the saved password was tried once. Signing out must not sign straight back in. */
    var signsInByItself by mutableStateOf(platform.loadSecret() != null); private set
    var signingIn by mutableStateOf(false); private set
    var signInProblem by mutableStateOf<RouterException?>(null); private set
    var hasSavedPassword by mutableStateOf(platform.loadSecret() != null); private set

    // Kept until sign-out, so a screen can show what it knew while it asks again.
    val info = Loaded { it.info() }
    val line = Loaded { it.line() }
    val devices = Loaded { it.devices() }
    val wifi = Loaded { it.wifi() }
    val offHours = Loaded { it.wifiOffHours() }
    val lan = Loaded { it.lan() }
    val sites = Loaded { it.siteBlocking() }
    val forwards = Loaded { it.forwards() }
    val dmz = Loaded { it.dmz() }
    val ddns = Loaded { it.ddns() }
    val toggles = Loaded { it.toggles() }
    private val live = listOf(info, line, devices)
    private val onRequest = listOf(wifi, lan, sites, forwards, offHours, toggles, dmz, ddns)

    var speed by mutableStateOf<Speed?>(null); private set
    val speedHistory = mutableStateListOf<Speed>()
    /** Why the live numbers have stopped, if they have. */
    var offline by mutableStateOf<String?>(null); private set

    /** What is being changed right now. Buttons wait while it is set. */
    var working by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<Notice?>(null)

    // ---- signing in

    /** A null password uses the saved one. */
    fun signIn(password: String?) {
        if (signingIn) return
        val address = address()
        val secret = password ?: platform.loadSecret() ?: return
        signingIn = true
        signInProblem = null
        scope.launch {
            try {
                val r = onRouter(Turn.Change) {
                    connect(address, platform.load(PIN + address)) { platform.save(PIN + address, it) }.also { it.login(Credentials(username.trim(), secret), known = password == null) }
                }
                router = r
                host = address
                platform.save(HOST, address)
                platform.save(USER, username.trim())
                if (password != null) platform.saveSecret(password.takeIf { remember })
                hasSavedPassword = platform.loadSecret() != null
                signedIn = true
                startPolling()
            } catch (e: Exception) {
                signInProblem = e.asRouterProblem()
                if (signInProblem?.problem == Problem.WrongPassword && password == null) forgetPassword()
            } finally {
                signingIn = false
                signsInByItself = false
            }
        }
    }

    private fun address() = host.trim().substringAfter("://").trimEnd('/')

    fun forgetPassword() {
        platform.saveSecret(null)
        hasSavedPassword = false
    }

    /** After a factory reset or a new router, and only when the person says so. */
    fun trustNewRouter() {
        platform.save(PIN + address(), null)
        signInProblem = null
    }

    fun signOut() {
        val r = router
        leave()
        scope.launch { onRouter(Turn.Change) { runCatching { r?.logout() } } }
    }

    private fun leave() {
        polling?.cancel()
        router = null
        signedIn = false
        speed = null; offline = null
        for (l in live + onRequest) l.clear()
        speedHistory.clear()
    }

    // ---- live numbers

    private fun startPolling() {
        polling?.cancel()
        polling = scope.launch {
            var last: Pair<Long, Traffic>? = null
            var warm: Job? = null
            while (isActive) {
                try {
                    val (at, traffic) = read(Turn.Live) { it.traffic().let { t -> System.nanoTime() to t } }
                    last?.let { (before, old) ->
                        val seconds = (at - before) / 1e9
                        if (seconds > 0 && traffic.received >= old.received && traffic.sent >= old.sent) {
                            Speed((traffic.received - old.received) * 8 / seconds / 1e6, (traffic.sent - old.sent) * 8 / seconds / 1e6).let {
                                speed = it
                                speedHistory += it
                                if (speedHistory.size > 60) speedHistory.removeAt(0)
                            }
                        }
                    }
                    last = at to traffic
                    follow(line, 30_000)
                    follow(info, 30_000)
                    if (!devices.isYoungerThan(9_000)) {
                        do { val more = read(Turn.Live) { it.refreshRules() } } while (more)
                        follow(devices, 9_000)
                    }
                    offline = null
                    // The other screens are read ahead once, when nothing else needs the router.
                    if (warm == null) warm = launch { for (l in onRequest) try { fetch(l, Turn.Quiet, 60_000) } catch (_: RouterException) {} }
                    delay(3000)
                } catch (e: RouterException) {
                    offline = e.message
                    last = null
                    speed = null
                    if (e.problem == Problem.WrongPassword || e.problem == Problem.Locked || e.problem == Problem.IdentityChanged) {
                        leave()
                        signInProblem = e
                        return@launch
                    }
                    delay(10_000)
                }
            }
        }
    }

    private suspend fun <T> onRouter(turn: Turn, block: () -> T): T = turns.take(turn) { withContext(Dispatchers.IO) { block() } }

    /** Waits for its turn. Throws [RouterException] only. */
    private suspend fun <T> read(turn: Turn, block: (HuaweiRouter) -> T): T = onRouter(turn) {
        try {
            block(router ?: throw RouterException(Problem.SignedOut, "Not signed in to the router."))
        } catch (e: Exception) {
            throw e.asRouterProblem()
        }
    }

    /** Asks the router again, unless the last answer is younger than [maxAgeMs] by the time its turn comes. */
    private suspend fun <T : Any> fetch(what: Loaded<T>, turn: Turn, maxAgeMs: Long) {
        if (what.isYoungerThan(maxAgeMs)) return
        // Stored on the router's turn, so an answer still counts when the person has left the screen meanwhile.
        read(turn) { r -> if (!what.isYoungerThan(maxAgeMs)) what.read(r).let { if (router === r) what.store(it) } }
    }

    /** Keeps a live number fresh. A page this router doesn't have is tried once and must not stop the others. */
    private suspend fun follow(what: Loaded<*>, maxAgeMs: Long) {
        if (what.problem != null) return
        try {
            fetch(what, Turn.Live, maxAgeMs)
        } catch (e: RouterException) {
            if (e.problem != Problem.Unsupported) throw e
            what.problem = e.message
        }
    }

    /** For a screen that is open. A failure lands in [Loaded.problem]. */
    suspend fun show(what: Loaded<*>, maxAgeMs: Long = 10_000, turn: Turn = Turn.Screen) {
        if (what.isYoungerThan(maxAgeMs)) return
        what.loading = true
        try {
            fetch(what, turn, maxAgeMs)
        } catch (e: RouterException) {
            if (signedIn) what.problem = e.message
        } finally {
            what.loading = false
        }
    }

    fun refresh(what: List<Loaded<*>>) { for (l in what) scope.launch { show(l, maxAgeMs = 0) } }

    /** One change, with its result shown at the bottom of the screen. [reload] is read again after a success. */
    fun change(what: String, done: String, reload: Loaded<*>?, block: (HuaweiRouter) -> Unit) {
        if (working != null) return
        working = what
        scope.launch {
            try {
                read(Turn.Change, block)
                notice = Notice(done, isError = false)
                if (reload != null) show(reload, maxAgeMs = 0, Turn.Change)
            } catch (e: RouterException) {
                notice = Notice(e.message, isError = true)
            } finally {
                working = null
            }
        }
    }

    fun openRouterPages() {
        val r = router ?: return
        scope.launch {
            try {
                read(Turn.Change) { it.info() } // makes sure the session is alive before handing it over
                platform.openRouterPages(r.http)
            } catch (e: Exception) {
                notice = Notice(e.asRouterProblem().message, isError = true)
            }
        }
    }

    // ---- names the person gives to devices, kept on this device only

    private var nicknameVersion by mutableStateOf(0)

    fun nameOf(d: Device): String {
        nicknameVersion
        return platform.load(NAME + d.mac) ?: d.hostname.ifEmpty { "Unnamed device" }
    }

    fun rename(d: Device, name: String) {
        platform.save(NAME + d.mac, name.trim().ifEmpty { null })
        nicknameVersion++
    }

    private fun Exception.asRouterProblem() = when (this) {
        is RouterException -> this
        is kotlinx.coroutines.CancellationException -> throw this
        else -> RouterException(Problem.Refused, "The app could not understand the router's answer (${this::class.simpleName}).")
    }

    private companion object {
        const val HOST = "host"
        const val LOOK = "look"
        const val USER = "username"
        const val PIN = "certificate."
        const val NAME = "name."
    }
}
