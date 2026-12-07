package com.xaepudin.midtrack.domain

/** How Midtrack calculates the jump destination inside a song. */
enum class JumpMode(val key: String) {
    ABSOLUTE("absolute"),
    RELATIVE("relative"),
    RANDOM("random");

    fun next(): JumpMode = when (this) {
        ABSOLUTE -> RELATIVE
        RELATIVE -> RANDOM
        RANDOM -> ABSOLUTE
    }

    companion object {
        fun fromKey(raw: String?): JumpMode = when (raw) {
            ABSOLUTE.key -> ABSOLUTE
            RANDOM.key -> RANDOM
            else -> RELATIVE
        }

        fun fromKeyOrNull(raw: String?): JumpMode? = when (raw) {
            ABSOLUTE.key -> ABSOLUTE
            RELATIVE.key -> RELATIVE
            RANDOM.key -> RANDOM
            else -> null
        }
    }
}

/** Which media player apps Midtrack is allowed to seek in. */
enum class ScopeMode(val key: String) {
    ALL("all"),
    SELECTED("selected"),
    EXCLUDED("excluded");

    companion object {
        fun fromKey(raw: String?): ScopeMode = when (raw) {
            SELECTED.key -> SELECTED
            EXCLUDED.key -> EXCLUDED
            else -> ALL
        }
    }
}

/** App visual theme preference. */
enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(raw: String?): ThemeMode = when (raw) {
            LIGHT.key -> LIGHT
            DARK.key -> DARK
            else -> SYSTEM
        }
    }
}

/**
 * In-memory diagnostic event describing a jump, a manual restart, or why a
 * track change was skipped. Never persisted to disk or backups.
 */
data class JumpEvent(
    val timestampMs: Long,
    val pkg: String,
    val appLabel: String,
    val trackTitle: String,
    val targetMs: Long? = null,
    val skipReason: String? = null,
    val isManual: Boolean = false,
    val isRestart: Boolean = false,
) {
    val wasSkipped: Boolean get() = skipReason != null && targetMs == null
}
