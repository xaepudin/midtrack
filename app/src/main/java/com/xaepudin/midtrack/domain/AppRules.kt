package com.xaepudin.midtrack.domain

/**
 * Per-app rules codec.
 *
 * Keeps the exact v1 envelope format for seamless upgrade compatibility:
 *
 *     v1;mode=relative;pct=20;abs=60;rmin=15;rmax=60;autoNext=true;minDur=90;maxPct=80
 */
object AppRules {

    const val VERSION = "v1"

    fun encode(cfg: SeekLogic.Config): String = buildString {
        append(VERSION)
        append(";mode=").append(cfg.mode.key)
        append(";abs=").append(cfg.absoluteSeconds)
        append(";pct=").append(cfg.relativePercent)
        append(";rmin=").append(cfg.randomMin)
        append(";rmax=").append(cfg.randomMax)
        append(";autoNext=").append(cfg.seekOnAutoNext)
        append(";minDur=").append(cfg.minDurationSec)
        append(";maxPct=").append(cfg.maxTargetPercent)
    }

    /**
     * Tolerant decoder: anything missing, unparsable, or out of range falls
     * back to [fallback]. `enabled` and `guardrailsEnabled` are always owned
     * by the global master switches.
     */
    fun decode(raw: String, fallback: SeekLogic.Config): SeekLogic.Config {
        if (raw.isBlank()) return fallback
        val fields = HashMap<String, String>()
        for (part in raw.split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0) fields[part.substring(0, eq).trim()] = part.substring(eq + 1).trim()
        }
        fun bool(key: String, def: Boolean) = when (fields[key]?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> def
        }
        fun int(key: String, def: Int, lo: Int, hi: Int) =
            fields[key]?.toIntOrNull()?.coerceIn(lo, hi) ?: def

        return SeekLogic.Config(
            enabled = fallback.enabled,
            mode = JumpMode.fromKeyOrNull(fields["mode"]) ?: fallback.mode,
            absoluteSeconds = int("abs", fallback.absoluteSeconds, 0, 7200),
            relativePercent = int("pct", fallback.relativePercent, 1, 99),
            randomMin = int("rmin", fallback.randomMin, 1, 99),
            randomMax = int("rmax", fallback.randomMax, 1, 99),
            seekOnAutoNext = bool("autoNext", fallback.seekOnAutoNext),
            minDurationSec = int("minDur", fallback.minDurationSec, 0, 7200),
            maxTargetPercent = int("maxPct", fallback.maxTargetPercent, 0, 100),
            guardrailsEnabled = fallback.guardrailsEnabled,
        )
    }

    /** The rule that actually applies: the app's own, or the global default. */
    fun effective(global: SeekLogic.Config, override: SeekLogic.Config?): SeekLogic.Config =
        override ?: global
}
