package com.vela.stream.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vela.stream.BuildConfig
import com.vela.stream.subtitle.SubtitleManager
import com.vela.stream.ui.Screen
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.SettingGroupTitle
import com.vela.stream.ui.components.SettingSwitchRow
import com.vela.stream.update.UpdateUiState
import com.vela.stream.work.MaintenanceWorker

@Composable
fun SettingsScreen(vm: VelaViewModel, isTv: Boolean) {
    val container = vm.container
    val context = LocalContext.current
    val settings by container.prefs.settings.collectAsStateWithLifecycle()
    val updateState by container.updates.state.collectAsStateWithLifecycle()
    val parental by container.parental.state.collectAsStateWithLifecycle()
    var apiKey by remember { mutableStateOf(settings.openSubtitlesApiKey) }
    var manifestOverride by remember { mutableStateOf(settings.updateManifestOverride) }

    fun gatedNavigate(title: String, screen: Screen) {
        vm.requirePin("Parental PIN", "Enter your PIN to open $title") { vm.navigate(screen) }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(container.library.exportBackup().toByteArray(Charsets.UTF_8))
                } ?: error("Could not open file")
            }.isSuccess
            vm.showMessage(if (ok) "Library backup saved" else "Could not save library backup")
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val result = runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Could not read file")
                container.library.importBackup(raw)
            }
            result.onSuccess { backup ->
                vm.showMessage("Imported ${backup.watchlist.size} watchlist and ${backup.history.size} history entries")
            }.onFailure { err ->
                vm.showMessage("Import failed: ${err.message ?: "not a Free Stream backup"}")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp)
    ) {
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
        )

        // ---- Appearance ----
        SettingGroupTitle("Appearance")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0 to "System", 1 to "Dark", 2 to "Light").forEach { (mode, label) ->
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { container.prefs.updateSettings { it.copy(themeMode = mode) } },
                    label = { Text(label) }
                )
            }
        }
        SettingSwitchRow(
            title = "Dynamic color",
            subtitle = "Use wallpaper-based colors on Android 12+",
            checked = settings.dynamicColor,
            onCheckedChange = { on -> container.prefs.updateSettings { it.copy(dynamicColor = on) } },
            enabled = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
        )

        HorizontalDivider(Modifier.padding(top = 8.dp))

        // ---- Playback & Subtitles ----
        SettingGroupTitle("Playback & Subtitles")
        SettingSwitchRow(
            title = "Auto-play next episode",
            subtitle = "Continue to the next episode when one finishes",
            checked = settings.autoPlayNext,
            onCheckedChange = { on -> container.prefs.updateSettings { it.copy(autoPlayNext = on) } }
        )
        SettingSwitchRow(
            title = "Auto-download subtitles",
            subtitle = "Fetch preferred-language subtitles automatically and save them with offline downloads",
            checked = settings.autoDownloadSubtitles,
            onCheckedChange = { on -> container.prefs.updateSettings { it.copy(autoDownloadSubtitles = on) } }
        )
        Text(
            "Preferred subtitle language",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SubtitleManager.COMMON_LANGUAGES.forEach { (code, name) ->
                FilterChip(
                    selected = settings.subtitleLang == code,
                    onClick = { container.prefs.updateSettings { it.copy(subtitleLang = code) } },
                    label = { Text(name) }
                )
            }
        }
        Text(
            "Subtitle size & style",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(0.8f to "Small", 1f to "Medium", 1.25f to "Large", 1.5f to "Extra large").forEach { (scale, label) ->
                FilterChip(
                    selected = settings.subtitleScale == scale,
                    onClick = { container.prefs.updateSettings { it.copy(subtitleScale = scale) } },
                    label = { Text(label) }
                )
            }
            listOf(0 to "Outline", 1 to "Box", 2 to "Plain").forEach { (style, label) ->
                FilterChip(
                    selected = settings.subtitleStyle == style,
                    onClick = { container.prefs.updateSettings { it.copy(subtitleStyle = style) } },
                    label = { Text(label) }
                )
            }
        }
        Text(
            "OpenSubtitles API key (optional)",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                singleLine = true,
                placeholder = { Text("Paste your API key") },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                container.prefs.updateSettings { it.copy(openSubtitlesApiKey = apiKey.trim()) }
                vm.showMessage(if (apiKey.isBlank()) "OpenSubtitles key removed" else "OpenSubtitles key saved")
            }) { Text("Save") }
        }
        Text(
            "A free API key from opensubtitles.com unlocks online subtitle search inside the player and during downloads. Provider-supplied subtitles work without a key.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )

        HorizontalDivider(Modifier.padding(top = 8.dp))

        // ---- Downloads ----
        SettingGroupTitle("Downloads")
        Text(
            "Maximum download quality",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(2160 to "4K (2160p)", 1080 to "1080p", 720 to "720p", 480 to "480p").forEach { (q, label) ->
                FilterChip(
                    selected = settings.maxDownloadQuality == q,
                    onClick = { container.prefs.updateSettings { it.copy(maxDownloadQuality = q) } },
                    label = { Text(label) }
                )
            }
        }
        Text(
            "HLS downloads pick the highest variant at or below this resolution. Progress goes to the app's external Movies/velaDownloads folder (or internal storage if unavailable).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )

        HorizontalDivider(Modifier.padding(top = 8.dp))

        // ---- Extensions & Auto-update ----
        SettingGroupTitle("Extensions & Repositories")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = { gatedNavigate("Extensions & Repositories", Screen.Providers) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Manage extensions & repositories", fontWeight = FontWeight.Medium)
            }
            TextButton(onClick = { gatedNavigate("Extensions & Repositories", Screen.Providers) }) { Text("Open") }
        }
        SettingSwitchRow(
            title = "Auto-update extensions",
            subtitle = "Periodically check repositories and update installed extensions",
            checked = settings.autoUpdateExtensions,
            onCheckedChange = { on -> container.prefs.updateSettings { it.copy(autoUpdateExtensions = on) } }
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = {
                MaintenanceWorker.runNow(context)
                vm.showMessage("Maintenance started in the background")
            }) { Text("Run maintenance now") }
        }

        HorizontalDivider(Modifier.padding(top = 8.dp))

        // ---- Library & Backup ----
        SettingGroupTitle("Library & Backup")
        Text(
            "Export your watchlist and watch history to a JSON file, or import one. Importing merges with what is already on this device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = {
                runCatching { exportBackupLauncher.launch("free-stream-library.json") }
                    .onFailure { vm.showMessage("No file picker available on this device") }
            }) { Text("Export library") }
            OutlinedButton(onClick = {
                runCatching { importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                    .onFailure { vm.showMessage("No file picker available on this device") }
            }) { Text("Import library") }
        }

        HorizontalDivider(Modifier.padding(top = 8.dp))

        // ---- Parental controls ----
        SettingGroupTitle("Parental Controls")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = { gatedNavigate("Parental Controls", Screen.Parental) },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    when {
                        !parental.pinSet -> "Set up a PIN and filters"
                        parental.config.enabled -> "PIN enabled · ${if (parental.config.kidsMode) "Kids mode on" else "Filters active"}"
                        else -> "PIN set · protection disabled"
                    },
                    fontWeight = FontWeight.Medium
                )
            }
            TextButton(onClick = { gatedNavigate("Parental Controls", Screen.Parental) }) { Text("Open") }
        }

        HorizontalDivider(Modifier.padding(top = 8.dp))

        // ---- App updates ----
        SettingGroupTitle("App Updates")
        Text(
            "Free Stream ${container.updates.currentVersionLabel()}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        SettingSwitchRow(
            title = "Auto-check for app updates",
            subtitle = "Check the update manifest periodically in the background",
            checked = settings.autoCheckAppUpdates,
            onCheckedChange = { on -> container.prefs.updateSettings { it.copy(autoCheckAppUpdates = on) } }
        )
        SettingSwitchRow(
            title = "Auto-download app updates",
            subtitle = "Download new versions automatically; you still confirm installation",
            checked = settings.autoInstallAppUpdates,
            onCheckedChange = { on -> container.prefs.updateSettings { it.copy(autoInstallAppUpdates = on) } }
        )
        Text(
            "Update manifest URL",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = manifestOverride,
                onValueChange = { manifestOverride = it },
                singleLine = true,
                placeholder = {
                    Text(if (BuildConfig.UPDATE_MANIFEST_URL.isBlank()) "https://example.com/vela-update.json" else "Default: built-in manifest")
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val value = manifestOverride.trim()
                container.prefs.updateSettings { it.copy(updateManifestOverride = value) }
                container.updates.updateState(UpdateUiState.Idle)
                vm.showMessage(if (value.isEmpty()) "Using built-in update manifest" else "Update manifest URL saved")
            }) { Text("Save") }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(onClick = { vm.checkForUpdates() }, enabled = updateState !is UpdateUiState.Checking && updateState !is UpdateUiState.Downloading) {
                Text(if (updateState is UpdateUiState.Checking) "Checking…" else "Check for updates")
            }
            when (val st = updateState) {
                is UpdateUiState.Available -> {
                    val version = st.manifest.versionName.ifBlank { st.manifest.versionCode.toString() }
                    OutlinedButton(onClick = { vm.downloadUpdate(st.manifest) }) { Text("Get $version") }
                }
                is UpdateUiState.Ready -> {
                    OutlinedButton(onClick = { vm.installUpdate() }) { Text("Install update") }
                }
                else -> Unit
            }
        }
        when (val st = updateState) {
            is UpdateUiState.Available -> {
                val version = st.manifest.versionName.ifBlank { st.manifest.versionCode.toString() }
                Text(
                    "Version $version is available." + if (st.manifest.changelog.isNotBlank()) "\n${st.manifest.changelog}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            is UpdateUiState.Downloading -> {
                val version = st.manifest.versionName.ifBlank { st.manifest.versionCode.toString() }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(
                        "Downloading version $version… ${(st.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { st.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
            }
            is UpdateUiState.Ready -> {
                val version = st.manifest.versionName.ifBlank { st.manifest.versionCode.toString() }
                Text(
                    "Version $version is downloaded and verified. Tap Install update to finish (Android will ask you to confirm).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            is UpdateUiState.UpToDate -> {
                Text(
                    "Free Stream is up to date.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            is UpdateUiState.Failed -> {
                Text(
                    st.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            else -> Unit
        }

        HorizontalDivider(Modifier.padding(top = 12.dp))

        // ---- About ----
        SettingGroupTitle("About & Legal")
        Text(
            "Free Stream ${BuildConfig.VERSION_NAME} — a CloudStream-compatible streaming client.\n\n" +
                "Free Stream does not host or bundle any copyrighted media or third-party extension repositories. " +
                "The built-in Internet Archive provider only indexes publicly available items from archive.org. " +
                "Only the official CloudStream extensions repository is preconfigured; any repositories you add yourself are your own responsibility. " +
                "Extensions are third-party code that run inside the app — only install extensions you trust.\n\n" +
                "Uses the open-source CloudStream library (GPL-3.0); this app is distributed under the same license.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
    }
}
