package dn8245v

import dn8245v.router.RouterHttp
import javax.net.SocketFactory

/** What the app needs from Android or Windows. */
interface Platform {
    /** Small settings that are not secret. */
    fun load(key: String): String?
    fun save(key: String, value: String?)

    /** Kept encrypted by the system. Null when nothing is saved or it can't be read any more. */
    fun loadSecret(): String?
    fun saveSecret(value: String?)

    /** Sockets that use the home network, even when it has no internet and the phone prefers mobile data. */
    fun sockets(): SocketFactory = SocketFactory.getDefault()

    /** Shows the router's own pages, already signed in. */
    fun openRouterPages(http: RouterHttp)
}
