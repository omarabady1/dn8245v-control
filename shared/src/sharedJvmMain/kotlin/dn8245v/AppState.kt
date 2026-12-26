package dn8245v

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dn8245v.router.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Speed(val downMbps: Double, val upMbps: Double)
class Notice(val text: String, val isError: Boolean)

/** Everything the screens show, and the one place that talks to the router. */
class AppState(
    private val platform: Platform,
    private val scope: CoroutineScope,
    private val connect: (host: String, pin: String?, onPin: (String) -> Unit) -> HuaweiRouter = { host, pin, onPin -> HuaweiRouter(RouterHttp(host, pin, onPin, platform.sockets())) },
    /** One at a time: the router is slow, and a refresh in the middle of a change would read half of it. */
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    private var router: HuaweiRouter? = null
    private var polling: Job? = null

    var host by mutableStateOf(platform.load(HOST) ?: "192.168.1.1")
    var username by mutableStateOf(platform.load(USER) ?: "admin")
    var remember by mutableStateOf(true)
    var signedIn by mutableStateOf(false); private set
    var signingIn by mutableStateOf(false); private set
    var signInProblem by mutableStateOf<RouterException?>(null); private set
    var hasSavedPassword by mutableStateOf(platform.loadSecret() != null); private set

    var info by mutableStateOf<RouterInfo?>(null); private set
    var line by mutableStateOf<LineStats?>(null); private set
    var devices by mutableStateOf<List<Device>?>(null); private set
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
                val r = withContext(io) {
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
        scope.launch { withContext(io) { runCatching { r?.logout() } } }
    }

    private fun leave() {
        polling?.cancel()
        router = null
        signedIn = false
        info = null; line = null; devices = null; speed = null; offline = null
        speedHistory.clear()
    }

    // ---- live numbers

    private fun startPolling() {
        polling?.cancel()
        polling = scope.launch {
            var last: Pair<Long, Traffic>? = null
            var round = 0
            while (isActive) {
                try {
                    val (at, traffic) = read { it.traffic().let { t -> System.nanoTime() to t } }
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
                    if (round % 3 == 0) devices = read { it.devices() }
                    if (round % 10 == 0) { info = read { it.info() }; line = read { it.line() } }
                    offline = null
                    round++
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

    /** Runs on the router's queue. Throws [RouterException] only. */
    suspend fun <T> read(block: (HuaweiRouter) -> T): T = withContext(io) {
        try {
            block(router ?: throw RouterException(Problem.SignedOut, "Not signed in to the router."))
        } catch (e: Exception) {
            throw e.asRouterProblem()
        }
    }

    /** One change, with its result shown at the bottom of the screen. [then] runs after a success. */
    fun change(what: String, done: String, then: () -> Unit = {}, block: (HuaweiRouter) -> Unit) {
        if (working != null) return
        working = what
        scope.launch {
            try {
                read(block)
                notice = Notice(done, isError = false)
                then()
                runCatching { devices = read { it.devices() } }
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
                read { it.info() } // makes sure the session is alive before handing it over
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
        const val USER = "username"
        const val PIN = "certificate."
        const val NAME = "name."
    }
}
