package org.lsposed.corepatch

/** A process-wide owner can retain one commit and its result across UI recreation. */
internal class BlacklistSaveState {
    data class Operation(
        val id: Long,
        val selection: Set<String>,
        val result: Boolean? = null,
    )

    private var nextId = 0L
    private var operation: Operation? = null

    @Synchronized
    fun begin(selection: Set<String>): Operation? {
        if (operation != null) return null
        return Operation(++nextId, selection.toSet()).also { operation = it }.defensiveCopy()
    }

    @Synchronized
    fun snapshot(): Operation? = operation?.defensiveCopy()

    @Synchronized
    fun complete(id: Long, result: Boolean): Boolean {
        val current = operation ?: return false
        if (current.id != id || current.result != null) return false
        operation = current.copy(result = result)
        return true
    }

    @Synchronized
    fun consume(id: Long): Boolean? {
        val current = operation ?: return null
        if (current.id != id || current.result == null) return null
        operation = null
        return current.result
    }

    private fun Operation.defensiveCopy(): Operation = copy(selection = selection.toSet())
}
