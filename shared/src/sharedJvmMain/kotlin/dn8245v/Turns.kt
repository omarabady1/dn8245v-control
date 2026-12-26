package dn8245v

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import java.util.PriorityQueue

/** Who goes first when several things want the router. */
enum class Turn { Change, Screen, Live, Quiet }

/**
 * Lets one piece of work through at a time, because the router can't take parallel requests. When work is waiting, the
 * most urgent [Turn] goes next, and equal ones go in the order they came.
 */
class Turns {
    private class Waiter(val turn: Turn, val number: Long) { val go = CompletableDeferred<Unit>() }

    private val waiting = PriorityQueue<Waiter>(compareBy({ it.turn }, { it.number }))
    private var count = 0L
    private var busy = false

    suspend fun <T> take(turn: Turn, work: suspend () -> T): T {
        val me = synchronized(waiting) {
            Waiter(turn, count++).also { if (busy) waiting += it else { busy = true; it.go.complete(Unit) } }
        }
        try {
            me.go.await()
        } catch (e: CancellationException) {
            // Not in the queue any more means the turn was already handed over, so it has to be passed on.
            if (!synchronized(waiting) { waiting.remove(me) }) next()
            throw e
        }
        try {
            return work()
        } finally {
            next()
        }
    }

    private fun next() = synchronized(waiting) {
        val first = waiting.poll()
        if (first == null) busy = false else first.go.complete(Unit)
    }
}
