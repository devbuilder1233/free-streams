package com.vela.stream.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vela.stream.provider.cs.ExtensionMeta
import com.vela.stream.provider.cs.InstalledExtension
import com.vela.stream.provider.cs.RepoManager
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.SettingGroupTitle
import com.vela.stream.ui.components.VelaDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProvidersScreen(vm: VelaViewModel, isTv: Boolean) {
    val container = vm.container
    val installed by container.runtime.installed.collectAsStateWithLifecycle()
    val loading by container.runtime.loading.collectAsStateWithLifecycle()
    val catalog by container.repos.catalog.collectAsStateWithLifecycle()
    val repoUrls by container.repos.repos.collectAsStateWithLifecycle()
    val manifests by container.repos.manifests.collectAsStateWithLifecycle()
    val repoErrors by container.repos.errors.collectAsStateWithLifecycle()
    val refreshing by container.repos.refreshing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var repoInput by remember { mutableStateOf("") }
    var catalogQuery by remember { mutableStateOf("") }
    var pendingUninstall by remember { mutableStateOf<InstalledExtension?>(null) }
    val context = LocalContext.current

    val localInstallLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = runCatching {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not read file")
                    }
                    val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "extension.cs3"
                    bytes to name
                }
                res.onSuccess { (bytes, name) -> vm.installLocalExtension(bytes, name) }
                    .onFailure { vm.showMessage("Could not read file: ${it.message ?: "unknown error"}") }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (catalog.isEmpty() && !refreshing) vm.refreshCatalog()
    }

    val filteredCatalog = remember(catalog, catalogQuery) {
        val q = catalogQuery.trim().lowercase()
        if (q.isEmpty()) catalog
        else catalog.filter { meta ->
            meta.name.lowercase().contains(q) ||
                meta.internalName.lowercase().contains(q) ||
                meta.description.orEmpty().lowercase().contains(q) ||
                meta.authors.any { it.lowercase().contains(q) } ||
                meta.language.orEmpty().lowercase().contains(q) ||
                meta.tvTypes.any { it.lowercase().contains(q) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { vm.back() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    "Extensions & Repositories",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                "Extensions are third-party CloudStream plugins. They run inside Free Stream and can access the network — only install extensions and add repositories you trust.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // ---- Installed ----
        item(key = "installed_title") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingGroupTitle("Installed extensions (${installed.size})")
                Spacer(Modifier.weight(1f))
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 16.dp).size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
                TextButton(onClick = {
                    runCatching { localInstallLauncher.launch(arrayOf("*/*")) }
                        .onFailure { vm.showMessage("No file picker available on this device") }
                }) { Text("Install .cs3") }
                if (installed.isNotEmpty()) {
                    TextButton(onClick = {
                        scope.launch {
                            container.runtime.reload()
                            vm.showMessage("Extensions reloaded")
                        }
                    }) { Text("Reload") }
                }
            }
            Text(
                "You can also sideload a .cs3 plugin file from device storage. Only install files from sources you trust.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }
        if (installed.isEmpty()) {
            item(key = "installed_empty") {
                Text(
                    "No extensions installed yet. Pick one from the catalog below and tap Install; it will appear here and its providers will show up on Home and Search. You can also tap Install .cs3 to sideload a plugin file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        } else {
            items(installed, key = { "inst_" + it.id }) { ext ->
                val update = catalog.firstOrNull { it.id == ext.id && it.version > ext.version }
                InstalledRow(
                    ext = ext,
                    updateAvailable = update != null,
                    hasSettings = container.runtime.hasExtensionSettings(ext.id),
                    onSettings = {
                        if (!container.runtime.openExtensionSettings(context, ext.id)) {
                            vm.showMessage("This extension's settings screen is not supported here")
                        }
                    },
                    onEnabledChange = { on -> vm.setExtensionEnabled(ext.id, on) },
                    onUpdate = { update?.let { vm.installExtension(it) } },
                    onUninstall = { pendingUninstall = ext }
                )
            }
        }

        // ---- Repositories ----
        item(key = "repos_title") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingGroupTitle("Repositories (${repoUrls.size})")
                Spacer(Modifier.weight(1f))
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 16.dp).size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { vm.refreshCatalog() },
                    enabled = !refreshing
                ) { Text(if (refreshing) "Refreshing…" else "Refresh catalog") }
                OutlinedButton(
                    onClick = { vm.updateAllExtensions() },
                    enabled = !refreshing && installed.isNotEmpty()
                ) { Text("Update all") }
            }
        }
        items(repoUrls, key = { "repo_" + it }) { url ->
            val manifest = manifests[url]
            val error = repoErrors[url]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            manifest?.name ?: if (url == RepoManager.OFFICIAL_REPO) "Official CloudStream repository" else "Repository",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            url,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!manifest?.description.isNullOrBlank()) {
                            Text(
                                manifest.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (url != RepoManager.OFFICIAL_REPO) {
                        IconButton(onClick = { vm.removeRepo(url) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove repository")
                        }
                    }
                }
                if (error != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Failed to refresh: $error",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        item(key = "repo_add") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        singleLine = true,
                        placeholder = { Text("Repository URL") },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val err = container.repos.addRepo(repoInput)
                            if (err != null) {
                                vm.showMessage(err)
                            } else {
                                repoInput = ""
                                vm.showMessage("Repository added")
                                vm.refreshCatalog()
                            }
                        },
                        enabled = repoInput.isNotBlank()
                    ) { Text("Add") }
                }
                Text(
                    "Paste a repo.json link or a cloudstreamrepo:// address. Only add repositories you trust — their extensions can run arbitrary code with Free Stream's network permissions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        // ---- Catalog ----
        item(key = "catalog_title") {
            SettingGroupTitle("Browse catalog (${filteredCatalog.size})")
            OutlinedTextField(
                value = catalogQuery,
                onValueChange = { catalogQuery = it },
                singleLine = true,
                placeholder = { Text("Filter extensions by name, language, type…") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (filteredCatalog.isEmpty()) {
            item(key = "catalog_empty") {
                Text(
                    if (refreshing) "Loading catalog…"
                    else if (catalog.isEmpty()) "No extensions in the catalog yet. Tap Refresh catalog to fetch the official repository, or add a repository above."
                    else "No extensions match \"$catalogQuery\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
        items(filteredCatalog, key = { "cat_${it.id}_${it.version}" }) { meta ->
            val ext = installed.firstOrNull { it.id == meta.id }
            CatalogRow(
                meta = meta,
                installed = ext,
                onInstall = { vm.installExtension(meta) },
                onUpdate = { vm.installExtension(meta) },
                onUninstall = { ext?.let { pendingUninstall = it } }
            )
        }
    }

    val toUninstall = pendingUninstall
    if (toUninstall != null) {
        VelaDialog(
            title = "Remove ${toUninstall.name}?",
            onDismiss = { pendingUninstall = null }
        ) {
            Text(
                "The extension file will be deleted and its providers removed from Home and Search. You can reinstall it later from the catalog.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { pendingUninstall = null }) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    vm.uninstallExtension(toUninstall.id)
                    pendingUninstall = null
                }) { Text("Remove") }
            }
        }
    }
}

@Composable
private fun InstalledRow(
    ext: InstalledExtension,
    updateAvailable: Boolean,
    hasSettings: Boolean,
    onSettings: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onUninstall: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ext.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    buildString {
                        append("v${ext.version}")
                        if (ext.internalName.isNotBlank() && ext.internalName != ext.name) append(" · ${ext.internalName}")
                        if (ext.repoName.isNotBlank()) append(" · ${ext.repoName}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(checked = ext.enabled, onCheckedChange = onEnabledChange)
        }
        if (!ext.lastError.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Failed to load: ${ext.lastError}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (updateAvailable) {
                Button(onClick = onUpdate) { Text("Update") }
            } else {
                Text(
                    if (ext.enabled) "Enabled" else "Disabled",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (ext.enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (hasSettings) {
                TextButton(onClick = onSettings) { Text("Settings") }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onUninstall) { Text("Uninstall") }
        }
    }
}

@Composable
private fun CatalogRow(
    meta: ExtensionMeta,
    installed: InstalledExtension?,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onUninstall: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    meta.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    buildString {
                        append("v${meta.version}")
                        if (meta.repoName.isNotBlank()) append(" · ${meta.repoName}")
                        if (!meta.language.isNullOrBlank()) append(" · ${meta.language}")
                        if (meta.tvTypes.isNotEmpty()) append(" · ${meta.tvTypes.joinToString(", ")}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!meta.description.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        meta.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (meta.authors.isNotEmpty()) {
                    Text(
                        "By ${meta.authors.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                !meta.installable -> {
                    Text(
                        "Legacy .jar extension — not supported",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                installed == null -> {
                    Button(onClick = onInstall) { Text("Install") }
                }
                meta.version > installed.version -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Installed v${installed.version}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onUpdate) { Text("Update to v${meta.version}") }
                    }
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Installed ✓",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        TextButton(onClick = onUninstall) { Text("Uninstall") }
                    }
                }
            }
        }
    }
}

