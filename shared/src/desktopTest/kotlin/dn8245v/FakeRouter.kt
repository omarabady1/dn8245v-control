package dn8245v

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dn8245v.router.HuaweiRouter
import dn8245v.router.RouterHttp
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Base64
import java.util.concurrent.Executors

/**
 * A stand-in for the DN8245V-56, with the rules that make the real one easy to upset: one admin session, a lock after
 * three wrong passwords, write tokens that work once, and filters that can be switched off with old rules inside.
 * Page layouts follow Bawaba's stand-in (MIT, see NOTICE), which was read off a real router.
 */
class FakeRouter : AutoCloseable {
    class Wlan(var ssid: String, var on: String = "1", var shown: String = "1", var beacon: String = "11i", var key: String = "old-password", var wps: String = "0", var channel: String, var auto: String = "0", var width: String, var power: String = "100")
    class Rule(val path: String, val ssid: String, val name: String, val mac: String)
    class Filter(var on: Boolean = false, var allow: Boolean = false, val rules: MutableList<Rule> = mutableListOf())
    class Write(val verb: String, val query: Map<String, String>, val form: Map<String, String>)

    var password = "right-pass"
    var fails = 0
    var lockLeft = 0
    var logins = 0
    var held = false
    var forgetful = false
    var refuseWrite = 0
    var restarted = false
    /** How long each answer takes. The real router is slow. */
    @Volatile var delayMs = 0L
    /** Every page asked for, oldest first. */
    val asked: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf<String>())
    val forbidden = mutableSetOf<String>()
    val writes = mutableListOf<Write>()
    val wifiFilter = Filter()
    val cableFilter = Filter()
    var qosOn = true
    val policers = mutableListOf<Pair<String, String>>()
    val speedRules = mutableListOf<List<String>>() // path, policer, source, destination
    var firewall = "1" to "1"
    var led = "0"
    var upnp = "0"
    var dns = ""
    var rangeEnd = "192.168.1.65"
    val alg = linkedMapOf("FTPEnable" to "1", "TFTPEnable" to "1", "H323Enable" to "1", "PptpEnable" to "1", "L2TPForward" to "1", "IPSecForward" to "1", "SipEnable" to "1", "RTSPEnable" to "1", "RTCPEnable" to "1", "RTCPPort" to "5003")
    val dos = linkedMapOf("SynFloodEn" to "1", "IcmpEchoReplyEn" to "0", "IcmpRedirectEn" to "0", "LandEn" to "1", "SmurfEn" to "1", "WinnukeEn" to "1", "PingSweepEn" to "0")
    val forwards = mutableListOf<List<String>>() // path, on, ip, name, protocol, inner, outer
    var dmz: Triple<String, String, String>? = null
    var ddns: MutableMap<String, String>? = null
    var hoursOn = "0"
    var hours = listOf<Triple<String, String, String>>()
    var sitesOn = "0"
    val sites = mutableListOf<Pair<String, String>>()
    val siteDevices = mutableListOf<Pair<String, String>>()
    val wlans = linkedMapOf(
        "1" to Wlan("Home", channel = "11", width = "1"), "3" to Wlan("WE_Hotspot", beacon = "Basic", channel = "11", width = "1"),
        "5" to Wlan("Home 5G", channel = "60", width = "3"), "7" to Wlan("WE_Hotspot", beacon = "Basic", channel = "60", width = "3"),
    )

    private var sid = ""
    private var n = 0
    private var received = 0L
    private val tokens = mutableMapOf<String, String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }
        createContext("/") { x -> runCatching { serve(x) }.onFailure { it.printStackTrace() }; x.close() }
        start()
    }
    val port get() = server.address.port

    fun kickOut() { sid = "" }
    override fun close() = server.stop(0)

    var now = 1_000_000_000L
    fun client() = HuaweiRouter(RouterHttp("127.0.0.1", httpPort = port, httpsPort = closedPort()), clock = { now }, confirmTries = 2, confirmWaitMs = 1)
    fun http() = RouterHttp("127.0.0.1", httpPort = port, httpsPort = closedPort())

    private fun closedPort() = java.net.ServerSocket(0).use { it.localPort }
    private fun row(ctor: String, vararg a: Any) = "new $ctor(${a.joinToString(",") { "\"$it\"" }}),"
    private fun parse(s: String?) = s.orEmpty().split('&').filter { it.isNotEmpty() }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
    private fun HttpExchange.answer(text: String, status: Int = 200) = text.toByteArray().let { sendResponseHeaders(status, if (it.isEmpty()) -1 else it.size.toLong()); responseBody.write(it) }

    private fun serve(x: HttpExchange) {
        val path = x.requestURI.path.drop(1)
        Thread.sleep(delayMs)
        asked += path.substringAfterLast('/')
        val form = parse(x.requestBody.readBytes().decodeToString())
        val query = parse(x.requestURI.rawQuery)
        when (path) {
            "" -> return x.answer("<script>function GetRandCnt(){} var ProductName = 'DN8245V-56'; var LockLeftTime = '$lockLeft'; var errloginlockNum = '3'; var LoginTimes = '$fails';</script>")
            "asp/GetRandCount.asp" -> return x.answer("\uFEFFfeedface")
            "login.cgi" -> {
                logins++
                if (held) return x.answer("")
                if (form["PassWord"] == Base64.getEncoder().encodeToString(password.toByteArray()) && form["x.X_HW_Token"] == "feedface") {
                    sid = "s${++n}"
                    x.responseHeaders.add("Set-Cookie", "Cookie=sid=$sid:Language:english:id=1;path=/")
                } else if (++fails >= 3) lockLeft = 60
                return x.answer("ok")
            }
        }
        if (sid.isEmpty() || "sid=$sid:" !in x.requestHeaders.getFirst("Cookie").orEmpty()) return x.answer("<script>var pageName = '/'; top.location.replace(pageName);</script>", 403)
        if (path == "logout.cgi") { sid = ""; return x.answer("ok") }
        if (path.endsWith(".cgi")) return change(x, path.substringAfterLast('/').removeSuffix(".cgi"), query, form)
        if (forbidden.any { path.endsWith(it) }) return x.answer("", 403)
        val token = (++n).toString(16).padStart(32, '0')
        tokens[path] = token
        val body = content(path.substringAfterLast('/'), form, token) ?: return x.answer("", 404)
        x.answer(body + "<input type=\"hidden\" id=\"hwonttoken\" value=\"$token\">".takeIf { !path.endsWith("GetRandToken.asp") && !path.endsWith("WlanChannel.asp") }.orEmpty())
    }

    private fun change(x: HttpExchange, verb: String, q: Map<String, String>, f: Map<String, String>) {
        writes += Write(verb, q, f)
        val page = q.getValue("RequestFile")
        if (f["x.X_HW_Token"] != tokens.remove(page) || writes.size == refuseWrite) return x.answer("", 403)
        if (!forgetful) apply(verb, q, f)
        x.answer("ok")
    }

    private fun apply(verb: String, q: Map<String, String>, f: Map<String, String>) {
        val x = q["x"].orEmpty()
        if (verb == "del") {
            wifiFilter.rules.removeAll { it.path in f }; cableFilter.rules.removeAll { it.path in f }
            speedRules.removeAll { it[0] in f }; forwards.removeAll { it[0] in f }
            sites.removeAll { it.first in f }; siteDevices.removeAll { it.first in f }
            return
        }
        when {
            x.endsWith("ResetBoard") -> { restarted = true; sid = "" }
            x.endsWith(".WLANMacFilter") -> wifiFilter.rules += Rule("wifi.${++n}", f.getValue("x.SSIDName"), f.getValue("x.DeviceName"), f.getValue("x.SourceMACAddress"))
            x.endsWith(".MacFilter") -> cableFilter.rules += Rule("lan.${++n}", "", f.getValue("x.DeviceAlias"), f.getValue("x.SourceMACAddress"))
            x.endsWith("Templates.1.UrlFilter") -> sites += "$x.${++n}" to f.getValue("x.UrlAddress")
            x.endsWith("ParentalCtrl.MAC") -> siteDevices += "$x.${++n}" to f.getValue("x.MACAddress")
            x.endsWith("Templates.1") -> sitesOn = f.getValue("x.UrlFilterRight")
            x.endsWith("Classification") -> speedRules += listOf("qos.${++n}", f.getValue("x.ClassPolicer"), f.getValue("x.SourceMACAddress"), f.getValue("x.DestMACAddress"))
            x.endsWith("MainUPnP") -> upnp = f.getValue("x.Enable")
            x.endsWith("Deviceinfo") -> led = f.getValue("x.X_HW_LedSwitch")
            x.endsWith(".Firewall") -> firewall = f.getValue("x.Enable") to f.getValue("x.AdvancedLevel").substringAfterLast('.')
            x.endsWith("X_HW_ALG") -> for (k in alg.keys) f.entries.firstOrNull { it.key.equals("x.$k", true) }?.let { alg[k] = it.value }
            x.endsWith("Dosfilter") -> for (k in dos.keys) f["x.$k"]?.let { dos[k] = it }
            x.endsWith("X_HW_DMZ") -> dmz = Triple(x, f.getValue("x.DMZEnable"), f.getValue("x.DMZHostIPAddress"))
            "DDNSConfiguration" in x -> ddns = (ddns.orEmpty() + f + ("path" to if (verb == "add") "$x.1" else x)).toMutableMap()
            x.endsWith("WLANShutDownCtrl") -> hoursOn = f.getValue("x.Enable")
        }
        f["x.WlanMacFilterRight"]?.let { wifiFilter.on = it == "1" }
        f["x.MacFilterRight"]?.let { cableFilter.on = it == "1" }
        if ("x1.StartTime" in f) hours = (1..4).map { Triple(f.getValue("x$it.StartTime"), f.getValue("x$it.EndTime"), f.getValue("x$it.RepeatDay")) }
        if ("y.PeakRate" in f) policers += "${++n}" to f.getValue("y.PeakRate")
        if ("z.X_HW_Bandwidth" in f) qosOn = true
        f["z.X_HW_DNSList"]?.let { dns = it }
        f["z.MaxAddress"]?.let { rangeEnd = it }
        if (verb == "addcfgajax") forwards += listOf("${q["GROUP_a_x"]}.${++n}") + listOf("x.PortMappingEnabled", "x.InternalClient", "x.PortMappingDescription", "ya.Protocol", "ya.InternalPort", "ya.ExternalPort").map { f.getValue("GROUP_a_$it") }
        fun instance(k: String) = q[k]?.let { Regex("""WLANConfiguration\.(\d+)""").find(it)?.groupValues?.get(1) }
        instance("y")?.let { id ->
            val w = wlans.getValue(id)
            f["y.SSID"]?.let { w.ssid = it }; f["y.Enable"]?.let { w.on = it }; f["y.SSIDAdvertisementEnabled"]?.let { w.shown = it }; f["y.BeaconType"]?.let { w.beacon = it }
            for ((other, r) in wlans) if (other < "5" == id < "5") {
                f["y.Channel"]?.let { r.channel = it }; f["y.AutoChannelEnable"]?.let { r.auto = it }; f["y.X_HW_HT20"]?.let { r.width = it }; f["y.TransmitPower"]?.let { r.power = it }
            }
        }
        instance("k")?.let { wlans.getValue(it).key = f.getValue("k.PreSharedKey") }
        instance("z")?.let { wlans.getValue(it).wps = f.getValue("z.Enable") }
    }

    private fun content(page: String, f: Map<String, String>, token: String): String? {
        val lan = "InternetGatewayDevice.LANDevice.1"
        fun filter(x: Filter) = "var enableFilter = '${if (x.on) 1 else 0}'; var Mode = '${if (x.allow) 1 else 0}';"
        return when (page) {
            "index.asp" -> "<html><body>router home</body></html>"
            "GetRandToken.asp" -> token
            "deviceinfo.asp" -> row("stDeviceInfo", "i", "SERIAL1", "HW1", "V500R022", "DN8245V-56") + "var cpuUsed = '12%'; var memUsed = '44%'; var dev_uptime = '93600';"
            "dslinfo.asp" -> "function DSLInfo(domain,Status,UpstreamCurrRate,DownstreamCurrRate,UpstreamMaxRate,DownstreamMaxRate,UpstreamNoiseMargin,DownstreamNoiseMargin,StandardUsed,ModulationType,UpstreamAttenuation,DownstreamAttenuation){}" +
                row("DSLInfo", "d", "Up", 4999, 39999, 6000, 52000, 115, 90, "G.993.2", "VDSL2", 200, 310)
            "waninfo_tedata.asp" -> { received += 9_000_000; row("WANStats", "w", "", received / 12, "", "", "", received) }
            "GetLanUserDevInfo.asp" -> listOf(
                listOf("192.168.1.2", PHONE, "SSID5", "Online", "\\xd9\\x87\\xd8\\xa7\\xd8\\xaa\\xd9\\x81"), listOf("192.168.1.3", TV, "LAN1", "Offline", "--"), listOf("192.168.1.4", LAPTOP, "SSID1", "Online", "Old-Laptop"),
            ).joinToString("") { (ip, mac, port, status, name) -> row("USERDevice", "d", ip, mac.lowercase(), port, "", "", status, "", "", name) }
            "getassociateddeviceinfo.asp" -> row("stAssociatedDevice", "$lan.WLANConfiguration.5.AssociatedDevice.1", PHONE, 3700, "-", 866, -48) + row("stAssociatedDevice", "$lan.WLANConfiguration.1.AssociatedDevice.1", LAPTOP, 60, "-", 72, -71)
            "wlanmacfilter.asp" -> filter(wifiFilter) + wifiFilter.rules.joinToString("") { row("stMacFilter", it.path, it.ssid, it.name, it.mac) }
            "macfilter.asp" -> filter(cableFilter) + cableFilter.rules.joinToString("") { row("stMacFilter", it.path, it.mac, it.name) } + "function f(){ return new stMacFilter(\"\",\"\",\"\") }"
            "qosconfig.asp" -> "var QosBandLimitFlag = '1';" + row("QosSmartEnableInfo", "q", if (qosOn) 1 else 0, 0, 0) +
                policers.joinToString("") { (id, rate) -> row("QosSmartRateItem", "IGD.Policer.$id", rate, rate, 1) } +
                speedRules.joinToString("") { (p, id, src, dst) -> row("QosSmartItem", p, *Array(15) { "" }, id, src, dst) }
            "parentalctrlstatus_egypt.asp" -> ""
            "parentalctrlinfo.asp" -> "function TemplatesListClass(domain,Name,UrlFilterPolicy,UrlFilterRight,StartDate,EndDate){}" + row("TemplatesListClass", "$SEC.ParentalCtrl.Templates.1", "Kids", 0, sitesOn, "", "") +
                sites.joinToString("") { row("UrlFilterUrlAddress", it.first, it.second) } + siteDevices.joinToString("") { row("ChildListClass", it.first, it.second, "x", 1) }
            "WlanBasic.asp" -> "function stWlan(domain,name,enable,ssid,wlHide,DeviceNum,BeaconType,\n BasicEncryptionModes) {} function stPreSharedKey(domain, psk, kpp) {} function stWpsPin(domain, X_HW_ConfigMethod, Enable) {}" +
                wlans.entries.joinToString("") { (i, w) -> "$lan.WLANConfiguration.$i".let { d -> row("stWlan", d, "ath0", w.on, w.ssid, w.shown, 32, w.beacon, "None") + row("stPreSharedKey", "$d.PreSharedKey.1", w.key, "") + row("stWpsPin", "$d.WPS", "PushButton", w.wps) } }
            "wlan_list.asp" -> "function stIspWlan(domain, SSID_IDX) {} function stWlanEnable(domain,enable) {}" + row("stIspWlan", "i.1", 3) + row("stIspWlan", "i.2", 7) + row("stWlanEnable", lan, 1)
            "wlanadvance_com_api.asp" -> "function stWlanWifi(domain,X_HW_Standard,Channel,TransmitPower,RegulatoryDomain,AutoChannelEnable,X_HW_HT20) {}" +
                wlans.entries.joinToString("") { (i, w) -> row("stWlanWifi", "$lan.WLANConfiguration.$i", "11ac", w.channel, w.power, "EG", w.auto, w.width) }
            "WlanAdvance.asp" -> ""
            "WlanChannel.asp" -> if (f["freq"] == "5G") "36,40,44,48,52,56,60,64\n" else (1..13).joinToString(",") + "\n"
            "WlanSchedule.asp" -> "function stDuration(domain, StartTime, EndTime, RepeatDay) {} var wlanSchecuelEnable = $hoursOn; " + hours.mapIndexed { i, (a, b, d) -> row("stDuration", "$lan.X_HW_WLANShutDownCtrl.Duration.${i + 1}", a, b, d) }.joinToString("")
            "dhcp2.asp" -> "function dhcpmainst(domain,enable,startip,endip,leasetime,MainDNS,DNSServers) {} function stipaddr(domain,enable,ipaddr,subnetmask) {}" +
                row("dhcpmainst", "$lan.LANHostConfigManagement", 1, "192.168.1.2", rangeEnd, 86400, dns, "") + row("stipaddr", "$lan.IPInterface.1", 1, "192.168.1.1", "255.255.255.0")
            "getwanlist.asp" -> row("WanPPP", *Array(44) { mapOf(0 to WAN, 12 to "Connected", 13 to "IP_Routed", 16 to "1", 27 to "TR069_INTERNET", 29 to "0", 32 to "1")[it] ?: "" })
            "portmapping_dtedata.asp" -> "function stPortMap(domain,ProtMapEnabled,RemoteHost,RemoteHostRange,OperateRule,InClient,Description,ExternalIP) {} function stPortMappingPortList(domain,Protocol,InternalPort,ExternalPort,ExternalSrcPort) {}" +
                forwards.joinToString("") { r -> row("stPortMap", r[0], r[1], "", "", "", r[2], r[3], "") + row("stPortMappingPortList", "${r[0]}.X_HW_Portlist.1", r[4], r[5], r[6], "") }
            "dmz_dtedata.asp" -> dmz?.let { row("stDMZInfo", it.first, it.second, it.third) }.orEmpty()
            "ddns_tedata.asp" -> "function stDdns(domain,Enable,Provider,Username,Port,DomainName,HostName) {}" + ddns?.let { d -> row("stDdns", d["path"]!!, *listOf("DDNSCfgEnabled", "DDNSProvider", "DDNSUsername", "ServicePort", "DDNSDomainName", "DDNSHostName").map { d["x.$it"]!! }.toTypedArray()) }.orEmpty()
            "e8cdevicemanormal.asp" -> "set.cgi?x=InternetGatewayDevice.X_HW_DEBUG.SMP.DM.ResetBoard&RequestFile=html/ssmp/devmanage/e8cdevicemanormal.asp"
            "upnp.asp" -> "var enblMainUpnp = '$upnp';"
            "ledcfg.asp" -> "var EnableLedSwitch = '$led';"
            "firewalllevel.asp" -> "var CfgModeWord ='DTEDATA2WIFI'; var Tr181FltsecEnable = '${firewall.first}'; var AdvancedLevelValue = 'InternetGatewayDevice\\x2eX\\x5fHW\\x5fSecurity\\x2eFirewall\\x2eLevel\\x2e${firewall.second}';"
            "alg.asp" -> "function stAlg(domain,${alg.keys.joinToString(",")}) {}" + row("stAlg", "alg", *alg.values.toTypedArray())
            "Dos.asp" -> "function stDos(domain,${dos.keys.joinToString(",")}) {}" + row("stDos", "dos", *dos.values.toTypedArray())
            else -> null
        }
    }

    companion object {
        const val PHONE = "AA:BB:CC:DD:EE:01"
        const val TV = "AA:BB:CC:DD:EE:02"
        const val LAPTOP = "AA:BB:CC:DD:EE:03"
        const val WAN = "InternetGatewayDevice.WANDevice.2.WANConnectionDevice.1.WANPPPConnection.1"
        const val SEC = "InternetGatewayDevice.X_HW_Security"
    }
}
