package dn8245v

import dn8245v.FakeRouter.Companion.LAPTOP
import dn8245v.FakeRouter.Companion.PHONE
import dn8245v.FakeRouter.Companion.TV
import dn8245v.router.*
import kotlin.test.*

class HuaweiRouterTest {
    private val fake = FakeRouter()
    private val router = fake.client()
    private val right = Credentials("admin", "right-pass")

    @AfterTest fun stop() = fake.close()
    private fun problem(block: () -> Unit) = assertFailsWith<RouterException> { block() }.problem

    @Test fun `reading everything changes nothing`() {
        router.login(right)
        assertEquals("DN8245V-56", router.info().model)
        assertEquals(93600, router.info().uptimeSeconds)
        assertEquals(39999, router.line().downKbps)
        assertEquals(9.0, router.line().snrDownDb)
        assertTrue(router.traffic().received > router.traffic().sent)
        val (phone, tv, laptop) = router.devices()
        assertEquals("هاتف", phone.hostname)
        assertEquals(Link.Wifi5 to -48, phone.link to phone.signalDbm)
        assertEquals(Link.Cable to false, tv.link to tv.online)
        assertEquals(Link.Wifi24, laptop.link)
        router.wifi(); router.lan(); router.forwards(); router.dmz(); router.ddns(); router.toggles(); router.siteBlocking(); router.wifiOffHours()
        router.logout()
        assertEquals(0, fake.writes.size)
    }

    @Test fun `a wrong password is tried once and a lock is reported`() {
        assertEquals(Problem.WrongPassword, problem { router.login(Credentials("admin", "nope")) })
        assertEquals(1, fake.logins)
        fake.lockLeft = 60
        assertEquals(Problem.Locked, problem { router.login(right) })
        assertEquals(1, fake.logins)
    }

    @Test fun `a lost session signs in again once`() {
        router.login(right)
        fake.now += 60_000
        fake.kickOut()
        router.info()
        assertEquals(2, fake.logins)
    }

    @Test fun `steps aside for two minutes when someone else takes the session`() {
        router.login(right)
        fake.kickOut()
        repeat(12) { assertEquals(Problem.Busy, problem { router.info() }); fake.now += 9_000 }
        assertEquals(1, fake.logins)
        fake.now += 20_000
        router.info()
        assertEquals(2, fake.logins)
    }

    @Test fun `a password changed elsewhere never locks the router`() {
        router.login(right)
        fake.now += 60_000
        fake.password = "changed"
        fake.kickOut()
        repeat(4) { problem { router.info() } }
        assertEquals(2 to 0, fake.logins to fake.lockLeft)
    }

    @Test fun `a page closed to this account is not taken for a lost session`() {
        fake.forbidden += "ledcfg.asp"
        router.login(right)
        assertTrue(router.toggles().none { it.id == "led" })
        assertTrue(router.toggles().any { it.id == "upnp" })
        assertEquals(1, fake.logins)
    }

    @Test fun `blocks and unblocks on Wi-Fi and cable`() {
        router.login(right)
        router.setBlocked(PHONE, true, "هاتف")
        assertEquals(listOf("SSID-1", "SSID-5"), fake.wifiFilter.rules.map { it.ssid })
        assertTrue(fake.wifiFilter.on && router.devices().first { it.mac == PHONE }.blocked)
        router.setBlocked(TV, true, "tv")
        assertEquals(TV, fake.cableFilter.rules.single().mac)
        router.setBlocked(PHONE, false)
        assertFalse(router.devices().first { it.mac == PHONE }.blocked)
    }

    @Test fun `never turns on a filter that would cut other devices off`() {
        router.login(right)
        fake.wifiFilter.allow = true
        assertEquals(Problem.Refused, problem { router.setBlocked(PHONE, true) })
        fake.wifiFilter.allow = false
        fake.wifiFilter.rules += FakeRouter.Rule("wifi.9", "SSID-1", "old", LAPTOP)
        assertEquals(Problem.Refused, problem { router.setBlocked(PHONE, true) })
        assertEquals(0, fake.writes.size)
    }

    @Test fun `a block that fails halfway is taken back`() {
        router.login(right)
        fake.refuseWrite = 2
        assertEquals(Problem.Refused, problem { router.setBlocked(PHONE, true) })
        assertTrue(fake.wifiFilter.rules.isEmpty() && !fake.wifiFilter.on)
    }

    @Test fun `sets, changes and removes speed limits`() {
        router.login(right)
        router.setSpeedLimit(PHONE, 5.0, 1.0)
        router.setSpeedLimit(LAPTOP, 5.0, null)
        assertEquals(2, fake.policers.count { it.second == "5000000" }, "devices must not share one rate")
        assertEquals(5.0 to 1.0, router.devices().first { it.mac == PHONE }.let { it.downLimitMbps to it.upLimitMbps })
        router.setSpeedLimit(PHONE, 0.0, null)
        assertEquals(listOf(LAPTOP), fake.speedRules.map { it[3] })
    }

    @Test fun `a failed limit puts the old one back`() {
        router.login(right)
        router.setSpeedLimit(PHONE, 5.0, null)
        fake.refuseWrite = fake.writes.size + 3 // old one removed, new rate made, new rule refused
        assertEquals(Problem.Refused, problem { router.setSpeedLimit(PHONE, 9.0, null) })
        assertEquals(5.0, router.devices().first { it.mac == PHONE }.downLimitMbps)
    }

