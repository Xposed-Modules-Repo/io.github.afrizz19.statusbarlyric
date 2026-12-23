package io.github.afrizz19.statusbarlyric.api

/**
 * A source of synced lyrics. Implementations block, so call them off the main thread, and
 * must never throw: a network or parse problem is [FetchOutcome.Failed], a definitive
 * "no lyrics for this track" is [FetchOutcome.Empty].
 */
interface LyricsProvider {
    /** Stable id, used in logs. */
    val id: String

    fun fetch(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
    ): FetchOutcome
}

object ProviderIds {
    const val LRCMUX = "lrcmux"
    const val BETTERLYRICS = "betterlyrics"
    const val LRCLIB = "lrclib"
}
