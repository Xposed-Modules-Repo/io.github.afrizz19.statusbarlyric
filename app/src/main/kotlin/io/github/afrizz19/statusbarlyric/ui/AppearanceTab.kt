package io.github.afrizz19.statusbarlyric.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import kotlin.math.roundToInt

@Composable
fun AppearanceTab(
    style: LyricPrefs.Style,
    onChange: (LyricPrefs.Style) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupHeading("Colour & karaoke")
        SettingsGroup {
            Text(
                text = "Lyric colour",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(
                onClick = { onChange(style.copy(textColor = LyricPrefs.FOLLOW_CLOCK)) },
                enabled = style.textColor != LyricPrefs.FOLLOW_CLOCK,
            ) {
                Text(
                    if (style.textColor == LyricPrefs.FOLLOW_CLOCK) {
                        "Following the clock colour"
                    } else {
                        "Follow the clock colour"
                    },
                )
            }
            ColorPickerSection(style.textColor, sentinel = LyricPrefs.FOLLOW_CLOCK) {
                onChange(style.copy(textColor = it))
            }
            Text(
                text = "Applies within a second. No restart needed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SettingsDivider()

            val wordMode = style.mode == LyricPrefs.MODE_WORD
            SwitchRow(
                title = "Per-word (karaoke)",
                subtitle = "Each word lights up as it is sung when word timings are available. " +
                    "Tracks with line timing only show as a plain line.",
                checked = wordMode,
                onCheckedChange = {
                    onChange(style.copy(mode = if (it) LyricPrefs.MODE_WORD else LyricPrefs.MODE_LINE))
                },
            )

            if (wordMode) {
                Text(
                    text = "Not-yet-sung colour",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(
                    onClick = { onChange(style.copy(wordDimColor = LyricPrefs.DERIVE_DIM)) },
                    enabled = style.wordDimColor != LyricPrefs.DERIVE_DIM,
                ) {
                    Text(
                        if (style.wordDimColor == LyricPrefs.DERIVE_DIM) {
                            "Fading the lyric colour"
                        } else {
                            "Fade the lyric colour instead"
                        },
                    )
                }

                if (style.wordDimColor == LyricPrefs.DERIVE_DIM) {
                    DpSliderRow("Dim amount", style.wordDimAlpha, 0.1f, 0.9f, 15) {
                        onChange(style.copy(wordDimAlpha = it))
                    }
                } else {
                    ColorPickerSection(style.wordDimColor, sentinel = LyricPrefs.DERIVE_DIM) {
                        onChange(style.copy(wordDimColor = it))
                    }
                }

                SettingsDivider()

                SwitchRow(
                    title = "Smooth sweep",
                    subtitle = "Animates between updates instead of stepping 10x a second. " +
                        "Smoother, but redraws the status bar every frame while a word is sung.",
                    checked = style.wordSmooth,
                    onCheckedChange = { onChange(style.copy(wordSmooth = it)) },
                )
            }
        }

        GroupHeading("Layout")
        SettingsGroup {
            val clampedPercent = LyricPrefs.clampMaxWidthPercent(style.maxWidthPercent)
            SliderHeader(
                title = "Max width",
                valueLabel = "$clampedPercent% of screen width",
                canReset = clampedPercent != LyricPrefs.DEF_MAX_WIDTH_PERCENT,
                onReset = { onChange(style.copy(maxWidthPercent = LyricPrefs.DEF_MAX_WIDTH_PERCENT)) },
            )
            Slider(
                value = clampedPercent.toFloat(),
                onValueChange = {
                    val snapped = ((it / 2f).roundToInt() * 2)
                        .coerceIn(LyricPrefs.MAX_WIDTH_PERCENT_MIN, LyricPrefs.MAX_WIDTH_PERCENT_MAX)
                    onChange(style.copy(maxWidthPercent = snapped))
                },
                valueRange = LyricPrefs.MAX_WIDTH_PERCENT_MIN.toFloat()..LyricPrefs.MAX_WIDTH_PERCENT_MAX.toFloat(),
                steps = ((LyricPrefs.MAX_WIDTH_PERCENT_MAX - LyricPrefs.MAX_WIDTH_PERCENT_MIN) / 2) - 1,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Lower this if a Dynamic Island or punch-hole camera covers the lyrics.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SettingsDivider()

            SwitchRow(
                title = "Marquee long lines",
                subtitle = "Scroll overflowing lines horizontally instead of wrapping onto two rows.",
                checked = style.marquee,
                onCheckedChange = { onChange(style.copy(marquee = it)) },
            )
        }

        GroupHeading("Text effects")
        SettingsGroup {
            SwitchRow(
                title = "Shadow",
                subtitle = "Adds a drop shadow behind the lyric text for busy wallpapers.",
                checked = style.shadowOn,
                onCheckedChange = { onChange(style.copy(shadowOn = it)) },
            )
            if (style.shadowOn) {
                ColorPickerSection(style.shadowColor, alphaAware = true) {
                    onChange(style.copy(shadowColor = it))
                }
                DpSliderRow("Blur", style.shadowRadiusDp, 0f, 8f, 15) {
                    onChange(style.copy(shadowRadiusDp = it))
                }
                DpSliderRow("Offset X", style.shadowDxDp, -4f, 4f, 15) {
                    onChange(style.copy(shadowDxDp = it))
                }
                DpSliderRow("Offset Y", style.shadowDyDp, -4f, 4f, 15) {
                    onChange(style.copy(shadowDyDp = it))
                }
            }

            SettingsDivider()

            SwitchRow(
                title = "Outline",
                subtitle = "Draws a stroke around each glyph.",
                checked = style.outlineOn,
                onCheckedChange = { onChange(style.copy(outlineOn = it)) },
            )
            if (style.outlineOn) {
                ColorPickerSection(style.outlineColor) {
                    onChange(style.copy(outlineColor = it))
                }
                DpSliderRow("Thickness", style.outlineWidthDp, 0.25f, 3f, 10) {
                    onChange(style.copy(outlineWidthDp = it))
                }
                Text(
                    text = "A thick outline on small text can close up the letters.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