    @Test fun `changes Wi-Fi and hides the company's hotspots`() {
        router.login(right)
        assertEquals(listOf("1", "5"), router.wifi().map { it.id })
        router.setWifi("5", WifiChange(ssid = "بيت & co", password = "a+b c&d=1", hidden = true, channel = 0, width = "40"))
        val w = router.wifi().last()
        assertEquals(listOf("بيت & co", "a+b c&d=1", true, 0, "40"), listOf(w.ssid, w.password, w.hidden, w.channel, w.width))
        assertEquals("Home", router.wifi().first().ssid)
        val before = fake.writes.size
        assertEquals(Problem.Invalid, problem { router.setWifi("5", WifiChange(password = "short")) })
        assertEquals(Problem.Invalid, problem { router.setWifi("5", WifiChange(channel = 13)) })
        assertEquals(before, fake.writes.size)
    }

    @Test fun `says so when the router drops a change`() {
        router.login(right)
        fake.forgetful = true
        assertEquals(Problem.Refused, problem { router.setWifi("1", WifiChange(ssid = "New")) })
        assertEquals(Problem.Refused, problem { router.setToggle("upnp", "1") })
        assertEquals(Problem.Refused, problem { router.addBlockedSite("example.com") })
    }

    @Test fun `sets DNS and address range`() {
        router.login(right)
        router.setLan(router.lan().copy(dns = listOf("1.1.1.1", "8.8.8.8"), rangeEnd = "192.168.1.200"))
        assertEquals("1.1.1.1,8.8.8.8" to "192.168.1.200", fake.dns to fake.rangeEnd)
        assertEquals(Problem.Invalid, problem { router.setLan(router.lan().copy(rangeEnd = "10.0.0.9")) })
        assertEquals(Problem.Invalid, problem { router.setLan(router.lan().copy(dns = listOf("1.1.1"))) })
        router.setLan(router.lan().copy(dns = emptyList()))
        assertEquals("", fake.dns)
    }

    @Test fun `port rules, DMZ and dynamic DNS`() {
        router.login(right)
        val rule = PortForward("", "Game", true, "TCP/UDP", 3000, 3010, "192.168.1.4", 3000)
        router.addForward(rule)
        assertEquals(rule, router.forwards().single().copy(id = ""))
        assertEquals(Problem.Invalid, problem { router.addForward(rule.copy(protocol = "TCP", externalStart = 3005, externalEnd = 3005)) })
        router.removeForward(router.forwards().single().id)
        assertTrue(router.forwards().isEmpty())
        router.setDmz(Dmz(true, "192.168.1.4")); assertEquals(Dmz(true, "192.168.1.4"), router.dmz())
        assertEquals(Problem.Invalid, problem { router.setDmz(Dmz(true, "192.168.1.1")) })
        router.setDmz(Dmz(false, "")); assertFalse(router.dmz().enabled)
        val d = Ddns(true, "no-ip", "home.ddns.net", "me")
        router.setDdns(d, "secret"); assertEquals(d, router.ddns())
        router.setDdns(d.copy(enabled = false), ""); assertFalse(router.ddns().enabled)
    }

    @Test fun `every switch turns and leaves its neighbours alone`() {
        router.login(right)
        val before = router.toggles().associate { it.id to it.value }
        assertEquals(17, before.size)
        for ((id, value) in before) {
            val next = if (id == "firewall") "high" else if (value == "1") "0" else "1"
            router.setToggle(id, next)
            assertEquals(before + (id to next), router.toggles().associate { it.id to it.value })
            router.setToggle(id, value)
        }
        assertEquals("5003", fake.alg["RTCPPort"])
    }

    @Test fun `Wi-Fi off hours`() {
        router.login(right)
        val h = WifiOffHours(true, 23 * 60 + 30, 6 * 60, setOf(1, 5, 7))
        router.setWifiOffHours(h); assertEquals(h, router.wifiOffHours())
        router.setWifiOffHours(h.copy(enabled = false)); assertFalse(router.wifiOffHours().enabled)
        router.setWifiOffHours(h); assertEquals(h, router.wifiOffHours())
    }

    @Test fun `blocks websites for chosen devices`() {
        router.login(right)
        router.addBlockedSite("https://www.TikTok.com/foo"); router.setSitesBlockedFor(PHONE, true, "phone")
        assertEquals(SiteBlocking(true, listOf("tiktok.com"), listOf(PHONE)), router.siteBlocking())
        router.setSitesBlockedFor(PHONE, false); router.removeBlockedSite("tiktok.com")
        assertEquals(SiteBlocking(true, emptyList(), emptyList()), router.siteBlocking())
        assertEquals(Problem.Invalid, problem { router.addBlockedSite("not a site") })
    }

    @Test fun `restarts`() {
        router.login(right)
        router.restart()
        assertTrue(fake.restarted)
    }

    @Test fun `every change carries a fresh token`() {
        router.login(right)
        router.setBlocked(PHONE, true); router.setSpeedLimit(PHONE, 2.0, 2.0)
        val tokens = fake.writes.map { it.form["x.X_HW_Token"] }
        assertEquals(tokens.size, tokens.toSet().size)
    }
}
