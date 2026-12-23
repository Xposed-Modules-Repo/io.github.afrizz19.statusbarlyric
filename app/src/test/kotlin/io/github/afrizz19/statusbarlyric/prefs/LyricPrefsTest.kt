package io.github.afrizz19.statusbarlyric.prefs

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricPrefsTest {

    @Test
    fun `defaults match expected initial configuration`() {
        val style = LyricPrefs.Style.DEFAULT
        assertEquals(62, style.maxWidthPercent)
        assertFalse(style.marquee)
        assertFalse(style.hideOnLockScreen)
        assertTrue(style.ignoreVideoApps)
        assertEquals("", style.blockedPackagesRaw)
        assertEquals("lrcmux,betterlyrics,lrclib", style.providerOrder)
        assertEquals(LyricPrefs.DEF_MAX_WIDTH_PERCENT, style.maxWidthPercent)
    }

    @Test
    fun `clampMaxWidthPercent bounds out-of-range values`() {
        assertEquals(LyricPrefs.MAX_WIDTH_PERCENT_MIN, LyricPrefs.clampMaxWidthPercent(0))
        assertEquals(LyricPrefs.MAX_WIDTH_PERCENT_MIN, LyricPrefs.clampMaxWidthPercent(10))
        assertEquals(35, LyricPrefs.clampMaxWidthPercent(35))
        assertEquals(LyricPrefs.MAX_WIDTH_PERCENT_MAX, LyricPrefs.clampMaxWidthPercent(100))
    }

    @Test
    fun `maxWidthPx converts clamped percent against screen width`() {
        assertEquals(620, LyricPrefs.maxWidthPx(1000, 62))
        assertEquals(200, LyricPrefs.maxWidthPx(1000, 5))
        assertEquals(800, LyricPrefs.maxWidthPx(1000, 95))
        assertEquals(1, LyricPrefs.maxWidthPx(0, 62))
    }

    @Test
    fun `save and read round-trip maxWidthPercent, marquee, hideOnLockScreen, and media filters`() {
        val prefs = InMemorySharedPreferences()
        val custom = LyricPrefs.Style.DEFAULT.copy(
            maxWidthPercent = 34,
            marquee = true,
            hideOnLockScreen = true,
            ignoreVideoApps = false,
            blockedPackagesRaw = "com.example.video, org.example.radio",
            providerOrder = "betterlyrics",
        )
        LyricPrefs.save(prefs, custom)

        val loaded = LyricPrefs.style(prefs)
        assertEquals(34, loaded.maxWidthPercent)
        assertTrue(loaded.marquee)
        assertTrue(loaded.hideOnLockScreen)
        assertFalse(loaded.ignoreVideoApps)
        assertEquals("com.example.video, org.example.radio", loaded.blockedPackagesRaw)
        assertEquals("betterlyrics", loaded.providerOrder)
    }

    @Test
    fun `AOD lyrics are off by default and round-trip with a clamped position`() {
        assertFalse(LyricPrefs.Style.DEFAULT.aodEnabled)
        assertEquals(LyricPrefs.DEF_AOD_POSITION_PERCENT, LyricPrefs.Style.DEFAULT.aodPositionPercent)

        val prefs = InMemorySharedPreferences()
        LyricPrefs.save(prefs, LyricPrefs.Style.DEFAULT.copy(aodEnabled = true, aodPositionPercent = 40))
        val loaded = LyricPrefs.style(prefs)
        assertTrue(loaded.aodEnabled)
        assertEquals(40, loaded.aodPositionPercent)

        LyricPrefs.save(prefs, loaded.copy(aodPositionPercent = 500))
        assertEquals(LyricPrefs.AOD_POSITION_PERCENT_MAX, LyricPrefs.style(prefs).aodPositionPercent)
        LyricPrefs.save(prefs, loaded.copy(aodPositionPercent = -3))
        assertEquals(LyricPrefs.AOD_POSITION_PERCENT_MIN, LyricPrefs.style(prefs).aodPositionPercent)
    }

    @Test
    fun `landscape overlay is off by default and round-trips`() {
        assertFalse(LyricPrefs.Style.DEFAULT.landscapeOverlay)

        val prefs = InMemorySharedPreferences()
        LyricPrefs.save(prefs, LyricPrefs.Style.DEFAULT.copy(landscapeOverlay = true))
        assertTrue(LyricPrefs.style(prefs).landscapeOverlay)
    }

    @Test
    fun `landscape word-by-word is off by default and round-trips`() {
        assertFalse(LyricPrefs.Style.DEFAULT.landscapeWord)

        val prefs = InMemorySharedPreferences()
        LyricPrefs.save(prefs, LyricPrefs.Style.DEFAULT.copy(landscapeWord = true))
        assertTrue(LyricPrefs.style(prefs).landscapeWord)
    }

    @Test
    fun `parsePackageList normalizes case and splits commas, semicolons, and whitespace`() {
        assertEquals(emptySet<String>(), LyricPrefs.parsePackageList("  , ; \n "))
        assertEquals(
            setOf("com.example.one", "org.example.two", "net.example.three"),
            LyricPrefs.parsePackageList(" Com.Example.One, ;org.example.two\nnet.example.three "),
        )
    }

    @Test
    fun `reading stored out-of-range maxWidthPercent clamps cleanly`() {
        val prefs = InMemorySharedPreferences()
        prefs.edit().putInt(LyricPrefs.KEY_MAX_WIDTH_PERCENT, 999).commit()
        assertEquals(LyricPrefs.MAX_WIDTH_PERCENT_MAX, LyricPrefs.style(prefs).maxWidthPercent)

        prefs.edit().putInt(LyricPrefs.KEY_MAX_WIDTH_PERCENT, -5).commit()
        assertEquals(LyricPrefs.MAX_WIDTH_PERCENT_MIN, LyricPrefs.style(prefs).maxWidthPercent)
    }

    @Test
    fun `parseHex accepts valid formats and rejects signed or invalid input`() {
        assertEquals(0xFFFFFFFF.toInt(), LyricPrefs.parseHex("#fff"))
        assertEquals(0xFF448AFF.toInt(), LyricPrefs.parseHex("#448AFF"))
        assertEquals(0x80112233.toInt(), LyricPrefs.parseHex("#80112233"))
        assertEquals(null, LyricPrefs.parseHex("-1234567"))
        assertEquals(null, LyricPrefs.parseHex("+1234567"))
        assertEquals(null, LyricPrefs.parseHex("#12"))
        assertEquals(null, LyricPrefs.parseHex("#GGGGGG"))
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toMutableSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = REMOVED }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                for ((k, v) in pending) {
                    if (v === REMOVED) data.remove(k) else data[k] = v
                }
            }
        }

        private companion object {
            val REMOVED = Any()
        }
    }
}
