package io.github.afrizz19.statusbarlyric.api

/**
 * A source of synced lyrics. Implementations block, so call them off the main thread, and
 * must never throw: a network or parse problem is [FetchOutcome.Failed], a definitive
 * "no lyrics for this track" is [FetchOutcome.Empty].
 */
interface LyricsProvider {
    /** Stable id, also the token used in the provider-order setting. */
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
}

/** Turns the stored provider-order setting into the providers to try, in order. */
object ProviderOrder {
    private val SEPARATORS = Regex("[,;\\s]+")

    /**
     * Ids from [raw] that exist in [available], in the order written, without repeats.
     * Unknown ids are dropped; if nothing valid is left, every provider is tried in its
     * default order rather than leaving the user with no lyrics at all.
     */
    fun resolve(raw: String?, available: List<String>): List<String> {
        val known = available.toSet()
        val picked = raw.orEmpty()
            .lowercase()
            .split(SEPARATORS)
            .filter { it in known }
            .distinct()
        return picked.ifEmpty { available }
    }
}
