package dn8245v.router

enum class Problem { Unreachable, WrongPassword, Locked, Busy, SignedOut, Unsupported, Refused, Invalid, IdentityChanged }

/** Every failure the screens can show. [message] is written for the person using the app. */
class RouterException(val problem: Problem, override val message: String, val status: Int = 0) : Exception(message)

data class Credentials(val username: String, val password: String)

data class RouterInfo(
    val model: String, val serial: String, val hardware: String, val firmware: String,
    val cpuPercent: Int?, val memoryPercent: Int?, val uptimeSeconds: Long?,
)

enum class Link(val label: String) { Wifi24("2.4 GHz"), Wifi5("5 GHz"), Cable("Cable"), Unknown("Unknown") }

data class Device(
    val mac: String, val ip: String, val hostname: String, val online: Boolean, val blocked: Boolean, val link: Link,
    val signalDbm: Int? = null, val linkMbps: Int? = null, val connectedSeconds: Long? = null,
    val downLimitMbps: Double? = null, val upLimitMbps: Double? = null,
)

data class LineStats(
    val up: Boolean, val downKbps: Int?, val upKbps: Int?, val maxDownKbps: Int?, val maxUpKbps: Int?,
    val snrDownDb: Double?, val snrUpDb: Double?, val attenuationDownDb: Double?, val attenuationUpDb: Double?,
)

/** Byte counters since the connection came up. */
data class Traffic(val received: Long, val sent: Long)

data class WifiNetwork(
    val id: String, val link: Link, val ssid: String, val enabled: Boolean, val hidden: Boolean,
    val password: String?, val security: String, val channel: Int?, val channels: List<Int>, val width: String?,
    val powerPercent: Int?, val wps: Boolean?,
)

/** Only the fields that are not null are changed. Channel 0 means automatic. */
data class WifiChange(
    val ssid: String? = null, val enabled: Boolean? = null, val hidden: Boolean? = null, val password: String? = null,
    val security: String? = null, val channel: Int? = null, val width: String? = null, val powerPercent: Int? = null, val wps: Boolean? = null,
)

data class LanSettings(
    val routerIp: String, val subnet: String, val dhcp: Boolean, val rangeStart: String, val rangeEnd: String,
    val leaseSeconds: Int?, val dns: List<String>,
)

data class PortForward(
    val id: String, val name: String, val enabled: Boolean, val protocol: String,
    val externalStart: Int, val externalEnd: Int, val internalIp: String, val internalPort: Int,
)

data class Dmz(val enabled: Boolean, val ip: String)

data class Ddns(val enabled: Boolean, val provider: String, val host: String, val username: String)

/** Minutes after midnight. [days] uses 1 for Monday to 7 for Sunday. */
data class WifiOffHours(val enabled: Boolean, val start: Int, val stop: Int, val days: Set<Int>)

data class Toggle(val id: String, val value: String, val options: List<String>)

/** One list of websites, applied to the devices in [macs]. */
data class SiteBlocking(val active: Boolean, val sites: List<String>, val macs: List<String>)
