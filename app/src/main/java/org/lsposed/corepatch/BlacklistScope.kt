package org.lsposed.corepatch

/** A deny scope is sticky only for the current synchronous call tree. */
internal object BlacklistScope {
    private val blocked = ThreadLocal<Boolean>()

    val isBlocked: Boolean get() = blocked.get() == true

    fun <T> run(excluded: Boolean, action: () -> T): T {
        val previous = blocked.get()
        blocked.set(previous == true || excluded)
        try {
            return action()
        } finally {
            if (previous == null) blocked.remove() else blocked.set(previous)
        }
    }
}
