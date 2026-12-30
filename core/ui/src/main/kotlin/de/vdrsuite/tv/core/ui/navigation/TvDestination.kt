package de.vdrsuite.tv.core.ui.navigation

/**
 * Top-level Android TV destinations mirroring VDR-Suite Samsung / VIDAA navigation.
 */
enum class TvDestination(val label: String) {
    HOME("Home"),
    LIVE("Live-TV"),
    EPG("EPG"),
    RECORDINGS("Aufnahmen"),
    TIMERS("Timer"),
    SETTINGS("Einstellungen"),
}
