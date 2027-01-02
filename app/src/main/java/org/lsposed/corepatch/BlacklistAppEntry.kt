package org.lsposed.corepatch

import java.util.Locale

internal data class BlacklistAppEntry(
    val packageName: String,
    val label: String,
    val installed: Boolean = true,
)

internal fun sortBlacklistApps(
    entries: List<BlacklistAppEntry>,
    selectedApps: Set<String>,
): List<BlacklistAppEntry> = entries.sortedWith(
    compareBy<BlacklistAppEntry> { if (it.packageName in selectedApps) 0 else 1 }
        .thenBy { it.label.lowercase(Locale.ROOT) }
        .thenBy { it.packageName }
)

/** Filtering changes only the visible rows, never the saved or pending selection. */
internal fun filterBlacklistApps(
    entries: List<BlacklistAppEntry>,
    selectedApps: Set<String>,
    query: String,
): List<BlacklistAppEntry> {
    val normalizedQuery = query.trim()
    val matches = if (normalizedQuery.isEmpty()) entries else entries.filter { entry ->
        entry.label.contains(normalizedQuery, ignoreCase = true) ||
            entry.packageName.contains(normalizedQuery, ignoreCase = true)
    }
    return sortBlacklistApps(matches, selectedApps)
}
