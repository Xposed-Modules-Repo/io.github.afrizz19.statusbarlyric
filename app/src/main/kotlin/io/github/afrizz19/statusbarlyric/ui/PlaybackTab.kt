package io.github.afrizz19.statusbarlyric.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.afrizz19.statusbarlyric.api.ProviderIds
import io.github.afrizz19.statusbarlyric.api.ProviderOrder
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import kotlin.math.roundToInt

@Composable
fun PlaybackTab(
    style: LyricPrefs.Style,
    onChange: (LyricPrefs.Style) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupHeading("Timing")
        SettingsGroup {
            val offsetLabel = "${if (style.syncOffsetMs > 0) "+" else ""}${style.syncOffsetMs} ms" +
                when {
                    style.syncOffsetMs > 0 -> " (lines show earlier)"
                    style.syncOffsetMs < 0 -> " (lines show later)"
                    else -> ""
                }
            SliderHeader(
                title = "Sync offset",
                valueLabel = offsetLabel,
                canReset = style.syncOffsetMs != LyricPrefs.DEF_SYNC_OFFSET,
                onReset = { onChange(style.copy(syncOffsetMs = LyricPrefs.DEF_SYNC_OFFSET)) },
            )
            Slider(
                value = style.syncOffsetMs.toFloat(),
                onValueChange = {
                    val snapped = ((it / 50f).roundToInt() * 50)
                        .coerceIn(LyricPrefs.SYNC_OFFSET_MIN, LyricPrefs.SYNC_OFFSET_MAX)
                    onChange(style.copy(syncOffsetMs = snapped))
                },
                valueRange = LyricPrefs.SYNC_OFFSET_MIN.toFloat()..LyricPrefs.SYNC_OFFSET_MAX.toFloat(),
                steps = 59,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Drag right if the lyric arrives late. Bluetooth headphones usually need " +
                    "+150 to +300 ms.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        GroupHeading("Lyrics sources")
        SettingsGroup {
            val current = ProviderOrder.resolve(style.providerOrder, ProviderIds.ALL)
            val options = listOf(
                "lrcmux, BetterLyrics, then LRCLIB" to
                    listOf(ProviderIds.LRCMUX, ProviderIds.BETTERLYRICS, ProviderIds.LRCLIB),
                "BetterLyrics, lrcmux, then LRCLIB" to
                    listOf(ProviderIds.BETTERLYRICS, ProviderIds.LRCMUX, ProviderIds.LRCLIB),
                "LRCLIB, lrcmux, then BetterLyrics" to
                    listOf(ProviderIds.LRCLIB, ProviderIds.LRCMUX, ProviderIds.BETTERLYRICS),
                "lrcmux only" to listOf(ProviderIds.LRCMUX),
                "BetterLyrics only" to listOf(ProviderIds.BETTERLYRICS),
                "LRCLIB only" to listOf(ProviderIds.LRCLIB),
            )

            Text(
                text = "Lyrics come from public third-party services: lrcmux (api.lrcmux.dev), " +
                    "BetterLyrics (api.betterlyrics.org) and LRCLIB (lrclib.net). In karaoke mode, " +
                    "if a source only has line timing, the next one is checked for word timings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Column(modifier = Modifier.selectableGroup()) {
                for ((label, ids) in options) {
                    val isSelected = current == ids
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(
                                selected = isSelected,
                                onClick = {
                                    onChange(style.copy(providerOrder = ids.joinToString(",")))
                                },
                                role = Role.RadioButton,
                            )
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = isSelected, onClick = null)
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        }

        GroupHeading("Media & lock screen")
        SettingsGroup {
            SwitchRow(
                title = "Ignore browsers & video apps",
                subtitle = "Skips web browsers, short-form video apps, and video playback so only " +
                    "music players trigger lyrics. Turn off to allow web players too.",
                checked = style.ignoreVideoApps,
                onCheckedChange = { onChange(style.copy(ignoreVideoApps = it)) },
            )
            OutlinedTextField(
                value = style.blockedPackagesRaw,
                onValueChange = { onChange(style.copy(blockedPackagesRaw = it)) },
                label = { Text("Blocked package names (optional)") },
                placeholder = { Text("com.example.video, org.example.radio") },
                supportingText = {
                    Text("Comma-separated Android package IDs to skip even when playing audio.")
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            SettingsDivider()

            SwitchRow(
                title = "Disable on lock screen",
                subtitle = "Keep the regular status bar clock visible while the device is locked.",
                checked = style.hideOnLockScreen,
                onCheckedChange = { onChange(style.copy(hideOnLockScreen = it)) },
            )
        }

        GroupHeading("Experimental")
        SettingsGroup {
            SwitchRow(
                title = "Show lyrics on Always-on display",
                subtitle = "Shows the current line on the AOD screen while music plays. Needs " +
                    "Always-on display turned on in system settings, and a ROM where System UI " +
                    "draws the AOD (AOSP, Pixel and most custom ROMs). Samsung, MIUI/HyperOS and " +
                    "ColorOS draw AOD in their own app and are not supported. Line by line only, " +
                    "and may use a little more battery.",
                checked = style.aodEnabled,
                onCheckedChange = { onChange(style.copy(aodEnabled = it)) },
            )
            if (style.aodEnabled) {
                SettingsDivider()
                SliderHeader(
                    title = "AOD lyric position",
                    valueLabel = "${style.aodPositionPercent}% from the top of the screen",
                    canReset = style.aodPositionPercent != LyricPrefs.DEF_AOD_POSITION_PERCENT,
                    onReset = {
                        onChange(style.copy(aodPositionPercent = LyricPrefs.DEF_AOD_POSITION_PERCENT))
                    },
                )
                Slider(
                    value = style.aodPositionPercent.toFloat(),
                    onValueChange = {
                        onChange(style.copy(aodPositionPercent = LyricPrefs.clampAodPositionPercent(it.roundToInt())))
                    },
                    valueRange = LyricPrefs.AOD_POSITION_PERCENT_MIN.toFloat()..
                        LyricPrefs.AOD_POSITION_PERCENT_MAX.toFloat(),
                    steps = LyricPrefs.AOD_POSITION_PERCENT_MAX - LyricPrefs.AOD_POSITION_PERCENT_MIN - 1,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Turn the screen off while music plays to check. If nothing appears, " +
                        "your ROM likely draws AOD outside System UI; the LSPosed log says which.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsDivider()

            SwitchRow(
                title = "Show lyrics in fullscreen landscape",
                subtitle = "When a fullscreen app such as a game hides the status bar in landscape, " +
                    "shows the current line in the top-left corner on a dark box. Taps pass " +
                    "through to the app. It may appear in your screenshots and screen recordings.",
                checked = style.landscapeOverlay,
                onCheckedChange = { onChange(style.copy(landscapeOverlay = it)) },
            )
            if (style.landscapeOverlay) {
                SettingsDivider()
                SwitchRow(
                    title = "Word by word in landscape",
                    subtitle = "Each word appears in the box as it is sung. Works on songs with " +
                        "word-synced lyrics; other songs show the whole line. Independent of the " +
                        "status bar's lyric mode.",
                    checked = style.landscapeWord,
                    onCheckedChange = { onChange(style.copy(landscapeWord = it)) },
                )
            }
        }
    }
}
