package com.vela.stream

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vela.stream.player.PlayerActivity
import com.vela.stream.ui.Screen
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.PinDialog
import com.vela.stream.ui.screens.CollectionScreen
import com.vela.stream.ui.screens.DetailScreen
import com.vela.stream.ui.screens.DownloadsScreen
import com.vela.stream.ui.screens.HomeScreen
import com.vela.stream.ui.screens.LibraryScreen
import com.vela.stream.ui.screens.ParentalScreen
import com.vela.stream.ui.screens.ProvidersScreen
import com.vela.stream.ui.screens.SearchScreen
import com.vela.stream.ui.screens.SettingsScreen
import com.vela.stream.ui.theme.VelaTheme
import com.vela.stream.update.UpdateUiState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VelaAppRoot() }
    }

    override fun onStop() {
        super.onStop()
        // Re-arm the app lock when Vela goes to the background (but not while our own player is on screen).
        if (!PlayerActivity.visible) {
            val container = (application as VelaApp).container
            val cfg = container.parental.state.value.config
            if (cfg.enabled && cfg.lockApp && cfg.pinHash.isNotEmpty()) container.parental.lock()
        }
    }
}

private data class VelaTab(val screen: Screen, val label: String, val icon: ImageVector)

private val Tabs = listOf(
    VelaTab(Screen.Home, "Home", Icons.Filled.Home),
    VelaTab(Screen.Search, "Search", Icons.Filled.Search),
    VelaTab(Screen.Library, "Library", Icons.Filled.VideoLibrary),
    VelaTab(Screen.Downloads, "Downloads", Icons.Filled.Download),
    VelaTab(Screen.Settings, "Settings", Icons.Filled.Settings)
)

@Composable
private fun VelaAppRoot(vm: VelaViewModel = viewModel()) {
    val context = LocalContext.current
    val container = vm.container
    val settings by container.prefs.settings.collectAsStateWithLifecycle()
    val parental by container.parental.state.collectAsStateWithLifecycle()
    val updateState by container.updates.state.collectAsStateWithLifecycle()
    val isTv = remember {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        val pm = context.packageManager
        uiMode == Configuration.UI_MODE_TYPE_TELEVISION ||
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
            !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
    val darkTheme = when (settings.themeMode) {
        1 -> true
        2 -> false
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }

    // Ask for notification permission (Android 13+) so download/update progress is visible.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Automatic app-update check on launch.
    LaunchedEffect(Unit) {
        val s = container.prefs.settings.value
        if (s.autoCheckAppUpdates && container.updates.isConfigured && container.updates.state.value is UpdateUiState.Idle) {
            container.updates.check()
        }
    }

    VelaTheme(darkTheme = darkTheme, dynamicColor = settings.dynamicColor) {
        val locked = parental.pinSet && parental.config.enabled && parental.config.lockApp && !parental.unlocked
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (locked) {
                LockScreen(vm)
            } else {
                MainScaffold(vm = vm, isTv = isTv, updateState = updateState)
            }
        }
        if (vm.pinPromptVisible) {
            PinDialog(
                title = vm.pinPromptTitle,
                subtitle = vm.pinPromptSubtitle,
                onDismiss = { vm.dismissPinPrompt() },
                onSubmit = { pin -> vm.submitPin(pin) }
            )
        }
    }
}

@Composable
private fun LockScreen(vm: VelaViewModel) {
    val container = vm.container
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Free Stream", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Locked by parental controls",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    PinDialog(
        title = "Enter parental PIN",
        subtitle = "Free Stream is locked. Enter your PIN to continue.",
        onDismiss = { },
        onSubmit = { pin ->
            if (container.parental.verifyPin(pin)) {
                container.parental.unlock()
                true
            } else {
                false
            }
        }
    )
}

