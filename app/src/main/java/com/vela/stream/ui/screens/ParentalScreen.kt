package com.vela.stream.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.PinDialog
import com.vela.stream.ui.components.SettingGroupTitle
import com.vela.stream.ui.components.SettingSwitchRow
import com.vela.stream.ui.components.VelaDialog

private enum class PinVerifyAction { CHANGE_PIN, REMOVE_PIN }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParentalScreen(vm: VelaViewModel, isTv: Boolean) {
    val container = vm.container
    val parental by container.parental.state.collectAsStateWithLifecycle()
    val config = parental.config
    val providers by container.providers.collectAsStateWithLifecycle()

    var showSetPin by remember { mutableStateOf(false) }
    var showConfirmPin by remember { mutableStateOf(false) }
    var pendingPin by remember { mutableStateOf<String?>(null) }
    var verifyAction by remember { mutableStateOf<PinVerifyAction?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var keywordInput by remember { mutableStateOf("") }

    fun changed() = vm.onParentalChanged()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 36.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { vm.back() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                "Parental Controls",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (parental.pinSet && config.enabled) {
                TextButton(onClick = {
                    container.parental.lock()
                    vm.showMessage("Parental lock engaged")
                    vm.goHome()
                }) {
                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.height(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Lock now")
                }
            }
        }

        if (!parental.pinSet) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    "Protect what can be watched on this device",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Set a 4-digit PIN to lock Settings and extensions, hide adult content and providers, and block titles by keyword. The PIN is stored only as a salted PBKDF2 hash on this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { showSetPin = true }) { Text("Set up PIN") }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (config.enabled) "PIN protection is on" else "PIN set · protection is off",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (config.enabled) {
                                if (parental.unlocked) "Unlocked for this session" else "Locked"
                            } else {
                                "Turn on parental controls below to apply filters and PIN locks"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { verifyAction = PinVerifyAction.CHANGE_PIN }) { Text("Change PIN") }
                }
            }

            HorizontalDivider(Modifier.padding(top = 4.dp))

            SettingGroupTitle("Protection")
            SettingSwitchRow(
                title = "Enable parental controls",
                subtitle = "Apply content filters, provider blocks and PIN locks",
                checked = config.enabled,
                onCheckedChange = {
                    container.parental.setEnabled(it)
                    changed()
                }
            )
            SettingSwitchRow(
                title = "Lock Settings with PIN",
                subtitle = "Require the PIN for Settings, extensions & parental controls, and lock the app when you leave it",
                checked = config.lockApp,
                onCheckedChange = {
                    container.parental.setLockApp(it)
                    changed()
                }
            )
            SettingSwitchRow(
                title = "Kids mode",
                subtitle = "Turns protection on, hides adult content and locks the app whenever it is reopened",
                checked = config.kidsMode,
                onCheckedChange = {
                    container.parental.setKidsMode(it)
                    changed()
                }
            )
            SettingSwitchRow(
                title = "Hide adult content",
                subtitle = "Hide NSFW providers, adult keywords, and titles rated TV-MA / 18+",
                checked = config.hideAdult,
                onCheckedChange = {
                    container.parental.setHideAdult(it)
                    changed()
                }
            )
            if (!config.enabled) {
                Text(
                    "Protection is off — the switches and blocks below are saved but not enforced until you enable parental controls.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))

            SettingGroupTitle("Blocked keywords")
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = keywordInput,
                    onValueChange = { keywordInput = it },
                    singleLine = true,
                    placeholder = { Text("e.g. horror, violence, a show name") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        container.parental.addKeyword(keywordInput)
                        keywordInput = ""
                        changed()
                    },
                    enabled = keywordInput.isNotBlank()
                ) { Text("Add") }
            }
            if (config.blockedKeywords.isEmpty()) {
                Text(
                    "No blocked keywords. Titles, providers and genres containing a keyword are hidden while protection is on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    config.blockedKeywords.forEach { word ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                container.parental.removeKeyword(word)
                                changed()
                            },
                            label = { Text(word) },
                            trailingIcon = {
                                Icon(Icons.Filled.Close, contentDescription = "Remove $word", modifier = Modifier.height(16.dp))
                            }
                        )
                    }
                }
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))

            SettingGroupTitle("Blocked providers")
            providers.forEach { p ->
                val blocked = config.blockedProviders.contains(p.id)
                SettingSwitchRow(
                    title = p.name,
                    subtitle = when {
                        blocked -> "Blocked — hidden from Home, Search and My List"
                        p.isAdult -> "Adult provider"
                        p.isExtension -> "Extension provider"
                        else -> "Built-in provider"
                    },
                    checked = blocked,
                    onCheckedChange = {
                        container.parental.toggleBlockedProvider(p.id)
                        changed()
                    }
                )
            }

            HorizontalDivider(Modifier.padding(top = 12.dp))

            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { verifyAction = PinVerifyAction.REMOVE_PIN }) { Text("Remove PIN") }
                    TextButton(onClick = { showResetConfirm = true }) { Text("Reset all") }
                }
                Text(
                    "Removing the PIN or resetting clears every parental setting stored on this device, including blocks and keywords.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }

    // ---- PIN setup flow ----
    if (showSetPin) {
        PinDialog(
            title = if (parental.pinSet) "Choose a new PIN" else "Create a 4-digit PIN",
            subtitle = "Used to unlock Settings and change parental controls",
            onDismiss = { showSetPin = false; pendingPin = null },
            onSubmit = { pin ->
                pendingPin = pin
                showSetPin = false
                showConfirmPin = true
                true
            }
        )
    }
    if (showConfirmPin) {
        PinDialog(
            title = "Confirm your PIN",
            subtitle = "Enter the same 4 digits again",
            errorText = "PINs don't match — try again",
            onDismiss = { showConfirmPin = false; pendingPin = null },
            onSubmit = { pin ->
                if (pin == pendingPin) {
                    container.parental.setPin(pin)
                    if (!container.parental.state.value.config.enabled) container.parental.setEnabled(true)
                    pendingPin = null
                    showConfirmPin = false
                    vm.showMessage("Parental PIN saved · protection enabled")
                    changed()
                    true
                } else {
                    false
                }
            }
        )
    }

    // ---- Verify current PIN for change/remove ----
    val action = verifyAction
    if (action != null) {
        PinDialog(
            title = "Enter current PIN",
            subtitle = when (action) {
                PinVerifyAction.CHANGE_PIN -> "Verify your PIN before choosing a new one"
                PinVerifyAction.REMOVE_PIN -> "Verify your PIN to remove protection"
            },
            onDismiss = { verifyAction = null },
            onSubmit = { pin ->
                if (!container.parental.verifyPin(pin)) {
                    false
                } else {
                    verifyAction = null
                    when (action) {
                        PinVerifyAction.CHANGE_PIN -> showSetPin = true
                        PinVerifyAction.REMOVE_PIN -> {
                            container.parental.clearPin()
                            vm.showMessage("Parental PIN removed")
                            changed()
                        }
                    }
                    true
                }
            }
        )
    }

    if (showResetConfirm) {
        VelaDialog(
            title = "Reset parental controls?",
            onDismiss = { showResetConfirm = false }
        ) {
            Text(
                "This removes the PIN, clears blocked keywords and providers, and disables protection. This can't be undone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    container.parental.clearPin()
                    container.parental.update { it.copy(blockedKeywords = emptyList(), blockedProviders = emptyList()) }
                    showResetConfirm = false
                    vm.showMessage("Parental controls reset")
                    changed()
                }) { Text("Reset") }
            }
        }
    }
}
