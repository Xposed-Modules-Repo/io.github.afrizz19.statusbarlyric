package io.github.afrizz19.statusbarlyric.xposed

import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import io.github.afrizz19.statusbarlyric.api.FetchOutcome
import io.github.afrizz19.statusbarlyric.api.LyricsRepository
import io.github.afrizz19.statusbarlyric.api.LyricsResult
import io.github.afrizz19.statusbarlyric.api.SyncLevel
import io.github.afrizz19.statusbarlyric.media.MediaSessionReader
import io.github.afrizz19.statusbarlyric.media.TrackInfo
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import io.github.afrizz19.statusbarlyric.sync.ActiveLine
import io.github.afrizz19.statusbarlyric.sync.LyricSyncEngine
import io.github.afrizz19.statusbarlyric.sync.WordProgressResolver
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Drives the lyric view(s) from inside the SystemUI process:
 *
 *   poll media session -> on track change fetch lyrics -> resolve active line -> render
 *
 * The tick runs on SystemUI's main thread (view updates must), and network work is
 * handed to a single background thread.
 */
object LyricController {

    private const val TAG = "StatusBarLyric16"

    /**
     * How often the active line is re-evaluated. Kept short because the whole error
     * budget of a line change is one tick — the position itself is extrapolated, so
     * ticking faster costs nothing but a comparison.
     */
    private const val TICK_MS = 100L

    /** How often the media session is actually polled (a binder call, so not every tick). */
    private const val POLL_MS = 500L

    private const val LYRICS_CACHE_SIZE = 10
    private const val RETRY_COOLDOWN_MS = 15_000L
    private const val MAX_FETCH_RETRIES = 2

    /** Line lyrics are already on screen during a word retry, so it can wait for slow providers. */
    private const val WORD_RETRY_WAIT_MS = 12_000L
    private const val MOTION_LAYOUT_CLASS = "androidx.constraintlayout.motion.widget.MotionLayout"
    private const val COMPOSE_VIEW_CLASS = "androidx.compose.ui.platform.ComposeView"

    private val main = Handler(Looper.getMainLooper())
    // Small daemon pool so skipping tracks starts fetching immediately instead of
    // queueing behind an abandoned slow HTTP request.
    private val io = ThreadPoolExecutor(
        4,
        4,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(),
    ) { r -> Thread(r, "lyric-fetch").apply { isDaemon = true } }.apply {
        allowCoreThreadTimeOut(true)
    }

    private val repo = LyricsRepository()
    private var reader: MediaSessionReader? = null
    private var keyguardManager: KeyguardManager? = null

    /**
     * SystemUI has several views with id `clock` (status bar, QS header, ...). We inject
     * into each one and drive them all, because only the currently visible status bar
     * will actually be on screen — driving just one is a coin flip.
     */
    private class Slot(lyric: LyricView, clock: TextView) {
        val lyric = WeakReference(lyric)
        val clock = WeakReference(clock)
        val parent = WeakReference(clock.parent as? ViewGroup)
        val motionLayout = isMotionLayoutParent(clock.parent as? ViewGroup)
        var originalIndex = (clock.parent as? ViewGroup)?.indexOfChild(clock) ?: -1
        var removedClock: TextView? = null
        var composeClock: WeakReference<View>? = null
        var hiddenView: WeakReference<View>? = null
        var lastClockColor: Int? = runCatching { clock.currentTextColor }.getOrNull()
        var lastQsExpanded = false
        /** True only while this controller actually hid/detached the clock. */
        var hiddenByUs = false

        fun alive() = lyric.get() != null
        fun currentClock(): TextView? = removedClock ?: clock.get()

        fun targetView(): View? {
            if (motionLayout) return currentClock()
            val container = parent.get()
            if (hiddenByUs) {
                val prev = hiddenView?.get()
                if (prev != null && (container == null || prev.parent === container)) {
                    return prev
                }
            }
            val textClock = currentClock() ?: return null
            val sibling = if (!textClock.isVisible) resolveComposeSibling() else null
            return when (
                SlotPolicy.resolveClockTarget(
                    motionLayout = false,
                    textClockVisible = textClock.isVisible,
                    hasComposeSibling = sibling != null,
                )
            ) {
                SlotPolicy.ClockTarget.COMPOSE_SIBLING -> sibling
                SlotPolicy.ClockTarget.TEXT_CLOCK -> textClock
            }
        }

