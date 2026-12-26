package dn8245v

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dn8245v.router.HuaweiRouter

/** Something read from the router. The last answer stays on screen while a newer one is on its way. */
class Loaded<T : Any>(val read: (HuaweiRouter) -> T) {
    var value by mutableStateOf<T?>(null); private set
    /** When [value] was read, in the clock of [System.currentTimeMillis]. */
    var readAt by mutableStateOf<Long?>(null); private set
    /** A person is waiting for a new answer. */
    var loading by mutableStateOf(false)
    /** Why the last try failed. */
    var problem by mutableStateOf<String?>(null)
    private var monotonic = 0L

    fun isYoungerThan(ms: Long) = value != null && System.nanoTime() - monotonic < ms * 1_000_000

    fun store(new: T) {
        value = new
        readAt = System.currentTimeMillis()
        monotonic = System.nanoTime()
        problem = null
    }

    fun clear() {
        value = null
        readAt = null
        loading = false
        problem = null
    }
}
