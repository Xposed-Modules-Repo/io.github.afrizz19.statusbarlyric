package io.github.afrizz19.statusbarlyric.api

import android.util.Log

/**
 * Fetches synced lyrics from the configured [providers], trying them in the user's order
 * until one has lyrics. lrcmux and BetterLyrics both provide word-level (karaoke) timing
 * when they have it.
 */
class LyricsRepository(
    private val providers: List<LyricsProvider> = listOf(LrcMuxApiClient(), BetterLyricsApiClient()),
) {

    /**
     * @param durationMs track length in milliseconds, 0 if unknown. Improves matching.
     * @param providerOrder comma-separated provider ids, see [ProviderOrder.resolve].
     * @return the result, or null on any failure (network, non-200, empty, parse).
     */
    fun fetchLyrics(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
        providerOrder: String? = null,
        preferWordSync: Boolean = false,
    ): LyricsResult? =
        (fetchLyricsOutcome(artist, title, album, durationMs, providerOrder, preferWordSync) as? FetchOutcome.Found)?.result

    /**
     * Fetches lyrics and applies [TranslationFilter]. The outcome keeps the difference
     * between "every provider confirmed there are none" ([FetchOutcome.Empty]) and "at
     * least one provider could not answer" ([FetchOutcome.Failed]), so a track is only
     * cached as lyric-less when nothing could have had it.
     *
     * When [preferWordSync] is true and a provider only returns line-level lyrics, the
     * repository keeps that result as a fallback and asks later providers for word timings.
     */
    fun fetchLyricsOutcome(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
        providerOrder: String? = null,
        preferWordSync: Boolean = false,
    ): FetchOutcome {
        val byId = providers.associateBy { it.id }
        val order = ProviderOrder.resolve(providerOrder, providers.map { it.id })

        var anyFailed = false
        var lineFallback: LyricsResult? = null
        for (provider in order.mapNotNull { byId[it] }) {
            // A provider that breaks its no-throw contract must not take the others down with it.
            val outcome = try {
                provider.fetch(artist, title, album, durationMs)
            } catch (t: Throwable) {
                Log.w(TAG, "${provider.id} threw for $artist - $title", t)
                FetchOutcome.Failed
            }
            when (outcome) {
                is FetchOutcome.Found -> {
                    val result = outcome.result
                    // Applied here rather than in a provider: a bilingual result is a
                    // property of the lyric, not of where it came from.
                    val stripped = TranslationFilter.strip(result.lines)
                    val filtered = if (stripped.size == result.lines.size) result else result.copy(lines = stripped)
                    if (filtered.lines.isNotEmpty()) {
                        val tagged = filtered.copy(provider = provider.id)
                        val hasWordSync = tagged.level == SyncLevel.WORD && tagged.lines.any { it.words != null }
                        if (!preferWordSync || hasWordSync) {
                            return FetchOutcome.Found(tagged)
                        }
                        if (lineFallback == null) {
                            lineFallback = tagged
                            Log.i(TAG, "${provider.id} only had line lyrics for $artist - $title, checking next provider for word timings")
                        }
                    }
                }
                FetchOutcome.Empty -> Unit
                FetchOutcome.Failed -> {
                    anyFailed = true
                    Log.i(TAG, "${provider.id} failed for $artist - $title, trying the next provider")
                }
            }
        }
        if (lineFallback != null) return FetchOutcome.Found(lineFallback)
        return if (anyFailed) FetchOutcome.Failed else FetchOutcome.Empty
    }

    private companion object {
        const val TAG = "LyricsRepository"
    }
}
