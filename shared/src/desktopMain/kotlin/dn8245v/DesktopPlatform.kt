package dn8245v

import com.sun.jna.platform.win32.Crypt32Util
import dn8245v.router.RouterHttp
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.util.Base64
import java.util.Properties

class DesktopPlatform(private val file: File = defaultFile()) : Platform {
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val settings = Properties().apply { if (file.exists()) runCatching { file.reader().use { load(it) } } }
    private var pages: RouterPages? = null

    @Synchronized override fun load(key: String): String? = settings.getProperty(key)

    @Synchronized override fun save(key: String, value: String?) {
        if (value == null) settings.remove(key) else settings.setProperty(key, value)
        file.parentFile.mkdirs()
        file.writer().use { settings.store(it, null) }
    }

    /** Windows encrypts this for the signed-in Windows account. Elsewhere the password is never saved. */
    override fun loadSecret(): String? = if (!windows) null else load(SECRET)?.let {
        runCatching { Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(it)).decodeToString() }.getOrNull()
    }

    override fun saveSecret(value: String?) {
        if (windows || value == null) save(SECRET, value?.let { Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(it.toByteArray())) })
    }

    @Synchronized override fun openRouterPages(http: RouterHttp) {
        pages?.close()
        val next = RouterPages(http).also { pages = it }
        Desktop.getDesktop().browse(URI(next.entrance))
    }

    private companion object {
        const val SECRET = "password"
        fun defaultFile() = File(System.getenv("APPDATA") ?: "${System.getProperty("user.home")}/.config", "RouterControl/settings.properties")
    }
}