@Composable
private fun MainScaffold(vm: VelaViewModel, isTv: Boolean, updateState: UpdateUiState) {
    val container = vm.container
    val screen = vm.currentScreen
    val snackbarHostState = remember { SnackbarHostState() }
    val isTab = Tabs.any { it.screen == screen }
    var dismissedUpdate by remember { mutableIntStateOf(-1) }

    val message = vm.uiMessage
    LaunchedEffect(message) {
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            vm.consumeMessage(message)
        }
    }

    BackHandler(enabled = vm.backStack.size > 1 || screen != Screen.Home) {
        vm.back()
    }

    val bannerState = updateState
    val showBanner = (bannerState is UpdateUiState.Available || bannerState is UpdateUiState.Downloading || bannerState is UpdateUiState.Ready) &&
        when (bannerState) {
            is UpdateUiState.Available -> bannerState.manifest.versionCode != dismissedUpdate
            is UpdateUiState.Downloading -> bannerState.manifest.versionCode != dismissedUpdate
            is UpdateUiState.Ready -> bannerState.manifest.versionCode != dismissedUpdate
            else -> false
        }

    @Composable
    fun Content() {
        Column(Modifier.fillMaxSize()) {
            if (showBanner) {
                UpdateBanner(
                    state = bannerState,
                    onDismiss = {
                        dismissedUpdate = when (bannerState) {
                            is UpdateUiState.Available -> bannerState.manifest.versionCode
                            is UpdateUiState.Downloading -> bannerState.manifest.versionCode
                            is UpdateUiState.Ready -> bannerState.manifest.versionCode
                            else -> -1
                        }
                        if (bannerState is UpdateUiState.Ready) container.updates.updateState(UpdateUiState.Idle)
                    },
                    onDownload = { manifest -> vm.downloadUpdate(manifest, installAfter = true) },
                    onInstall = { vm.installUpdate() }
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                VelaScreen(vm = vm, screen = screen, isTv = isTv)
            }
        }
    }

    if (isTv) {
        val tabFocus = remember { Tabs.indices.map { FocusRequester() } }
        LaunchedEffect(screen) {
            val idx = Tabs.indexOfFirst { it.screen == screen }
            if (idx >= 0) {
                withFrameNanos { }
                runCatching { tabFocus[idx].requestFocus() }
            }
        }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                NavigationRail {
                    Text(
                        "Free Stream",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                    Tabs.forEachIndexed { index, tab ->
                        NavigationRailItem(
                            selected = screen == tab.screen,
                            onClick = { vm.selectTab(tab.screen) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            modifier = Modifier.focusRequester(tabFocus[index])
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxSize()) { Content() }
            }
        }
    } else {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (isTab) {
                    NavigationBar {
                        Tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = screen == tab.screen,
                                onClick = { vm.selectTab(tab.screen) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) { Content() }
        }
    }
}

@Composable
private fun VelaScreen(vm: VelaViewModel, screen: Screen, isTv: Boolean) {
    when (screen) {
        is Screen.Home -> HomeScreen(vm, isTv)
        is Screen.Search -> SearchScreen(vm, isTv)
        is Screen.Library -> LibraryScreen(vm, isTv)
        is Screen.Downloads -> DownloadsScreen(vm, isTv)
        is Screen.Settings -> SettingsScreen(vm, isTv)
        is Screen.Providers -> ProvidersScreen(vm, isTv)
        is Screen.Parental -> ParentalScreen(vm, isTv)
        is Screen.Detail -> DetailScreen(vm, screen.item, isTv)
        is Screen.Collection -> CollectionScreen(vm, screen.title, screen.items, isTv)
    }
}

@Composable
private fun UpdateBanner(
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onDownload: (com.vela.stream.update.UpdateManifest) -> Unit,
    onInstall: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            when (state) {
                is UpdateUiState.Available -> {
                    val version = state.manifest.versionName.ifBlank { state.manifest.versionCode.toString() }
                    Text("Free Stream $version is available", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (state.manifest.changelog.isNotBlank()) {
                        Text(
                            state.manifest.changelog,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onDownload(state.manifest) }) { Text("Download & install") }
                        TextButton(onClick = onDismiss) { Text("Later") }
                    }
                }
                is UpdateUiState.Downloading -> {
                    val version = state.manifest.versionName.ifBlank { state.manifest.versionCode.toString() }
                    Text("Downloading update $version…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("${(state.progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                    }
                }
                is UpdateUiState.Ready -> {
                    val version = state.manifest.versionName.ifBlank { state.manifest.versionCode.toString() }
                    Text("Update $version is ready", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Verified download complete. Tap Install, then confirm in the system dialog.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onInstall) { Text("Install update") }
                        TextButton(onClick = onDismiss) { Text("Later") }
                    }
                }
                else -> Unit
            }
        }
    }
}
