package io.github.afrizz19.statusbarlyric.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import kotlin.math.roundToInt

private const val PREVIEW_TEXT = "It's a cruel summer, killing me slow"
private const val PREVIEW_SUNG_FRACTION = 0.55f

// Simulated status-bar chrome colours used only inside the live preview strip.
private val DarkBarBg = Color(0xFF191B20)
private val DarkBarFg = Color(0xFFECEEF4)
private val DarkBarMuted = Color(0xFFA8AEBC)
private val LightBarBg = Color(0xFFEAECEF)
private val LightBarFg = Color(0xFF1A1C22)
private val LightBarMuted = Color(0xFF565B66)

/**
 * Pinned status-bar preview showing the current lyric colour, shadow, outline, karaoke
 * sweep, max-width boundary, and single-pass marquee behaviour on either a dark or light
 * status bar.
 */
@Composable
fun StatusBarPreview(
    style: LyricPrefs.Style,
    modifier: Modifier = Modifier,
) {
    var darkBackdrop by remember { mutableStateOf(true) }
    var marqueeReplayKey by remember { mutableIntStateOf(0) }

    val barBg = if (darkBackdrop) DarkBarBg else LightBarBg
    val clockFg = if (darkBackdrop) DarkBarFg else LightBarFg
    val iconFg = if (darkBackdrop) DarkBarMuted else LightBarMuted

    val following = style.textColor == LyricPrefs.FOLLOW_CLOCK
    val fill = if (following) clockFg else Color(style.textColor)
    val wordMode = style.mode == LyricPrefs.MODE_WORD
    val unsung = Color(LyricPrefs.dimColorFor(style, fill.toArgb()))
    val density = LocalDensity.current.density
    val widthFraction = LyricPrefs.clampMaxWidthPercent(style.maxWidthPercent) / 100f

    val base = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        shadow = if (style.shadowOn) {
            Shadow(
                color = Color(style.shadowColor),
                offset = Offset(style.shadowDxDp * density, style.shadowDyDp * density),
                blurRadius = style.shadowRadiusDp * density,
            )
        } else {
            null
        },
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Status bar preview",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (style.marquee) {
                        FilterChip(
                            selected = false,
                            onClick = { marqueeReplayKey++ },
                            label = { Text("Replay") },
                        )
                    }
                    FilterChip(
                        selected = darkBackdrop,
                        onClick = { darkBackdrop = !darkBackdrop },
                        label = { Text(if (darkBackdrop) "Dark bar" else "Light bar") },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(barBg, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val previewMaxLines = if (style.marquee) 1 else 2
                val previewSoftWrap = !style.marquee
                val previewOverflow = if (style.marquee) TextOverflow.Clip else TextOverflow.Ellipsis

                key(style.marquee, marqueeReplayKey) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(widthFraction)
                            .clipToBounds()
                            .let {
                                // Single pass matches LyricView's actual marquee behaviour.
                                if (style.marquee) it.basicMarquee(iterations = 1) else it
                            },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (style.outlineOn && style.outlineWidthDp > 0f) {
                            Text(
                                text = PREVIEW_TEXT,
                                color = Color(style.outlineColor),
                                style = base.copy(drawStyle = Stroke(width = style.outlineWidthDp * density * 2f)),
                                maxLines = previewMaxLines,
                                softWrap = previewSoftWrap,
                                overflow = previewOverflow,
                            )
                        }
                        if (wordMode) {
                            val cut = (PREVIEW_TEXT.length * PREVIEW_SUNG_FRACTION).roundToInt()
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = fill)) {
                                        append(PREVIEW_TEXT.substring(0, cut))
                                    }
                                    withStyle(SpanStyle(color = unsung)) {
                                        append(PREVIEW_TEXT.substring(cut))
                                    }
                                },
                                style = base,
                                maxLines = previewMaxLines,
                                softWrap = previewSoftWrap,
                                overflow = previewOverflow,
                            )
                        } else {
                            Text(
                                text = PREVIEW_TEXT,
                                color = fill,
                                style = base,
                                maxLines = previewMaxLines,
                                softWrap = previewSoftWrap,
                                overflow = previewOverflow,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .width(1.dp)
                        .height(16.dp)
                        .background(iconFg.copy(alpha = 0.45f)),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "5G  84%",
                    color = iconFg,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
