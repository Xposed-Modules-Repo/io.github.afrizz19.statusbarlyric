package io.github.afrizz19.statusbarlyric.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.afrizz19.statusbarlyric.BuildConfig
import io.github.afrizz19.statusbarlyric.StatusBarLyricApp
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs

private enum class SettingsTab(val label: String) {
    APPEARANCE("Appearance"),
    PLAYBACK("Playback"),
    SETUP("Setup"),
}

/**
 * Module settings and status screen. Changes are written to the world-readable
 * preferences file so SystemUI picks them up within a second without a restart.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            StatusBarLyricTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    SettingsScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var prefs by remember { mutableStateOf(LyricPrefs.of(context)) }
    var style by remember { mutableStateOf(LyricPrefs.style(prefs)) }
    var active by remember { mutableStateOf(LyricPrefs.sharedWithHook) }
    var selectedTab by rememberSaveable { mutableStateOf(SettingsTab.APPEARANCE) }
    val scrollState = rememberScrollState()

    DisposableEffect(context) {
        val listener: (android.content.SharedPreferences?) -> Unit = {
            val nextPrefs = LyricPrefs.of(context)
            prefs = nextPrefs
            style = LyricPrefs.style(nextPrefs)
            active = LyricPrefs.sharedWithHook
        }
        StatusBarLyricApp.addRemotePrefsListener(listener)
        onDispose { StatusBarLyricApp.removeRemotePrefsListener(listener) }
    }

    LaunchedEffect(selectedTab) {
        scrollState.scrollTo(0)
    }

    fun update(next: LyricPrefs.Style) {
        style = next
        LyricPrefs.save(prefs, next)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        TopHeader(
            active = active,
            onStatusClick = { selectedTab = SettingsTab.SETUP },
        )

        StatusBarPreview(
            style = style,
            modifier = Modifier.padding(bottom = 12.dp),
        )

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
        ) {
            SettingsTab.entries.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = SettingsTab.entries.size,
                    ),
                    icon = {},
                ) {
                    Text(tab.label, maxLines = 1)
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!active && selectedTab != SettingsTab.SETUP) {
                CompactInactiveBanner(onOpenSetup = { selectedTab = SettingsTab.SETUP })
            }

            when (selectedTab) {
                SettingsTab.APPEARANCE -> AppearanceTab(style = style, onChange = ::update)
                SettingsTab.PLAYBACK -> PlaybackTab(style = style, onChange = ::update)
                SettingsTab.SETUP -> SetupTab(active = active)
            }
        }
    }
}

@Composable
private fun TopHeader(
    active: Boolean,
    onStatusClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Status Bar Lyric",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            onClick = onStatusClick,
            shape = RoundedCornerShape(12.dp),
            color = if (active) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
            contentColor = if (active) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onErrorContainer
            },
        ) {
            Text(
                text = if (active) "Active" else "Inactive",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun CompactInactiveBanner(onOpenSetup: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpenSetup),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Module not active in LSPosed",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Changes here will not reach System UI yet. Tap to open Setup.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
