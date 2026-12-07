package com.xaepudin.midtrack.domain

/**
 * Which apps Midtrack is allowed to seek in:
 * - [ScopeMode.ALL]      — every app that plays media
 * - [ScopeMode.SELECTED] — allowlist: only packages in [selected]
 * - [ScopeMode.EXCLUDED] — blocklist: every package except those in [excluded]
 */
object AppScope {

    fun allows(
        mode: ScopeMode,
        selected: Set<String>,
        excluded: Set<String>,
        pkg: String?,
    ): Boolean {
        if (pkg.isNullOrEmpty()) return false
        return when (mode) {
            ScopeMode.ALL -> true
            ScopeMode.SELECTED -> pkg in selected
            ScopeMode.EXCLUDED -> pkg !in excluded
        }
    }
}
