package io.github.afrizz19.statusbarlyric.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.afrizz19.statusbarlyric.BuildConfig
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import io.github.afrizz19.statusbarlyric.update.AppUpdateChecker
import io.github.afrizz19.statusbarlyric.update.UpdateOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val AUTHOR_NAME = "Afrizz19"
private const val AUTHOR_URL = "https://github.com/afrizz19"
private const val REPO_URL = "https://github.com/afrizz19/io.github.afrizz19.statusbarlyric"
private const val KOFI_URL = "https://ko-fi.com/afrizz19"

@Composable
fun SetupTab(active: Boolean = LyricPrefs.sharedWithHook) {
    var showGuide by rememberSaveable { mutableStateOf(!active) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupHeading("Module status")
        ModuleStatusCard(active = active)

        SettingsGroup {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Setup instructions",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = { showGuide = !showGuide }) {
                    Text(if (showGuide) "Hide" else "Show")
                }
            }

            if (showGuide) {
                SettingsDivider()
                GuideItem(
                    index = "1.",
                    title = "Enable in LSPosed",
                    body = "Open LSPosed, go to Modules, enable Status Bar Lyric, and tick System UI in its scope.",
                )
                GuideItem(
                    index = "2.",
                    title = "Restart SystemUI or reboot",
                    body = "The hook loads when SystemUI starts.",
                )
                GuideItem(
                    index = "3.",
                    title = "Play a track",
                    body = "Play music in any player (Spotify, YouTube Music, Apple Music, Poweramp, Musicolet, Metrolist, and others). Lyrics replace the clock while playing, and the clock returns when playback pauses or stops.",
                )
                Text(
                    text = "No notification access or companion service is needed. SystemUI reads media sessions directly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        GroupHeading("Updates")
        UpdatesSection()

        AppFooter()
    }
}

@Composable
private fun ModuleStatusCard(active: Boolean) {
    val container = if (active) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val content = if (active) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = container,
        contentColor = content,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (active) "LSPosed hook active" else "Module not active",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (active) {
                    "Settings are shared with System UI and apply within a second without restarting."
                } else {
                    "LSPosed is not sharing this app's settings with System UI, so changes here will not affect the status bar. Enable this module in LSPosed (scope: System UI), reboot, then reopen the app. If an older copy is installed, disable and uninstall it."
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun GuideItem(index: String, title: String, body: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = index,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdatesSection() {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<UpdateOutcome?>(null) }

    fun runCheck() {
        if (checking) return
        checking = true
        scope.launch {
            outcome = withContext(Dispatchers.IO) { AppUpdateChecker.checkForUpdate() }
            checking = false
        }
    }

    LaunchedEffect(Unit) { runCheck() }

    SettingsGroup {
        Text(
            text = "Installed: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (checking) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Text(
                    text = "Checking GitHub Releases...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            when (val current = outcome) {
                null -> Text(
                    text = "Check GitHub Releases to see if a newer APK is published.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is UpdateOutcome.UpdateAvailable -> Text(
                    text = "Update available: v${current.release.version}. Open the download link " +
                        "in your browser to install the signed release APK.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is UpdateOutcome.UpToDate -> Text(
                    text = "Up to date. Latest published release is v${current.latestVersion}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                UpdateOutcome.NoReleases -> Text(
                    text = "No published releases found on GitHub yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is UpdateOutcome.Failed -> Text(
                    text = "Could not check updates: ${current.reason}. Check your internet connection and try again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val available = (outcome as? UpdateOutcome.UpdateAvailable)?.release
            if (available != null && !checking) {
                Button(
                    onClick = { runCatching { uriHandler.openUri(available.downloadUrl) } },
                ) {
                    Text("Download v${available.version}")
                }
                OutlinedButton(
                    onClick = { runCatching { uriHandler.openUri(available.releasePageUrl) } },
                ) {
                    Text("Release notes")
                }
                TextButton(onClick = { runCheck() }) {
                    Text("Check again")
                }
            } else {
                OutlinedButton(
                    onClick = { runCheck() },
                    enabled = !checking,
                ) {
                    Text(
                        when {
                            checking -> "Checking..."
                            outcome is UpdateOutcome.Failed -> "Retry check"
                            else -> "Check for updates"
                        },
                    )
                }
                TextButton(
                    onClick = {
                        runCatching { uriHandler.openUri(AppUpdateChecker.RELEASES_PAGE_URL) }
                    },
                ) {
                    Text("GitHub Releases")
                }
            }
        }
    }
}

@Composable
private fun AppFooter() {
    val uriHandler = LocalUriHandler.current
    Spacer(Modifier.height(4.dp))
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "Made by $AUTHOR_NAME",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { runCatching { uriHandler.openUri(AUTHOR_URL) } }) {
                Text("GitHub profile")
            }
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = { runCatching { uriHandler.openUri(REPO_URL) } }) {
                Text("Source code")
            }
        }
        FilledTonalButton(onClick = { runCatching { uriHandler.openUri(KOFI_URL) } }) {
            Text("Support on Ko-fi")
        }
        Text(
            text = "Free and open source. Tips help keep it maintained.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "v${BuildConfig.VERSION_NAME} (GPL-3.0)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(8.dp))
}