        private fun resolveComposeSibling(): View? {
            val container = parent.get() ?: return null
            val cached = composeClock?.get()
            if (cached != null && cached.parent === container) return cached
            val found = findComposeClockSibling(container)
            composeClock = found?.let { WeakReference(it) }
            return found
        }
    }

    private val slots = mutableListOf<Slot>()
    private val motionHeaders = mutableListOf<WeakReference<ViewGroup>>()

    private val lyricsCache = object : LinkedHashMap<String, LyricSyncEngine>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricSyncEngine>): Boolean =
            size > LYRICS_CACHE_SIZE
    }

    private var currentTrackKey: String? = null
    private var engine: LyricSyncEngine? = null
    /** Guards against a slow fetch for an old track overwriting a newer one. */
    private var fetchToken = 0
    private var shownText: String? = null

    private var failedTrackKey: String? = null
    private var failedAtMs = 0L
    private var failedAttempts = 0
    private var fetchInFlight = false
    private val wordSyncRetry = WordSyncRetry()
    private var lastPreferWordSync: Boolean? = null
    private var lastAodEnabled: Boolean? = null
    private var lastLandscapeOverlay: Boolean? = null

    private var running = false

    /** Last cached track, so the tick can re-evaluate the line without polling the session. */
    private var cachedTrack: TrackInfo? = null
    private var lastPollMs = 0L

    private var getProgressMethod: Method? = null
    private var getProgressClass: Class<*>? = null

    fun observeQsHeader(parent: ViewGroup) {
        motionHeaders.removeAll { it.get() == null }
        if (motionHeaders.none { it.get() === parent }) {
            motionHeaders.add(WeakReference(parent))
        }
    }

    fun start(context: Context, lyricView: LyricView, clock: TextView) {
        slots.removeAll { !it.alive() }
        if (slots.none { it.lyric.get() === lyricView }) {
            slots.add(Slot(lyricView, clock))
        }
        if (reader == null) reader = MediaSessionReader(context)
        AodLyricOverlay.init(context)
        LandscapeLyricOverlay.init(context)
        if (keyguardManager == null) {
            keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        }

        // A freshly injected view starts hidden; re-apply whatever we're showing.
        shownText?.let { applyToSlots(it) }

        if (running) return
        running = true
        main.post(tick)
        HookLog.log("$TAG: controller started (${slots.size} slot(s))")
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                update()
            } catch (t: Throwable) {
                HookLog.log("$TAG: tick failed: ${android.util.Log.getStackTraceString(t)}")
            }
            slots.removeAll { !it.alive() }
            // Stop ticking if every view was torn down (SystemUI restart) — the hook
            // will call start() again on the new views.
            if (slots.isEmpty()) {
                running = false
                HookLog.log("$TAG: controller stopped (no views)")
                return
            }
            main.postDelayed(this, TICK_MS)
        }
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        val style = applyStyle()

        val preferWordSync = wantsWordSync(style)
        if (lastPreferWordSync != null && preferWordSync != lastPreferWordSync) {
            HookLog.log("$TAG: lyrics mode changed (word=$preferWordSync), refetching")
            lyricsCache.clear()
            wordSyncRetry.clear()
            currentTrackKey = null
            engine = null
            failedTrackKey = null
            failedAtMs = 0L
            failedAttempts = 0
            fetchToken++
            fetchInFlight = false
        }
        lastPreferWordSync = preferWordSync

        if (style.aodEnabled != lastAodEnabled) {
            lastAodEnabled = style.aodEnabled
            HookLog.log("$TAG: AOD lyrics ${if (style.aodEnabled) "enabled" else "disabled"} in settings")
        }
        if (style.landscapeOverlay != lastLandscapeOverlay) {
            lastLandscapeOverlay = style.landscapeOverlay
            HookLog.log("$TAG: landscape lyrics ${if (style.landscapeOverlay) "enabled" else "disabled"} in settings")
        }
        LandscapeLyricOverlay.setEnabled(style.landscapeOverlay)

        // The status bar and the (experimental) AOD lyric share one line lookup; each
        // decides on its own whether it shows it.
        val aodActive = style.aodEnabled && AodLyricOverlay.isDozing(now)
        val statusBarAllowed = !(style.hideOnLockScreen && isLockScreenShowing())

        if (!statusBarAllowed && !aodActive) {
            // Keep cached lyrics across lock/unlock, force a fresh poll upon unlock.
            lastPollMs = 0L
            render(null)
            clearWordProgressOnSlots()
            hideExtraLyrics()
            return
        }

        // Polling the session is a binder round-trip; between polls the cached snapshot
        // extrapolates its own position, which is what actually drives the line change.
        val track = if (now - lastPollMs >= POLL_MS) {
            lastPollMs = now
            reader?.readActiveTrack(
                ignoreVideoApps = style.ignoreVideoApps,
                blockedPackagesRaw = style.blockedPackagesRaw,
            ).also { cachedTrack = it }
        } else {
            cachedTrack
        }

        if (track == null) {
            clearTrack()
            render(null)
            hideExtraLyrics()
            return
        }

        if (!track.isPlaying) {
            // Keep cached lyrics across pauses and brief buffering so resume is instant.
            render(null)
            clearWordProgressOnSlots()
            hideExtraLyrics()
            return
        }

        // Refetch on track change (unless already cached).
        if (track.trackKey != currentTrackKey) {
            onTrackChanged(track)
        } else if (engine == null && shouldRetryFetch(track.trackKey, now)) {
            startFetch(track)
        } else if (engine != null && !fetchInFlight && wordSyncRetry.shouldRetry(track.trackKey, now)) {
            wordSyncRetry.onAttempt()
            startFetch(track, wordRetry = true)
        }

        val currentEngine = engine ?: run {
            hideExtraLyrics()
            return
        }
        val pos = track.estimatedPositionMs(now) + style.syncOffsetMs
        val active = currentEngine.activeLineAt(pos)
        val text = active?.text?.takeIf { it.isNotBlank() }
        if (statusBarAllowed) {
            render(text)
            syncSlotStates(text)
            pushWordProgress(style, active, pos, track.speed)
        } else {
            render(null)
            clearWordProgressOnSlots()
        }
        AodLyricOverlay.update(AodPolicy.aodText(style.aodEnabled, aodActive, text), style, now)
        LandscapeLyricOverlay.update(
            line = text,
            words = active?.words,
            positionMs = pos,
            style = style,
            isLocked = ::isLockScreenShowing,
        )
    }

    /**
     * Whether to ask providers for word timings: for the status bar's word mode, and for the
     * landscape box's word-by-word reveal.
     */
    private fun wantsWordSync(style: LyricPrefs.Style): Boolean =
        style.mode == LyricPrefs.MODE_WORD || (style.landscapeOverlay && style.landscapeWord)

    /** Hides the AOD and landscape lyrics, which live outside the status bar slots. */
    private fun hideExtraLyrics() {
        AodLyricOverlay.hide()
        LandscapeLyricOverlay.hide()
    }

    private fun isLockScreenShowing(): Boolean =
        runCatching { keyguardManager?.isKeyguardLocked == true }.getOrDefault(false)

    private fun clearWordProgressOnSlots() {
        for (slot in slots) slot.lyric.get()?.clearWordProgress()
    }

    /**
     * Pushes the karaoke sweep to the views. Called **after** [render] so it never touches
     * the [shownText] dedup and never retriggers the line-swap fade.
     *
     * No-ops in line mode, and for a track whose provider had no word data — that line then
     * keeps drawing exactly as it does in line mode, which is the chosen fallback.
     */
    private fun pushWordProgress(
        style: LyricPrefs.Style,
        active: ActiveLine?,
        pos: Long,
        playbackSpeed: Float,
    ) {
        val words = active?.words
        if (style.mode != LyricPrefs.MODE_WORD || words.isNullOrEmpty()) {
            clearWordProgressOnSlots()
            return
        }

        val offset = WordProgressResolver.charOffsetAt(words, pos)
        for (slot in slots) {
            val lyric = slot.lyric.get() ?: continue
            val sung = resolveSlotColor(slot, style) ?: continue
            lyric.setWordProgress(
                offset = offset,
                forText = active.text,
                sungColor = sung,
                unsungColor = LyricPrefs.dimColorFor(style, sung),
                smooth = style.wordSmooth,
                words = words,
                positionMs = pos,
                playbackSpeed = playbackSpeed,
            )
        }
    }

    private fun onTrackChanged(track: TrackInfo) {
        currentTrackKey = track.trackKey
        failedTrackKey = null
        failedAtMs = 0L
        failedAttempts = 0
        wordSyncRetry.onTrackStarted(SystemClock.elapsedRealtime())

        val cached = lyricsCache[track.trackKey]
        if (cached != null) {
            fetchToken++
            fetchInFlight = false
            engine = cached
            render(null)
            return
        }

        engine = null
        render(null)
        startFetch(track)
    }

    private fun shouldRetryFetch(trackKey: String, nowElapsed: Long): Boolean {
        if (fetchInFlight) return false
        if (failedTrackKey != trackKey) return false
        if (failedAttempts >= MAX_FETCH_RETRIES) return false
        return (nowElapsed - failedAtMs) >= RETRY_COOLDOWN_MS
    }

    /**
     * @param wordRetry line lyrics are already showing and only word timings are wanted: any
     *        other answer leaves the current lyrics alone.
     */
    private fun startFetch(track: TrackInfo, wordRetry: Boolean = false) {
        val token = ++fetchToken
        fetchInFlight = true
        val trackKey = track.trackKey
        val artist = track.artist
        val title = track.title
        val album = track.album
        val durationMs = track.durationMs
        val style = HookPrefs.style(SystemClock.uptimeMillis())
        val preferWordSync = wantsWordSync(style)
        val shownLines = if (wordRetry) engine?.lines else null

        io.execute {
            val outcome = if (wordRetry) {
                repo.fetchLyricsOutcome(
                    artist = artist,
                    title = title,
                    album = album,
                    durationMs = durationMs,
                    preferWordSync = preferWordSync,
                    wordUpgradeWaitMs = WORD_RETRY_WAIT_MS,
                    shownLines = shownLines,
                )
            } else {
                repo.fetchLyricsOutcome(
                    artist = artist,
                    title = title,
                    album = album,
                    durationMs = durationMs,
                    preferWordSync = preferWordSync,
                    onLineLyrics = { early -> main.post { showEarly(token, early) } },
                )
            }
            main.post {
                // A newer track was selected while this fetch was in flight — drop it.
                if (token != fetchToken) return@post
                fetchInFlight = false

                if (wordRetry && (outcome as? FetchOutcome.Found)?.result?.level != SyncLevel.WORD) {
                    val pending = outcome !is FetchOutcome.Found || outcome.wordSyncPending
                    wordSyncRetry.onResult(trackKey, pending, SystemClock.elapsedRealtime())
                    HookLog.log("$TAG: still no word timings for $artist - $title (pending=$pending)")
                    return@post
                }

                when (outcome) {
                    is FetchOutcome.Found -> {
                        val result = outcome.result
                        val loaded = LyricSyncEngine(result.lines)
                        lyricsCache[trackKey] = loaded
                        engine = loaded
                        failedTrackKey = null
                        failedAttempts = 0
                        wordSyncRetry.onResult(trackKey, outcome.wordSyncPending, SystemClock.elapsedRealtime())
                        wordSyncRetry.retainOnly(lyricsCache.keys)
                        HookLog.log(
                            "$TAG: loaded ${result.lines.size} lines for $artist - $title " +
                                "(level=${result.level} provider=${result.provider ?: "?"} " +
                                "source=${result.source ?: "?"} wordPending=${outcome.wordSyncPending})"
                        )
                    }
                    FetchOutcome.Empty -> {
                        val emptyEngine = LyricSyncEngine(emptyList())
                        lyricsCache[trackKey] = emptyEngine
                        engine = emptyEngine
                        failedTrackKey = null
                        failedAttempts = 0
                        HookLog.log("$TAG: no lyrics for $artist - $title")
                    }
                    FetchOutcome.Failed -> {
                        failedTrackKey = trackKey
                        failedAtMs = SystemClock.elapsedRealtime()
                        failedAttempts++
                        HookLog.log("$TAG: fetch failed for $artist - $title (attempt $failedAttempts)")
                    }
                }
            }
        }
    }

    /** Shows line lyrics while [token]'s fetch still looks for word timings. Its result is what gets cached. */
    private fun showEarly(token: Int, early: LyricsResult) {
        if (token != fetchToken) return
        engine = LyricSyncEngine(early.lines)
        HookLog.log("$TAG: showing ${early.lines.size} lines from ${early.provider} while looking for word timings")
    }

    private fun clearTrack() {
        currentTrackKey = null
        engine = null
        cachedTrack = null
        failedTrackKey = null
        failedAtMs = 0L
        failedAttempts = 0
        fetchInFlight = false
        fetchToken++
    }

    /**
     * Pushes the configured style to every view. Done on the tick rather than once at
     * injection so a change in the config app shows up without restarting SystemUI —
     * and so "follow clock" keeps tracking the clock across light/dark status bars.
     *
     * @return the style, which also carries the sync offset used by [update].
     */
    private fun applyStyle(): LyricPrefs.Style {
        val style = HookPrefs.style(SystemClock.uptimeMillis())
        for (slot in slots) {
            val lyric = slot.lyric.get() ?: continue
            val color = resolveSlotColor(slot, style) ?: continue
            lyric.applyStyle(style, color)
        }
        return style
    }

    private fun resolveSlotColor(slot: Slot, style: LyricPrefs.Style): Int? {
        if (style.textColor != LyricPrefs.FOLLOW_CLOCK) return style.textColor
        val clockColor = slot.currentClock()?.currentTextColor
        if (clockColor != null) {
            slot.lastClockColor = clockColor
            return clockColor
        }
        return slot.lastClockColor
    }

    /** Shows [text] in place of the clock, or restores the clock when null. */
    private fun render(text: String?) {
        if (text == shownText) return
        val first = shownText == null && text != null
        shownText = text
        applyToSlots(text)
        if (first) HookLog.log("$TAG: rendering to ${slots.size} slot(s)")
    }

    private fun applyToSlots(text: String?) {
        val expanded = isQsExpanded()
        for (slot in slots) {
            applyToSlot(slot, text, expanded)
        }
    }

    private fun syncSlotStates(text: String?) {
        if (text == null) return
        val expanded = isQsExpanded()
        for (slot in slots) {
            val parentVisible = isViewShown(slot.parent.get())
            val clockVisible = slot.targetView()?.isVisible == true
            if (
                SlotPolicy.shouldSyncSlot(
                    text = text,
                    motionLayout = slot.motionLayout,
                    parentVisible = parentVisible,
                    qsExpanded = expanded,
                    lastQsExpanded = slot.lastQsExpanded,
                    hiddenByUs = slot.hiddenByUs,
                    clockVisible = clockVisible,
                )
            ) {
                applyToSlot(slot, text, expanded)
            }
        }
    }

    private fun applyToSlot(slot: Slot, text: String?, expanded: Boolean) {
        val lyric = slot.lyric.get() ?: return
        val clock = slot.currentClock()
        val target = slot.targetView()
        val parentVisible = isViewShown(slot.parent.get())
        slot.lastQsExpanded = expanded

        val clockVisible = target?.isVisible == true
        when (
            SlotPolicy.resolveSlotAction(
                text = text,
                motionLayout = slot.motionLayout,
                parentVisible = parentVisible,
                qsExpanded = expanded,
                hiddenByUs = slot.hiddenByUs,
                clockVisible = clockVisible,
            )
        ) {
            SlotPolicy.SlotAction.RESTORE_CLOCK -> {
                if (text != null && slot.motionLayout && expanded) {
                    // Keep the header clock visible immediately when Quick Settings expands.
                    restoreClock(slot)
                }
                lyric.hideLyric { restoreClock(slot) }
                return
            }
            SlotPolicy.SlotAction.HIDE_LYRIC_ONLY -> {
                // SystemUI itself keeps this clock GONE (or the MotionLayout QS header is
                // collapsed/INVISIBLE). Leave the clock untouched and keep our lyric hidden.
                lyric.hideLyric {}
                return
            }
            SlotPolicy.SlotAction.SHOW_LYRIC -> {
                if (slot.motionLayout) {
                    slot.hiddenByUs = true
                    clock?.let { slot.lastClockColor = it.currentTextColor }
                    detachClock(slot)
                } else if (target != null) {
                    slot.hiddenByUs = true
                    slot.hiddenView = WeakReference(target)
                    target.visibility = View.GONE
                }
                // The view owns the transition (fade + slide) and the 1-row/2-row choice.
                lyric.setLyric(text!!)
            }
        }
    }

    private fun detachClock(slot: Slot) {
        val clock = slot.currentClock() ?: return
        val parent = slot.parent.get() ?: return
        if (clock.parent === parent) {
            val idx = parent.indexOfChild(clock)
            if (idx >= 0) slot.originalIndex = idx
            parent.removeView(clock)
            slot.removedClock = clock
        }
    }

    private fun restoreClock(slot: Slot) {
        if (!slot.hiddenByUs) return
        slot.hiddenByUs = false
        if (slot.motionLayout) {
            val clock = slot.currentClock() ?: return
            val parent = slot.parent.get()
            if (parent != null && clock.parent == null) {
                val insertAt = slot.originalIndex.coerceIn(0, parent.childCount)
                parent.addView(clock, insertAt)
            }
            slot.removedClock = null
            clock.alpha = 1f
            clock.visibility = View.VISIBLE
        } else {
            val target = slot.hiddenView?.get() ?: slot.currentClock()
            slot.hiddenView = null
            target?.visibility = View.VISIBLE
        }
    }

    private fun isQsExpanded(): Boolean {
        motionHeaders.removeAll { it.get() == null }
        val headerExpanded = motionHeaders.any { ref ->
            val parent = ref.get() ?: return@any false
            isMotionHeaderExpanded(parent)
        }
        if (headerExpanded) return true
        return slots.any { slot ->
            if (!slot.motionLayout) return@any false
            val parent = slot.parent.get() ?: return@any false
            isMotionHeaderExpanded(parent)
        }
    }

    private fun isMotionHeaderExpanded(parent: ViewGroup): Boolean {
        if (!isViewShown(parent)) return false
        val progress = readMotionProgress(parent)
        return SlotPolicy.isMotionHeaderExpanded(
            parentShown = true,
            parentAlpha = parent.alpha,
            motionProgress = progress,
        )
    }

    private fun isViewShown(view: View?): Boolean =
        view != null && view.isShown && view.alpha > SlotPolicy.ALPHA_VISIBLE_THRESHOLD

    private fun readMotionProgress(parent: ViewGroup): Float? {
        if (getProgressClass !== parent.javaClass) {
            getProgressClass = parent.javaClass
            getProgressMethod = runCatching { parent.javaClass.getMethod("getProgress") }.getOrNull()
        }
        val method = getProgressMethod ?: return null
        return runCatching { method.invoke(parent) as? Float }.getOrNull()
    }

    internal fun findComposeClockSibling(parent: ViewGroup): View? {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (hasClassName(child, COMPOSE_VIEW_CLASS)) return child
        }
        return null
    }

    internal fun isMotionLayoutParent(view: ViewGroup?): Boolean =
        hasClassName(view, MOTION_LAYOUT_CLASS)

    private fun hasClassName(view: View?, className: String): Boolean {
        var cls: Class<*>? = view?.javaClass
        while (cls != null) {
            if (cls.name == className) return true
            cls = cls.superclass
        }
        return false
    }
}
