package dn8245v.router

import java.util.Base64

/**
 * Client for the Huawei DN8245V-56 web interface.
 *
 * Reads are .asp pages holding JavaScript data. Changes are `<verb>.cgi?x=<setting path>&RequestFile=<page>`, each
 * carrying a one-time token taken from that page. The router keeps a single admin session and locks after three wrong
 * passwords, so this class signs in as rarely as it can and never repeats a refused password.
 *
 * Page names, field names and their meaning follow the MIT-licensed Bawaba project (see NOTICE). Calls block.
 */
class HuaweiRouter(
    val http: RouterHttp,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Wi-Fi changes can take half a minute to show. Tests shorten the wait. */
    private val confirmTries: Int = 9,
    private val confirmWaitMs: Long = 4000,
) {
    private var credentials: Credentials? = null
    private var signedInAt = 0L
    private var busySince = 0L
    private val closedPages = mutableSetOf<String>()

    val signedIn: Boolean get() = credentials != null

    // ---- session

    private data class LockState(val lockedSeconds: Int, val attemptsLeft: Int, val counts: Boolean)

    private fun lockState(): LockState {
        val v = PageData.vars(http.get("/", withSession = false).text)
        return LockState(
            v["LockLeftTime"]?.toIntOrNull() ?: 0,
            ((v["errloginlockNum"]?.toIntOrNull() ?: 3) - (v["LoginTimes"]?.toIntOrNull() ?: 0)).coerceAtLeast(0),
            v["LoginTimes"] != null,
        )
    }

    /** [known] marks a password that worked before, so a refusal more likely means someone else is signed in. */
    fun login(user: Credentials, known: Boolean = false) {
        val before = lockState()
        if (before.lockedSeconds > 0) throw locked(before.lockedSeconds)
        if (known && before.attemptsLeft < 2) throw busy()
        val token = http.post("/asp/GetRandCount.asp", emptyMap()).text.trim()
        http.clearCookies()
        http.setCookie("Cookie", "body:Language:english:id=-1")
        http.post("/login.cgi", mapOf(
            "UserName" to user.username,
            "PassWord" to Base64.getEncoder().encodeToString(user.password.toByteArray()),
            "Language" to "english",
            "x.X_HW_Token" to token,
        ))
        if ("sid=" !in http.cookie("Cookie").orEmpty()) {
            http.clearCookies()
            val after = lockState()
            val counted = !after.counts || after.attemptsLeft < before.attemptsLeft
            if (known && after.lockedSeconds == 0 && !counted) throw busy()
            credentials = null
            if (after.lockedSeconds > 0) throw locked(after.lockedSeconds)
            throw RouterException(
                Problem.WrongPassword,
                if (counted) "Wrong username or password. ${after.attemptsLeft} tries left before the router locks."
                else "The router refused the sign-in without counting it as a wrong password. Someone may be signed in on its web page. Close that page and try again.",
            )
        }
        credentials = user
        signedInAt = clock()
        busySince = 0
        closedPages.clear()
    }

    private fun locked(seconds: Int) = RouterException(Problem.Locked, "Too many wrong passwords. The router unlocks in $seconds seconds.")

    private fun busy(): RouterException {
        if (clock() - busySince !in 0..BUSY_MS) busySince = clock()
        return RouterException(Problem.Busy, "Someone else is signed in to the router. The app will try again in two minutes.")
    }

    private fun signInAgain() {
        val user = credentials ?: throw RouterException(Problem.SignedOut, "Not signed in to the router.")
        // Losing the session right after signing in means another person took it. Step aside instead of fighting over it.
        if (clock() - busySince in 0..BUSY_MS || clock() - signedInAt in 0..30_000) throw busy()
        login(user, known = true)
    }

    fun logout() {
        if (credentials == null) return
        credentials = null
        try {
            val token = http.post(RAND_TOKEN, emptyMap()).text.trim()
            http.post("/logout.cgi?RequestFile=html/logout.html", mapOf("x.X_HW_Token" to token))
        } finally {
            http.clearCookies()
        }
    }

    private fun expired(r: Reply) = r.status == 403 || r.status == 302 || LOGIN_PAGE.containsMatchIn(r.text.take(6000))

    /** One page, signing in again once if the router dropped the session. */
    private fun page(path: String, form: Map<String, String>? = null): String {
        val name = path.substringBefore('?')
        if (credentials == null) throw RouterException(Problem.SignedOut, "Not signed in to the router.")
        if (name in closedPages) throw closed(name)
        fun send() = if (form == null) http.get(path) else http.post(path, form)
        var r = send()
        // 403 means either a lost session or a page this account may not open. A page everyone can open tells which.
        if (r.status == 403 && !expired(http.post(DEVICES, emptyMap()))) {
            r = send()
            if (r.status == 403) {
                closedPages += name
                throw closed(name)
            }
        }
        if (expired(r)) {
            signInAgain()
            r = send()
            if (expired(r)) throw RouterException(Problem.SignedOut, "The router ended the session.")
        }
        if (r.status >= 400) throw RouterException(Problem.Unsupported, "This router has no ${name.substringAfterLast('/')} page.", r.status)
        return r.text
    }

    private fun closed(name: String) =
        RouterException(Problem.Unsupported, "The router does not open ${name.substringAfterLast('/')} for this account.", 403)

    /** Null when the router has no such page. A page that only failed to load is still an error. */
    private fun <T> optional(read: () -> T): T? = try {
        read()
    } catch (e: RouterException) {
        if (e.problem == Problem.Unsupported && e.status in 400..499) null else throw e
    }

    private fun write(verb: String, page: String, targets: Map<String, String>, fields: Map<String, String>) {
        val token = TOKEN.firstNotNullOfOrNull { it.find(page(page))?.groupValues?.get(1) } ?: page(RAND_TOKEN, emptyMap()).trim()
        if (!Regex("[0-9a-zA-Z]{8,}").matches(token)) throw RouterException(Problem.Refused, "The router did not allow a change right now.")
        val query = (targets.map { "${it.key}=${it.value}" } + "RequestFile=$page").joinToString("&")
        val r = http.post(
            "/${page.substringBeforeLast('/')}/$verb.cgi?$query", fields + ("x.X_HW_Token" to token),
            mapOf("Referer" to "${http.origin}/$page"), timeoutSeconds = 35,
        )
        if (LOGIN_PAGE.containsMatchIn(r.text.take(6000)) || (r.status == 302 && r.location.orEmpty().contains("login", true))) {
            throw RouterException(Problem.SignedOut, "The router ended the session before it took the change. Try again.")
        }
        val code = ERROR_CODE.find(r.text)?.groupValues?.get(1)
        val failed = code != null && code.removePrefix("0x").any { it != '0' }
        if (r.status >= 400 || failed) throw RouterException(Problem.Refused, "The router refused the change" + (if (failed) " (code $code)." else "."), r.status)
    }

    /** Runs a change that can cut the connection. False means the answer was lost, so it may or may not have happened. */
    private fun attempt(change: () -> Unit): Boolean = try {
        change()
        true
    } catch (e: RouterException) {
        if (e.problem != Problem.Unreachable) throw e
        false
    }

    /** Reads back until the change shows, because the router can accept a change and then drop it. */
    private fun confirm(taken: Boolean, what: String, saved: () -> Boolean) {
        var lost: RouterException? = null
        repeat(confirmTries) { i ->
            if (i > 0) Thread.sleep(confirmWaitMs)
            try {
                if (saved()) return
                lost = null
            } catch (e: RouterException) {
                if (e.problem !in setOf(Problem.Unreachable, Problem.SignedOut, Problem.Busy)) throw e
                lost = e
            }
        }
        lost?.let {
            if (taken) throw RouterException(Problem.Unreachable, "The router took the change, but this device can't reach it now to check. If you changed the Wi-Fi name or password, join the network again.")
            throw it
        }
        throw RouterException(Problem.Refused, "The router accepted the change but did not save $what.")
    }

    // ---- overview

    fun info(): RouterInfo {
        val t = page("html/ssmp/deviceinfo/deviceinfo.asp")
        val v = PageData.vars(t)
        val d = PageData.objects(t, "stDeviceInfo").firstOrNull().orEmpty()
        return RouterInfo(
            model = d.at(4).ifEmpty { v["ProductName"].orEmpty() }.ifEmpty { "Huawei router" },
            serial = d.at(1), hardware = d.at(2), firmware = d.at(3),
            cpuPercent = v["cpuUsed"].number()?.toInt(), memoryPercent = v["memUsed"].number()?.toInt(), uptimeSeconds = v["dev_uptime"].number()?.toLong(),
        )
    }

    fun line(): LineStats {
        val t = page("html/ssmp/deviceinfo/dslinfo.asp")
        val a = PageData.objects(t, "DSLInfo").firstOrNull().orEmpty()
        val r = PageData.records(t, "DSLInfo").firstOrNull().orEmpty()
        fun find(pattern: String) = r.entries.firstOrNull { Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(it.key) }?.value.number()
        fun tenths(pattern: String) = find(pattern)?.div(10) // stored in tenths of a dB
        val down = a.at(3).number()?.toInt()
        return LineStats(
            up = a.at(1).contains(Regex("up|showtime", RegexOption.IGNORE_CASE)) || (down ?: 0) > 0,
            downKbps = down, upKbps = a.at(2).number()?.toInt(),
            maxDownKbps = find("down.*max")?.toInt(), maxUpKbps = find("up.*max")?.toInt(),
            snrDownDb = tenths("down.*(snr|noise|margin)"), snrUpDb = tenths("up.*(snr|noise|margin)"),
            attenuationDownDb = tenths("down.*atten"), attenuationUpDb = tenths("up.*atten"),
        )
    }

    fun traffic(): Traffic {
        val stats = PageData.objects(page("html/bbsp/waninfo/waninfo_tedata.asp"), "WANStats")
        return Traffic(received = stats.sumOf { it.at(6).toLongOrNull() ?: 0 }, sent = stats.sumOf { it.at(2).toLongOrNull() ?: 0 })
    }

    fun restart() {
        info() // proves the router is there, so a dropped connection below means it is restarting
        val page = RESTART_PAGES.firstOrNull { path -> optional { page(path) }?.contains("ResetBoard") == true }
            ?: throw RouterException(Problem.Unsupported, "The app could not find this router's restart button. Restart it from All settings.", 404)
        attempt { write("set", page, mapOf("x" to "$IGD.X_HW_DEBUG.SMP.DM.ResetBoard"), emptyMap()) }
        signedInAt = 0 // the session does not survive a restart, and signing in again is not a tug of war
    }

    // ---- answers kept for half a minute, because the router is slow to build their pages

    private inner class Kept<T : Any>(private val read: () -> T) {
        private var at = 0L
        private var value: T? = null
        val stale get() = value == null || clock() - at !in 0..30_000
        fun get(): T = value.takeUnless { stale } ?: read().also { value = it; at = clock() }
        fun forget() { value = null }
    }

    private val wifiBlocks = Kept { blockedMacs(WIFI_FILTER) }
    private val cableBlocks = Kept { blockedMacs(CABLE_FILTER) }
    private val speedLimits = Kept { optional { limits() }.orEmpty() }
    private val rules = listOf(wifiBlocks, cableBlocks, speedLimits)
    private val connection = Kept { findInternetConnection() }

    /**
     * Reads one rule page that [devices] needs and that is out of date. True while more are left. Calling this first
     * keeps [devices] short, so a waiting screen gets its turn between the pages.
     */
    fun refreshRules(): Boolean {
        rules.firstOrNull { it.stale }?.get()
        return rules.any { it.stale }
    }

    // ---- devices

    fun devices(): List<Device> {
        val users = PageData.objects(page(DEVICES, emptyMap()), "USERDevice", "USERDeviceNew")
        val stations = PageData.objects(page("html/amp/wlaninfo/getassociateddeviceinfo.asp", emptyMap()), "stAssociatedDevice")
            .filter { MAC.matches(it.at(1)) }.associateBy { normalMac(it[1]) }
        val blocks = wifiBlocks.get() + cableBlocks.get()
        val limits = speedLimits.get()

        val out = linkedMapOf<String, Device>()
        for (u in users) {
            if (!MAC.matches(u.at(2))) continue
            val mac = normalMac(u[2])
            if (out[mac]?.online == true) continue
            val station = stations[mac]
            val instance = station?.at(0)?.let { WLAN_INSTANCE.find(it)?.groupValues?.get(1) } ?: Regex("""^SSID(\d+)""").find(u.at(3))?.groupValues?.get(1)
            val online = u.at(6).equals("online", true)
            val limit = limits[mac]
            out[mac] = Device(
                mac, u.at(1), u.at(9).takeIf { it != "--" }.orEmpty(), online, mac in blocks,
                when {
                    instance != null -> wifiLink(instance)
                    u.at(3).startsWith("LAN") -> Link.Cable
                    else -> Link.Unknown
                },
                signalDbm = station?.at(5).number()?.toInt()?.takeIf { online && it != 0 },
                linkMbps = station?.at(4).number()?.toInt()?.takeIf { online },
                connectedSeconds = station?.at(2).number()?.toLong()?.takeIf { online },
                downLimitMbps = limit?.first, upLimitMbps = limit?.second,
            )
        }
        for ((mac, name) in blocks) if (mac !in out) out[mac] = Device(mac, "", name, online = false, blocked = true, link = Link.Unknown)
        return out.values.toList()
    }

    // ---- blocking

    private class Rule(val path: String, val ssid: String, val name: String, val mac: String)
    private class Filter(val page: String, val understood: Boolean, val enabled: Boolean, val allowOnly: Boolean, val rules: List<Rule>) {
        val wifi get() = page == WIFI_FILTER
        val target get() = "$SECURITY." + if (wifi) "WLANMacFilter" else "MacFilter"
    }

    private fun filter(page: String): Filter {
        val t = page(page)
        val v = PageData.vars(t)
        val at = if (page == WIFI_FILTER) 3 else 1
        return Filter(
            page, v["enableFilter"] in BITS && v["Mode"] in BITS, v["enableFilter"] == "1", v["Mode"] == "1",
            // The page's own script also builds blank rows, which have no address.
            PageData.objects(t, "stMacFilter").filter { MAC.matches(it.at(at)) }
                .map { Rule(it[0], if (at == 3) it[1] else "", it.at(2), normalMac(it[at])) },
        )
    }

    private fun blockedMacs(page: String): Map<String, String> =
        optional { filter(page) }?.takeIf { it.enabled && !it.allowOnly }?.rules.orEmpty().associate { it.mac to it.name }

    fun setBlocked(mac: String, blocked: Boolean, name: String = "") {
        val target = normalMac(mac)
        try {
            if (blocked) block(target, name) else for (page in listOf(WIFI_FILTER, CABLE_FILTER)) unlist(page) { it.mac == target }
        } finally {
            rules.forEach { it.forget() }
        }
    }

    private fun block(mac: String, name: String) {
        val pages = when (devices().firstOrNull { it.mac == mac }?.link) {
            Link.Cable -> listOf(CABLE_FILTER)
            Link.Wifi24, Link.Wifi5 -> listOf(WIFI_FILTER)
            else -> listOf(WIFI_FILTER, CABLE_FILTER)
        }
        // Everything is checked before the first change, so a refusal leaves the router as it was.
        val plan = pages.map { page ->
            val f = filter(page)
            if (!f.understood) throw RouterException(Problem.Refused, "The app could not read the router's device filter, so nothing was changed.")
            if (f.allowOnly) throw RouterException(Problem.Refused, "The router only lets in devices on its allow list. Blocking one now could cut off everyone else, so nothing was changed.")
            val sleeping = if (f.enabled) null else f.rules.firstOrNull { it.mac != mac }
            if (sleeping != null) throw RouterException(Problem.Refused, "The router's device filter is off but still lists ${sleeping.name.ifEmpty { sleeping.mac }}. Turning it on would block that device too, so nothing was changed. Clear the old list in All settings first.")
            val slots = (if (f.wifi) listOf("SSID-1", "SSID-5") else listOf("")).filter { ssid -> f.rules.none { it.mac == mac && it.ssid == ssid } }
            if (slots.any { ssid -> f.rules.count { it.ssid == ssid } >= MAX_BLOCKED }) throw RouterException(Problem.Refused, "The router blocks at most $MAX_BLOCKED devices. Unblock one first.")
            f to slots
        }
        val label = name.replace(Regex("[^A-Za-z0-9_ .-]"), "").trim().take(31).ifEmpty { "Device" }
        try {
            for ((f, slots) in plan) {
                for (ssid in slots) {
                    write("add", f.page, mapOf("x" to f.target),
                        if (f.wifi) mapOf("x.SourceMACAddress" to mac, "x.DeviceName" to label, "x.SSIDName" to ssid, "x.Enable" to "1")
                        else mapOf("x.SourceMACAddress" to mac, "x.DeviceAlias" to label))
                }
                if (!f.enabled) write("set", f.page, mapOf("x" to SECURITY), mapOf((if (f.wifi) "x.WlanMacFilterRight" else "x.MacFilterRight") to "1"))
                val now = filter(f.page)
                if (!now.enabled || now.rules.none { it.mac == mac }) throw RouterException(Problem.Refused, "The router accepted the block but did not save it.")
            }
        } catch (e: RouterException) {
            val had = plan.flatMap { (f, _) -> f.rules.map { it.path } }.toSet()
            for ((f, _) in plan) runCatching { unlist(f.page) { it.mac == mac && it.path !in had } }
            throw e
        }
    }

    private fun unlist(page: String, which: (Rule) -> Boolean) {
        val f = optional { filter(page) } ?: return
        val gone = f.rules.filter(which).ifEmpty { return }
        write("del", page, mapOf("x" to f.target), gone.associate { it.path to "" })
        if (filter(page).rules.any(which)) throw RouterException(Problem.Refused, "The router still lists this device as blocked.")
    }

    // ---- speed limits

    private class Policer(val id: String, val bitsPerSecond: Double, val on: Boolean)
    private class SpeedRule(val path: String, val policer: String, val source: String, val destination: String)
    private class Qos(val understood: Boolean, val enabled: Boolean, val noCeiling: Boolean, val upKbps: Double, val downKbps: Double, val policers: List<Policer>, val rules: List<SpeedRule>) {
        val ready get() = enabled && (noCeiling || (upKbps > 0 && downKbps > 0))
    }

    private fun qos(): Qos {
        val t = page(QOS)
        val band = PageData.objects(t, "QosSmartEnableInfo").firstOrNull().orEmpty()
        return Qos(
            understood = band.at(1) in BITS, enabled = band.at(1) == "1",
            noCeiling = PageData.vars(t)["QosBandLimitFlag"] == "1", // newer firmware has no limit for the whole house
            upKbps = band.at(2).number() ?: 0.0, downKbps = band.at(3).number() ?: 0.0,
            policers = PageData.objects(t, "QosSmartRateItem").filter { it.size >= 4 && it[0].isNotEmpty() }
                .map { Policer(it[0].substringAfterLast('.'), it[2].number() ?: 0.0, it[3] == "1") },
            rules = PageData.objects(t, "QosSmartItem").filter { it.size >= 19 && it[0].isNotEmpty() }
                .map { SpeedRule(it[0], it[16], it[17].uppercase(), it[18].uppercase()) },
        )
    }

    private fun limits(): Map<String, Pair<Double?, Double?>> {
        val q = qos()
        val rate = q.policers.associate { it.id to it.bitsPerSecond / 1e6 }
        val out = mutableMapOf<String, Pair<Double?, Double?>>()
        for (r in q.rules) {
            val mbps = rate[r.policer]?.takeIf { it > 0 } ?: continue
            if (r.destination.isNotEmpty()) out[r.destination] = mbps to out[r.destination]?.second
            if (r.source.isNotEmpty()) out[r.source] = out[r.source]?.first to mbps
        }
        return out
    }

    /** Null or zero removes the limit in that direction. */
    fun setSpeedLimit(mac: String, downMbps: Double?, upMbps: Double?) {
        try {
            limit(normalMac(mac), listOf(downMbps to "DestMACAddress", upMbps to "SourceMACAddress").filter { (it.first ?: 0.0) > 0 })
        } finally {
            rules.forEach { it.forget() }
        }
    }

    private fun limit(mac: String, wanted: List<Pair<Double?, String>>) {
        val q = qos()
        fun mine(r: SpeedRule) = r.source == mac || r.destination == mac
        val old = q.rules.filter(::mine)
        if (wanted.isNotEmpty() && !q.ready) {
            if (!q.understood) throw RouterException(Problem.Refused, "The app could not read the router's speed control, so nothing was changed.")
            if (!q.enabled && q.rules.any { !mine(it) && (it.policer.toIntOrNull() ?: -1) >= 0 }) {
                throw RouterException(Problem.Refused, "The router's speed control is off but still holds old limits. Turning it on would slow those devices too, so nothing was changed. Clear them in All settings first.")
            }
            val l = line()
            if ((l.downKbps ?: 0) == 0 || (l.upKbps ?: 0) == 0) throw RouterException(Problem.Refused, "Speed limits need the internet line to be up.")
            // The whole house shares this ceiling, so it is set to the most the line could ever carry.
            write("set", QOS, mapOf("z" to QUEUE), mapOf(
                "z.X_HW_Bandwidth" to maxOf(l.upKbps!!, l.maxUpKbps ?: 0).toString(),
                "z.X_HW_Down_Bandwidth" to maxOf(l.downKbps!!, l.maxDownKbps ?: 0).toString(),
            ))
        }
        if (old.isNotEmpty()) unlimit(old)
        try {
            for ((mbps, field) in wanted) addLimit(policer(maxOf(64_000L, Math.round(mbps!! * 1000) * 1000)), field, mac)
            val now = qos().rules.filter(::mine)
            if (now.size < wanted.size) throw RouterException(Problem.Refused, "The router did not save the speed limit.")
        } catch (e: RouterException) {
            // Back to what this device had before.
            runCatching { qos().rules.filter(::mine).takeIf { it.isNotEmpty() }?.let(::unlimit) }
            for (r in old) runCatching { addLimit(r.policer, if (r.destination.isNotEmpty()) "DestMACAddress" else "SourceMACAddress", mac) }
            throw e
        }
    }

    private fun unlimit(rules: List<SpeedRule>) = write("del", QOS, emptyMap(), rules.associate { it.path to "" })

    /** Each rule gets its own rate entry, because two devices on one entry would share its speed. */
    private fun policer(bitsPerSecond: Long): String {
        fun spare(): String? {
            val q = qos()
            return q.policers.firstOrNull { p -> p.on && p.bitsPerSecond.toLong() == bitsPerSecond && q.rules.none { it.policer == p.id } }?.id
        }
        spare()?.let { return it }
        val rate = bitsPerSecond.toString()
        write("add", QOS, mapOf("y" to "$QUEUE.Policer"), mapOf(
            "y.CommittedRate" to rate, "y.CommittedBurstSize" to rate, "y.PeakRate" to rate, "y.PeakBurstSize" to rate, "y.PolicerEnable" to "1",
        ))
        return spare() ?: throw RouterException(Problem.Refused, "The router did not save the speed limit.")
    }

    private fun addLimit(policer: String, field: String, mac: String) = write("add", QOS, mapOf("x" to "$QUEUE.Classification"), mapOf(
        "x.X_HW_Dircetion" to "inbound", // spelled this way by the router
        "x.ClassInterface" to "ALLLAN", "x.SourceMACAddress" to "", "x.DestMACAddress" to "",
        "x.DestIP" to "", "x.DestMask" to "", "x.SourceIP" to "", "x.SourceMask" to "", "x.Protocol" to "-1",
        "x.DestPort" to "-1", "x.DestPortRangeMax" to "-1", "x.SourcePort" to "-1", "x.SourcePortRangeMax" to "-1",
        "x.DSCPMark" to "-1", "x.EthernetPriorityMark" to "-1", "x.X_HW_OutHardwareQueue" to "0", "x.ClassPolicer" to policer,
    ) + ("x.$field" to mac))

    // ---- blocked websites

    fun siteBlocking(): SiteBlocking {
        val t = page(SITES_DATA)
        val template = PageData.records(t, "TemplatesListClass", listOf("domain", "Name", "UrlFilterPolicy", "UrlFilterRight")).ifEmpty {
            PageData.records(t, "TemplatesListExClass", listOf("domain", "Name", "UrlFilterPolicy", "UrlFilterRight"))
        }.firstOrNull { it["domain"].orEmpty().trimEnd('.') == TEMPLATE }
        if (template?.get("UrlFilterPolicy") == "1" && template["UrlFilterRight"] == "1") {
            throw RouterException(Problem.Unsupported, "The router's website filter is set to allow only listed sites. Change it in All settings first.", 409)
        }
        return SiteBlocking(template?.get("UrlFilterRight") == "1", siteRows(t).map { it.second }, siteDevices(t).map { it.second })
    }

    private fun siteRows(t: String) = PageData.objects(t, "UrlFilterUrlAddress", "UrlValueClass")
        .filter { it.at(0).startsWith("$TEMPLATE.") && it.at(1).isNotEmpty() }.map { it[0] to it[1] }

    private fun siteDevices(t: String) = PageData.objects(t, "ChildListClass")
        .filter { MAC.matches(it.at(1)) && it.at(3) == "1" }.map { it[0] to normalMac(it[1]) }

    fun addBlockedSite(address: String) {
        val site = normalSite(address) ?: throw RouterException(Problem.Invalid, "Enter a website like example.com.")
        val now = siteBlocking()
        if (site !in now.sites) write("add", SITES, mapOf("x" to "$TEMPLATE.UrlFilter"), mapOf("x.UrlAddress" to site))
        if (!now.active) write("set", SITES, mapOf("x" to TEMPLATE), mapOf("x.UrlFilterRight" to "1", "x.UrlFilterPolicy" to "0"))
        val after = siteBlocking()
        if (site !in after.sites || !after.active) throw RouterException(Problem.Refused, "The router did not save the website.")
    }

    fun removeBlockedSite(site: String) {
        val rows = siteRows(page(SITES_DATA)).filter { it.second == site }.ifEmpty { return }
        write("del", SITES, emptyMap(), rows.associate { it.first to "" })
        if (site in siteBlocking().sites) throw RouterException(Problem.Refused, "The router still lists this website.")
    }

    fun setSitesBlockedFor(mac: String, blocked: Boolean, name: String = "") {
        val target = normalMac(mac)
        val rows = siteDevices(page(SITES_DATA))
        val mine = rows.filter { it.second == target }
        if (blocked == mine.isNotEmpty()) return
        if (blocked) {
            if (rows.size >= MAX_BLOCKED) throw RouterException(Problem.Refused, "The router filters websites for at most $MAX_BLOCKED devices.")
            val label = name.replace(Regex("[^A-Za-z0-9_ .-]"), "").trim().take(31).ifEmpty { "Device" }
            write("add", SITES, mapOf("x" to "$SECURITY.ParentalCtrl.MAC"), mapOf("x.MACAddress" to target, "x.Description" to label, "x.TemplateInst" to "1"))
        } else {
            write("del", SITES, emptyMap(), mine.associate { it.first to "" })
        }
        if (siteDevices(page(SITES_DATA)).any { it.second == target } != blocked) throw RouterException(Problem.Refused, "The router did not save the change.")
    }

    // ---- Wi-Fi

    private class Wlan(val id: String, val path: String, val masterOn: Boolean, val basic: Map<String, String>, val radio: Map<String, String>, val key: String?, val wps: String?)
    private val channelCache = mutableMapOf<List<String>, List<Int>>()

    private fun wlans(): List<Wlan> {
        val basic = page(WLAN)
        val radio = page("html/amp/wlanadv/wlanadvance_com_api.asp")
        val lists = page("html/amp/common/wlan_list.asp")
        fun row(t: String, ctor: String, path: String) = PageData.records(t, ctor).firstOrNull { it["domain"] == path }
        val providerOwned = PageData.records(lists, "stIspWlan").mapNotNull { it["SSID_IDX"] } // the company's hotspots
        val on = row(lists, "stWlanEnable", LAN)?.get("enable") != "0"
        return PageData.records(basic, "stWlan").mapNotNull { w ->
            val path = w["domain"].orEmpty()
            val id = Regex("""WLANConfiguration\.(\d+)$""").find(path)?.groupValues?.get(1) ?: return@mapNotNull null
            if (id in providerOwned) return@mapNotNull null
            Wlan(id, path, on, w, row(radio, "stWlanWifi", path).orEmpty(), row(basic, "stPreSharedKey", "$path.PreSharedKey.1")?.get("psk"), row(basic, "stWpsPin", "$path.WPS")?.get("Enable"))
        }
    }

    private fun allowedChannels(w: Wlan, width: String = w.radio["X_HW_HT20"].orEmpty()): List<Int> {
        val band = if (wifiLink(w.id) == Link.Wifi5) "5G" else "2G"
        val country = w.radio["RegulatoryDomain"] ?: "EG"
        val standard = w.radio["X_HW_Standard"].orEmpty()
        return channelCache.getOrPut(listOf(band, country, standard, width)) {
            val t = optional { page("html/amp/common/WlanChannel.asp?&1=1", mapOf("freq" to band, "country" to country, "standard" to standard, "width" to width)) }
            Regex("""^\s*([\d,\s]+)""").find(t.orEmpty())?.groupValues?.get(1).orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }
        }
    }

    fun wifi(): List<WifiNetwork> = wlans().map { w ->
        val beacon = w.basic["BeaconType"].orEmpty()
        val open = beacon == "Basic" && w.basic["BasicEncryptionModes"] == "None"
        val channel = if (w.radio["AutoChannelEnable"] == "1") 0 else w.radio["Channel"]?.toIntOrNull()
        WifiNetwork(
            id = w.id, link = wifiLink(w.id), ssid = w.basic["ssid"].orEmpty(),
            enabled = w.masterOn && w.basic["enable"] == "1", hidden = w.basic["wlHide"] == "0", // the field really means "show"
            password = w.key?.takeUnless { open || it.isEmpty() || it.all { c -> c == '*' } },
            security = if (open) "Open" else if (beacon == "Basic") "WEP" else SECURITY_NAMES[beacon] ?: beacon,
            channel = channel, channels = allowedChannels(w).takeIf { it.isNotEmpty() }?.let { (listOf(0) + it + listOfNotNull(channel)).distinct().sorted() }.orEmpty(),
            width = WIDTHS.entries.firstOrNull { it.value == w.radio["X_HW_HT20"] }?.key,
            powerPercent = w.radio["TransmitPower"]?.toIntOrNull(), wps = w.wps?.let { it == "1" },
        )
    }

    fun setWifi(id: String, change: WifiChange) {
        val all = wlans()
        val w = all.firstOrNull { it.id == id } ?: throw RouterException(Problem.Invalid, "No such Wi-Fi network.")
        change.ssid?.let { if (it.isBlank() || it.toByteArray().size > 32) throw RouterException(Problem.Invalid, "The name must be 1 to 32 characters.") }
        change.password?.let { if (it.length !in 8..63 || it.any { c -> c !in ' '..'~' }) throw RouterException(Problem.Invalid, "The password must be 8 to 63 English letters, digits or symbols.") }
        if (change.security != null && change.security !in SECURITY_FIELDS) throw RouterException(Problem.Invalid, "Choose WPA2 or WPA/WPA2.")
        if (change.password != null && w.basic["BeaconType"] == "Basic" && change.security == null) throw RouterException(Problem.Invalid, "This network has no password now. Choose WPA2 together with the new password.")
        if (change.security != null && change.password == null && w.basic["BeaconType"] == "Basic") throw RouterException(Problem.Invalid, "Enter a password for the new security type.")
        if (change.width != null && change.width !in WIDTHS) throw RouterException(Problem.Invalid, "Unknown channel width.")
        if ((change.channel ?: 0) > 0) {
            val allowed = allowedChannels(w, change.width?.let(WIDTHS::getValue) ?: w.radio["X_HW_HT20"].orEmpty())
            if (allowed.isNotEmpty() && change.channel !in allowed) throw RouterException(Problem.Invalid, "The router can't use channel ${change.channel} with this width.")
        }

        val basic = buildMap {
            change.ssid?.let { put("y.SSID", it) }
            change.hidden?.let { put("y.SSIDAdvertisementEnabled", if (it) "0" else "1") }
            change.enabled?.let { put("y.Enable", if (it) "1" else "0") }
            change.security?.let { putAll(SECURITY_FIELDS.getValue(it)) }
        }.toMutableMap()
        val targets = linkedMapOf<String, String>()
        if (basic.isNotEmpty()) targets["y"] = w.path
        change.password?.let { targets["k"] = "${w.path}.PreSharedKey.1"; basic["k.PreSharedKey"] = it }
        change.wps?.let { targets["z"] = "${w.path}.WPS"; basic["z.Enable"] = if (it) "1" else "0" }
        val radio = buildMap {
            change.channel?.let { put("y.Channel", it.toString()); put("y.AutoChannelEnable", if (it == 0) "1" else "0") }
            change.width?.let { put("y.X_HW_HT20", WIDTHS.getValue(it)) }
            change.powerPercent?.let { put("y.TransmitPower", it.toString()) }
        }

        var taken = true
        if (change.enabled == true && !w.masterOn) taken = attempt { write("set", WLAN, mapOf("y" to LAN), mapOf("y.X_HW_WlanEnable" to "1")) }
        // Channel, width and power belong to the band, and the router keeps them on the band's first network.
        val first = all.first { wifiLink(it.id) == wifiLink(id) }
        if (radio.isNotEmpty()) taken = attempt { write("set", "html/amp/wlanadv/WlanAdvance.asp", mapOf("y" to first.path), radio) } && taken
        if (basic.isNotEmpty()) taken = attempt { write("set", WLAN, targets, basic) } && taken
        confirm(taken, "the Wi-Fi change") {
            val now = wifi().firstOrNull { it.id == id } ?: return@confirm false
            fun <T> same(want: T?, got: T?) = want == null || want == got
            same(change.ssid, now.ssid) && same(change.enabled, now.enabled) && same(change.hidden, now.hidden) &&
                (now.password == null || same(change.password, now.password)) && same(change.security, now.security) &&
                same(change.channel, now.channel) && same(change.width, now.width) && same(change.powerPercent, now.powerPercent) && same(change.wps, now.wps)
        }
    }

    private fun offHoursPage(): Pair<Boolean, Map<String, String>?> {
        val t = page(OFF_HOURS)
        val on = PageData.vars(t)["wlanSchecuelEnable"] ?: throw RouterException(Problem.Unsupported, "The router did not show its Wi-Fi schedule.", 404)
        val set = PageData.records(t, "stDuration").filter { Regex("""\.Duration\.\d$""").containsMatchIn(it["domain"].orEmpty()) && (it["StartTime"].orEmpty() + it["EndTime"].orEmpty()).isNotEmpty() }
        if (set.size > 1) throw RouterException(Problem.Unsupported, "The router already has several Wi-Fi off times. Change them in All settings.", 409)
        return (on == "1") to set.firstOrNull()
    }

    fun wifiOffHours(): WifiOffHours {
        val (on, row) = offHoursPage()
        fun minutes(s: String?) = s.orEmpty().split(':').map { it.toIntOrNull() ?: 0 }.let { it[0] * 60 + it.getOrElse(1) { 0 } }
        return WifiOffHours(on && row != null, minutes(row?.get("StartTime")), minutes(row?.get("EndTime")),
            row?.get("RepeatDay")?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet() ?: (1..7).toSet())
    }

    fun setWifiOffHours(want: WifiOffHours) {
        if (want.enabled && (want.start == want.stop || want.days.isEmpty())) throw RouterException(Problem.Invalid, "Choose different start and end times and at least one day.")
        var taken = true
        val now = wifiOffHours()
        if (want.enabled && want.copy(enabled = now.enabled) != now || want.enabled && offHoursPage().second == null) {
            val targets = linkedMapOf<String, String>()
            val fields = linkedMapOf<String, String>()
            for (i in 1..4) {
                targets["x$i"] = "$WIFI_SHUTDOWN.Duration.$i"
                fields["x$i.StartTime"] = if (i == 1) "${want.start / 60}:${want.start % 60}" else ""
                fields["x$i.EndTime"] = if (i == 1) "${want.stop / 60}:${want.stop % 60}" else ""
                fields["x$i.RepeatDay"] = (if (i == 1) want.days.sorted() else (1..7)).joinToString(",")
            }
            taken = attempt { write("set", OFF_HOURS, targets, fields) }
        }
        if (offHoursPage().first != want.enabled) taken = attempt { write("set", OFF_HOURS, mapOf("x" to WIFI_SHUTDOWN), mapOf("x.Enable" to if (want.enabled) "1" else "0")) } && taken
        confirm(taken, "the Wi-Fi schedule") { wifiOffHours().let { if (want.enabled) it == want else !it.enabled } }
    }

    // ---- home network

    fun lan(): LanSettings {
        val t = page(DHCP)
        val d = PageData.records(t, "dhcpmainst").firstOrNull { !it["domain"].isNullOrEmpty() }.orEmpty()
        val own = PageData.records(t, "stipaddr").firstOrNull { !it["domain"].isNullOrEmpty() }.orEmpty()
        val dns = d["MainDNS"].orEmpty().ifEmpty { d["DNSServers"].orEmpty() }.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "0.0.0.0" }
        return LanSettings(own["ipaddr"].orEmpty(), own["subnetmask"].orEmpty(), d["enable"] == "1", d["startip"].orEmpty(), d["endip"].orEmpty(), d["leasetime"]?.toIntOrNull(), dns)
    }

    /** An empty [LanSettings.dns] hands the choice back to the internet provider. */
    fun setLan(want: LanSettings) {
        val now = lan()
        if (now.routerIp.isEmpty()) throw RouterException(Problem.Unsupported, "The router did not show its network settings.", 404)
        if (want.dns.size > 2 || want.dns.any { ipNumber(it) == null }) throw RouterException(Problem.Invalid, "Enter up to two DNS addresses like 1.1.1.1.")
        if (want.rangeStart != now.rangeStart || want.rangeEnd != now.rangeEnd) {
            val mask = ipNumber(now.subnet) ?: 0
            val router = ipNumber(now.routerIp) ?: 0
            val from = ipNumber(want.rangeStart)
            val to = ipNumber(want.rangeEnd)
            if (from == null || to == null || from > to || from and mask != router and mask || to and mask != router and mask || router in from..to) {
                throw RouterException(Problem.Invalid, "The addresses must be in the router's network and leave out ${now.routerIp}.")
            }
        }
        val fields = buildMap {
            if (want.dns != now.dns) put("z.X_HW_DNSList", want.dns.joinToString(","))
            if (want.dhcp != now.dhcp) put("z.DHCPServerEnable", if (want.dhcp) "1" else "0")
            if (want.rangeStart != now.rangeStart) put("z.MinAddress", want.rangeStart)
            if (want.rangeEnd != now.rangeEnd) put("z.MaxAddress", want.rangeEnd)
            if (want.leaseSeconds != now.leaseSeconds) want.leaseSeconds?.let { put("z.DHCPLeaseTime", it.toString()) }
        }.ifEmpty { return }
        val taken = attempt { write("set", DHCP, mapOf("z" to "$LAN.LANHostConfigManagement"), fields) }
        confirm(taken, "the network settings") { lan().let { it.copy(leaseSeconds = want.leaseSeconds) == want && (want.leaseSeconds == null || it.leaseSeconds == want.leaseSeconds) } }
    }

    // ---- port forwarding, DMZ and dynamic DNS

    /** Rules hang on the internet connection. On any other connection they are saved and do nothing. */
    private fun findInternetConnection(): String {
        val t = page("html/bbsp/common/getwanlist.asp", emptyMap())
        // Columns: status, mode, NAT, services, extra services, TR-069 only, IPv4.
        val found = mapOf("WanIP" to listOf(12, 13, 18, 26, 27, 28, 30), "WanPPP" to listOf(12, 13, 16, 27, 28, 29, 32)).flatMap { (ctor, at) ->
            PageData.objects(t, ctor).filter { a ->
                val (status, mode, nat, services, extra) = at.take(5).map { a.at(it) }
                status == "Connected" && mode == "IP_Routed" && nat == "1" && a.at(at[5]) == "0" && a.at(at[6]) == "1" && "INTERNET" in extra.ifEmpty { services }.uppercase()
            }.map { it[0] }
        }
        return found.singleOrNull() ?: throw RouterException(Problem.Unsupported,
            if (found.isEmpty()) "The router shows no working internet connection, which this setting needs." else "The router has more than one internet connection. Use All settings for this.", 409)
    }

    /** Read again before a change, so a rule never lands on a connection that is gone. */
    private fun currentConnection(): String {
        connection.forget()
        return connection.get()
    }

    private class Mapping(val path: String, val row: Map<String, String>, val ports: List<Map<String, String>>)

    private fun mappings(): List<Mapping> {
        val t = page(FORWARDS)
        val lists = PageData.records(t, "stPortMappingPortList")
        return PageData.records(t, "stPortMap").filter { it["domain"].orEmpty().startsWith(IGD) && !it["InClient"].isNullOrEmpty() }
            .map { r -> Mapping(r.getValue("domain"), r, lists.filter { it["domain"].orEmpty().startsWith("${r["domain"]}.X_HW_Portlist.") }) }
    }

    /** Ports are stored as "80", "80:90" or "80:0". */
    private fun ports(s: String?): Pair<Int, Int> = s.orEmpty().split(':').map { it.toIntOrNull() ?: 0 }.let { it[0] to (it.getOrNull(1)?.takeIf { e -> e > 0 } ?: it[0]) }

    fun forwards(): List<PortForward> = mappings().flatMap { m ->
        m.ports.map { p ->
            val (from, to) = ports(p["ExternalPort"])
            PortForward(if (m.ports.size > 1) "${m.path}#${p["domain"]!!.substringAfterLast('.')}" else m.path, m.row["Description"].orEmpty(), m.row["ProtMapEnabled"] == "1",
                p["Protocol"].orEmpty().uppercase(), from, to, m.row.getValue("InClient"), ports(p["InternalPort"]).first)
        }
    }

    fun addForward(f: PortForward) {
        val span = f.externalEnd - f.externalStart
        if (f.externalStart !in 1..65535 || f.externalEnd !in 1..65535 || span < 0 || f.internalPort < 1 || f.internalPort + span > 65535) throw RouterException(Problem.Invalid, "Ports must be between 1 and 65535.")
        if (f.protocol !in PROTOCOLS) throw RouterException(Problem.Invalid, "Choose TCP, UDP or both.")
        requireHomeAddress(f.internalIp)
        val before = forwards()
        if (before.any { it.externalStart <= f.externalEnd && f.externalStart <= it.externalEnd && (it.protocol == f.protocol || "TCP/UDP" in listOf(it.protocol, f.protocol)) }) {
            throw RouterException(Problem.Invalid, "Another rule already uses these ports.")
        }
        val x = "GROUP_a_x"
        val y = "GROUP_a_ya"
        val taken = attempt {
            write("addcfgajax", FORWARDS, linkedMapOf(x to "${currentConnection()}.PortMapping", y to "$x.X_HW_Portlist"), mapOf(
                "$x.PortMappingEnabled" to if (f.enabled) "1" else "0", "$x.PortMappingDescription" to f.name, "$x.InternalClient" to f.internalIp,
                "$x.RemoteHost" to "", "$x.X_HW_RemoteHostRange" to "", "$x.X_HW_ExternalIP" to "",
                "$y.Protocol" to f.protocol, "$y.InternalPort" to if (span > 0) "${f.internalPort}:${f.internalPort + span}" else "${f.internalPort}",
                "$y.ExternalPort" to "${f.externalStart}:${f.externalEnd}",
            ))
        }
        confirm(taken, "the port rule") { forwards().any { now -> before.none { it.id == now.id } && now.copy(id = f.id, name = f.name) == f } }
    }

    fun removeForward(id: String) {
        val m = mappings().firstOrNull { it.path == id.substringBefore('#') } ?: return
        if (m.ports.size > 1) throw RouterException(Problem.Unsupported, "This rule holds several port ranges. Remove it in All settings.", 409)
        val taken = attempt { write("del", FORWARDS, emptyMap(), mapOf(m.path to "")) }
        confirm(taken, "the removal") { mappings().none { it.path == m.path } }
    }

    private fun requireHomeAddress(ip: String) {
        val lan = lan()
        val mask = ipNumber(lan.subnet) ?: 0
        val address = ipNumber(ip)
        if (address == null || ip == lan.routerIp || address and mask != (ipNumber(lan.routerIp) ?: 0) and mask) throw RouterException(Problem.Invalid, "Enter the address of a device in your home, like ${lan.rangeStart}.")
    }

    private fun dmzRow(wan: String) = PageData.records(page(DMZ), "stDMZInfo", listOf("domain", "DMZEnable", "DMZHostIPAddress")).firstOrNull { it["domain"].orEmpty().startsWith("$wan.") }

    fun dmz(): Dmz = dmzRow(connection.get()).let { Dmz(it?.get("DMZEnable") == "1", it?.get("DMZHostIPAddress").orEmpty()) }

    fun setDmz(want: Dmz) {
        val wan = currentConnection()
        val row = dmzRow(wan)
        if (row == null && !want.enabled) return
        if (want.enabled) requireHomeAddress(want.ip)
        val ip = want.ip.ifEmpty { row?.get("DMZHostIPAddress").orEmpty() }
        val taken = attempt { write(if (row == null) "add" else "set", DMZ, mapOf("x" to "$wan.X_HW_DMZ"), mapOf("x.DMZEnable" to if (want.enabled) "1" else "0", "x.DMZHostIPAddress" to ip)) }
        confirm(taken, "the DMZ setting") { dmz().let { it.enabled == want.enabled && (!want.enabled || it.ip == ip) } }
    }

    private fun ddnsRow(wan: String) = PageData.records(page(DDNS), "stDdns").firstOrNull { it["domain"].orEmpty().startsWith("$wan.") }

    fun ddns(): Ddns = ddnsRow(connection.get()).let { Ddns(it?.get("Enable") == "1", it?.get("Provider").orEmpty(), it?.get("DomainName").orEmpty(), it?.get("Username").orEmpty()) }

    /** An empty [password] keeps the saved one. */
    fun setDdns(want: Ddns, password: String) {
        val wan = currentConnection()
        val row = ddnsRow(wan)
        if (row == null && !want.enabled) return
        val same = row != null && row["Provider"] == want.provider
        val server = (if (same) row!!["HostName"] else DDNS_SERVERS[want.provider]) ?: throw RouterException(Problem.Invalid, "Choose a provider.")
        if (want.host.isBlank() || want.username.isBlank() || (!same && password.isEmpty())) throw RouterException(Problem.Invalid, "Enter the domain, username and password.")
        val taken = attempt {
            write(if (row == null) "add" else "set", DDNS, mapOf("x" to (row?.get("domain") ?: "$wan.X_HW_DDNSConfiguration")), mapOf(
                "x.DDNSCfgEnabled" to if (want.enabled) "1" else "0", "x.DDNSProvider" to want.provider, "x.DDNSUsername" to want.username,
                "x.ServicePort" to if (same) row!!["Port"].orEmpty() else "80", "x.DDNSDomainName" to want.host, "x.DDNSHostName" to server,
            ) + if (password.isEmpty()) emptyMap() else mapOf("x.DDNSPassword" to password))
        }
        confirm(taken, "the dynamic DNS setting") { ddns() == want }
    }

    // ---- switches

    private fun optionalPage(path: String) = optional { page(path) }.orEmpty()

    /** Switches the firmware does not have are left out. */
    fun toggles(): List<Toggle> = upnp() + led() + firewall() + alg() + dos()

    private fun upnp() = PageData.vars(optionalPage(UPNP))["enblMainUpnp"]?.takeIf { it in BITS }?.let { listOf(Toggle("upnp", it, ON_OFF)) }.orEmpty()

    private fun led(): List<Toggle> = when (PageData.vars(optionalPage(LED))["EnableLedSwitch"]) { // 0 on, 1 off, 2 off at set hours
        "0" -> listOf(Toggle("led", "1", ON_OFF))
        "1", "2" -> listOf(Toggle("led", "0", ON_OFF))
        else -> emptyList()
    }

    private fun firewall(): List<Toggle> {
        val v = PageData.vars(optionalPage(FIREWALL))
        if (v["CfgModeWord"] != "DTEDATA2WIFI" || v["Tr181FltsecEnable"] == null) return emptyList()
        val value = when {
            v["Tr181FltsecEnable"] == "0" -> "off"
            v["AdvancedLevelValue"] == "$FIREWALL_LEVEL.1" -> "low"
            v["AdvancedLevelValue"] == "$FIREWALL_LEVEL.2" -> "high"
            else -> "standard"
        }
        return listOf(Toggle("firewall", value, (FIREWALL_FIELDS.keys + value).toList()))
    }

    private fun algRow() = PageData.records(optionalPage(ALG), "stAlg").firstOrNull { !it["domain"].isNullOrEmpty() }.orEmpty()
    private fun dosRow() = PageData.records(optionalPage(DOS), "stDos").firstOrNull { !it["domain"].isNullOrEmpty() }.orEmpty()

    private fun alg() = algRow().let { row -> ALG_NAMES.mapNotNull { (id, names) -> row[names.first]?.takeIf { it in BITS }?.let { Toggle(id, it, ON_OFF) } } }
    private fun dos() = dosRow().let { row -> DOS_NAMES.filter { (_, keys) -> keys.all { row[it] in BITS } }.map { (id, keys) -> Toggle(id, if (keys.all { row[it] == "1" }) "1" else "0", ON_OFF) } }

    fun setToggle(id: String, value: String) {
        val read: () -> List<Toggle> = when {
            id == "upnp" -> ::upnp
            id == "led" -> ::led
            id == "firewall" -> ::firewall
            id.startsWith("alg_") -> ::alg
            else -> ::dos
        }
        val now = read().firstOrNull { it.id == id }
        if (now == null || (if (id == "firewall") value !in FIREWALL_FIELDS else value !in BITS)) throw RouterException(Problem.Invalid, "This router has no such switch.")
        val taken = attempt {
            when {
                id == "upnp" -> write("set", UPNP, linkedMapOf("x" to "$IGD.X_HW_MainUPnP", "y" to "$IGD.X_HW_SlvUPnP"), mapOf("x.Enable" to value, "y.Enable" to value))
                id == "led" -> write("set", LED, mapOf("x" to "$IGD.X_HW_SSMPPDT.Deviceinfo"), mapOf("x.X_HW_LedSwitch" to if (value == "1") "0" else "1"))
                id == "firewall" -> write("set", FIREWALL, mapOf("x" to "$SECURITY.Firewall"), FIREWALL_FIELDS.getValue(value))
                // These two pages always send their whole form, so everything else goes back as the router reported it.
                id.startsWith("alg_") -> algRow().let { row ->
                    write("set", ALG, mapOf("x" to "$IGD.X_HW_ALG"), ALG_NAMES.filter { (_, n) -> n.first in row }.map { (i, n) -> "x.${n.second}" to if (i == id) value else row.getValue(n.first) }.toMap() +
                        listOf("RTCPEnable", "RTCPPort").filter { it in row }.associate { "x.$it" to row.getValue(it) })
                }
                else -> dosRow().let { row ->
                    write("set", DOS, mapOf("x" to "$SECURITY.Dosfilter"), DOS_NAMES.values.flatten().filter { it in row }.associate { "x.$it" to if (it in DOS_NAMES.getValue(id)) value else row.getValue(it) })
                }
            }
        }
        confirm(taken, "the change") { read().firstOrNull { it.id == id }?.value == value }
    }

    companion object {
        const val MAX_BLOCKED = 8
        val PROTOCOLS = listOf("TCP", "UDP", "TCP/UDP")
        val DDNS_SERVERS = mapOf("no-ip" to "dynupdate.no-ip.com", "dyndns" to "members.dyndns.org", "dyndns-static" to "members.dyndns.org", "easydns" to "members.easydns.com")
        /** Channel width in MHz, and the router's number for it. */
        val WIDTHS = mapOf("20" to "1", "20/40" to "0", "40" to "2", "20/40/80" to "3")
        val SECURITY_FIELDS = mapOf(
            "WPA2" to mapOf("y.BeaconType" to "11i", "y.IEEE11iAuthenticationMode" to "PSKAuthentication", "y.IEEE11iEncryptionModes" to "AESEncryption"),
            "WPA/WPA2" to mapOf("y.BeaconType" to "WPAand11i", "y.X_HW_WPAand11iAuthenticationMode" to "PSKAuthentication", "y.X_HW_WPAand11iEncryptionModes" to "TKIPandAESEncryption"),
        )

        private const val BUSY_MS = 120_000L
        private const val IGD = "InternetGatewayDevice"
        private const val LAN = "$IGD.LANDevice.1"
        private const val SECURITY = "$IGD.X_HW_Security"
        private const val QUEUE = "$IGD.QueueManagement"
        private const val TEMPLATE = "$SECURITY.ParentalCtrl.Templates.1"
        private const val WIFI_SHUTDOWN = "$LAN.X_HW_WLANShutDownCtrl"
        private const val FIREWALL_LEVEL = "$SECURITY.Firewall.Level"

        /** Firmware versions keep the restart button in different places. */
        private val RESTART_PAGES = listOf("html/ssmp/devicemanagement/devicemanagement.asp", "html/ssmp/devmanage/e8cdevicemanormal.asp", "html/ssmp/devmanage/devmanage.asp", "html/ssmp/cfgfile/cfgfileroot.asp", "html/ssmp/reset/reset.asp")

        private const val RAND_TOKEN = "html/ssmp/common/GetRandToken.asp"
        private const val DEVICES = "html/bbsp/common/GetLanUserDevInfo.asp"
        private const val WIFI_FILTER = "html/bbsp/wlanmacfilter/wlanmacfilter.asp"
        private const val CABLE_FILTER = "html/bbsp/macfilter/macfilter.asp"
        private const val QOS = "html/bbsp/qosconfig/qosconfig.asp"
        private const val SITES = "html/bbsp/parentalctrl/parentalctrlstatus_egypt.asp"
        private const val SITES_DATA = "html/bbsp/common/parentalctrlinfo.asp"
        private const val WLAN = "html/amp/wlanbasic/WlanBasic.asp"
        private const val OFF_HOURS = "html/amp/wifische/WlanSchedule.asp"
        private const val DHCP = "html/bbsp/dhcpservercfg/dhcp2.asp"
        private const val FORWARDS = "html/bbsp/portmapping/portmapping_dtedata.asp"
        private const val DMZ = "html/bbsp/dmz/dmz_dtedata.asp"
        private const val DDNS = "html/bbsp/ddns/ddns_tedata.asp"
        private const val UPNP = "html/bbsp/upnp/upnp.asp"
        private const val LED = "html/ssmp/ledcfg/ledcfg.asp"
        private const val FIREWALL = "html/bbsp/firewalllevel/firewalllevel.asp"
        private const val ALG = "html/bbsp/alg/alg.asp"
        private const val DOS = "html/bbsp/Dos/Dos.asp"

        private val BITS = setOf("0", "1")
        private val ON_OFF = listOf("0", "1")
        private val MAC = Regex("""([0-9a-fA-F]{2}[:-]?){6}""")
        private val WLAN_INSTANCE = Regex("""WLANConfiguration\.(\d+)""")
        private val LOGIN_PAGE = Regex("""function GetRandCnt|/login\.asp""")
        private val ERROR_CODE = Regex("""err(?:or)?Code\s*=\s*['"]?(0x[0-9a-fA-F]+|\d+)""", RegexOption.IGNORE_CASE)
        private val TOKEN = listOf(Regex("""id=["']hwonttoken["'][^>]*value=["']([0-9a-zA-Z]+)["']""", RegexOption.IGNORE_CASE), Regex("""value=["']([0-9a-zA-Z]+)["'][^>]*id=["']hwonttoken["']""", RegexOption.IGNORE_CASE))
        private val SECURITY_NAMES = mapOf("11i" to "WPA2", "WPAand11i" to "WPA/WPA2")
        private val FIREWALL_FIELDS = mapOf(
            "off" to mapOf("x.Enable" to "0", "x.AdvancedLevel" to ""),
            "low" to mapOf("x.Enable" to "1", "x.AdvancedLevel" to "$FIREWALL_LEVEL.1"),
            "high" to mapOf("x.Enable" to "1", "x.AdvancedLevel" to "$FIREWALL_LEVEL.2"),
        )
        /** Our id, then the name the page reads and the name it sends. */
        private val ALG_NAMES = listOf(
            "alg_ftp" to ("FTPEnable" to "FtpEnable"), "alg_tftp" to ("TFTPEnable" to "TftpEnable"), "alg_h323" to ("H323Enable" to "H323Enable"), "alg_sip" to ("SipEnable" to "SipEnable"),
            "alg_rtsp" to ("RTSPEnable" to "RTSPEnable"), "alg_pptp" to ("PptpEnable" to "PptpEnable"), "alg_l2tp" to ("L2TPForward" to "L2TPForward"), "alg_ipsec" to ("IPSecForward" to "IPSecForward"),
        )
        private val DOS_NAMES = linkedMapOf(
            "dos_syn" to listOf("SynFloodEn"), "dos_ping" to listOf("IcmpEchoReplyEn", "PingSweepEn"), "dos_icmp_redirect" to listOf("IcmpRedirectEn"),
            "dos_land" to listOf("LandEn"), "dos_smurf" to listOf("SmurfEn"), "dos_winnuke" to listOf("WinnukeEn"),
        )

        private fun List<String>.at(i: Int) = getOrElse(i) { "" }
        private fun String?.number(): Double? = this?.replace("%", "")?.trim()?.toDoubleOrNull()
        private fun wifiLink(instance: String) = if ((instance.toIntOrNull() ?: 1) >= 5) Link.Wifi5 else Link.Wifi24
        fun normalMac(mac: String): String = mac.filter { it.isLetterOrDigit() }.uppercase().chunked(2).joinToString(":")
        fun ipNumber(ip: String): Long? = ip.trim().split('.').map { it.toLongOrNull()?.takeIf { n -> n in 0..255 } ?: return null }.takeIf { it.size == 4 }?.fold(0L) { sum, n -> sum * 256 + n }
        fun normalSite(address: String): String? = address.trim().lowercase().substringAfter("://").removePrefix("www.").substringBefore('/').substringBefore('?').substringBefore(':')
            .takeIf { Regex("""[a-z0-9-]+(\.[a-z0-9-]+)+""").matches(it) }
    }
}
