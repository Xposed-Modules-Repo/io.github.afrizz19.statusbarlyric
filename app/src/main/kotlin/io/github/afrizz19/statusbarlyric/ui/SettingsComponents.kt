package io.github.afrizz19.statusbarlyric.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import java.util.Locale

private val SWATCH_NAMES = mapOf(
    0xFFFFFFFF.toInt() to "White",
    0xFF000000.toInt() to "Black",
    0xFFFF5252.toInt() to "Red",
    0xFFFF9800.toInt() to "Orange",
    0xFFFFEB3B.toInt() to "Yellow",
    0xFF4CAF50.toInt() to "Green",
    0xFF00E5FF.toInt() to "Cyan",
    0xFF448AFF.toInt() to "Blue",
    0xFFB388FF.toInt() to "Purple",
    0xFFFF80AB.toInt() to "Pink",
)

@Composable
fun GroupHeading(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
    )
}

/** Tonal grouped surface for related settings rows. */
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) },
            )
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

@Composable
fun DpSliderRow(
    label: String,
    value: Float,
    from: Float,
    to: Float,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    val isDim = label.startsWith("Dim")
    val formatted = if (isDim) {
        String.format(Locale.US, "%.2f", value)
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.') + " dp"
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = formatted,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(from, to),
            onValueChange = onChange,
            valueRange = from..to,
            steps = steps,
        )
    }
}

@Composable
fun SliderHeader(
    title: String,
    valueLabel: String,
    canReset: Boolean,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        TextButton(onClick = onReset, enabled = canReset) {
            Text("Reset")
        }
    }
}

/**
 * Preset swatches (48 dp tap targets) plus a validated hex input.
 *
 * External updates to [selected] refresh the text while user typing keeps partial hex
 * input intact until it parses. [sentinel] blanks the field for auto-derived colours.
 */
@Composable
fun ColorPickerSection(
    selected: Int,
    alphaAware: Boolean = false,
    sentinel: Int? = null,
    onPick: (Int) -> Unit,
) {
    var hex by remember {
        mutableStateOf(if (selected == sentinel) "" else LyricPrefs.toHex(selected))
    }
    var invalid by remember { mutableStateOf(false) }
    var lastSyncedColor by remember { mutableIntStateOf(selected) }

    if (selected != lastSyncedColor) {
        lastSyncedColor = selected
        hex = if (selected == sentinel) "" else LyricPrefs.toHex(selected)
        invalid = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LyricPrefs.PRESETS.chunked(5).forEach { rowColors ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (color in rowColors) {
                        ColorSwatch(
                            color = color,
                            isSelected = color == selected,
                            onClick = {
                                lastSyncedColor = color
                                hex = LyricPrefs.toHex(color)
                                invalid = false
                                onPick(color)
                            },
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            value = hex,
            onValueChange = { input ->
                hex = input
                val parsed = LyricPrefs.parseHex(input)
                invalid = input.isNotBlank() && parsed == null
                if (parsed != null) {
                    lastSyncedColor = parsed
                    onPick(parsed)
                }
            },
            label = { Text("Custom colour") },
            placeholder = { Text(if (alphaAware) "#AARRGGBB" else "#RRGGBB") },
            supportingText = if (invalid) {
                { Text("Enter a valid hex code such as ${if (alphaAware) "#CC000000" else "#448AFF"}.") }
            } else {
                null
            },
            isError = invalid,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ColorSwatch(color: Int, isSelected: Boolean, onClick: () -> Unit) {
    val label = SWATCH_NAMES[color] ?: LyricPrefs.toHex(color)
    val ringColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = "$label colour"
                selected = isSelected
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(Color(color), CircleShape)
                .border(
                    width = if (isSelected) 3.dp else 1.dp,
                    color = ringColor,
                    shape = CircleShape,
                ),
        )
    }
}
