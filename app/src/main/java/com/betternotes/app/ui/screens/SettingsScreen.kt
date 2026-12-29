package com.betternotes.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.betternotes.app.BuildConfig
import com.betternotes.app.data.local.AppSettings
import com.betternotes.app.data.repository.SyncStatus
import com.betternotes.app.domain.model.SyncBackendType
import com.betternotes.app.domain.model.ThemePreference
import com.betternotes.app.domain.model.WebImagePastePreference
import com.betternotes.app.ui.components.EditorialPrimaryButton
import com.betternotes.app.ui.components.EditorialSecondaryButton
import com.betternotes.app.ui.theme.EditorialTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AppSettings,
    isDeviceOnly: Boolean,
    accountEmail: String?,
    syncStatus: SyncStatus,
    onSetTheme: (ThemePreference) -> Unit,
    onSetWebImagePastePreference: (WebImagePastePreference) -> Unit,
    onToggleBiometrics: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onLockNow: () -> Unit,
    onSignOut: () -> Unit,
    onUpgradeToAccount: () -> Unit,
    onSaveSyncConfig: (SyncBackendType, String, String, String) -> Unit,
    onTestServerConnection: suspend () -> Boolean,
    onBack: () -> Unit
) {
    val colors = EditorialTheme.colors
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showSyncDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.paperBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = colors.inkPrimary)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.inkPrimary
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Account & Encryption Card
                SettingsSectionCard(title = "Account & encryption") {
                    if (isDeviceOnly) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "Saved on this device only",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.inkPrimary
                            )
                            Text(
                                text = "Create a free encrypted account to back up and sync your notes across phones. All notes already on this device will move safely into your account.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary
                            )
                            EditorialPrimaryButton(
                                text = "Create encrypted account",
                                leadingIcon = Icons.Rounded.Lock,
                                onClick = onUpgradeToAccount,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.successSoft,
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Lock, null, tint = colors.success, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = accountEmail.orEmpty(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.inkPrimary
                                    )
                                    Text(
                                        text = if (syncStatus.lastSyncedAt > 0L) {
                                            "Encrypted · Synced ${formatSyncTime(syncStatus.lastSyncedAt)}"
                                        } else {
                                            "End-to-end encrypted vault"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                EditorialSecondaryButton(
                                    text = if (syncStatus.isSyncing) "Syncing…" else "Sync now",
                                    leadingIcon = Icons.Rounded.Sync,
                                    enabled = !syncStatus.isSyncing,
                                    onClick = onSyncNow,
                                    modifier = Modifier.weight(1f)
                                )
                                EditorialSecondaryButton(
                                    text = "Lock vault",
                                    leadingIcon = Icons.Rounded.Lock,
                                    onClick = onLockNow,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            HorizontalDivider(color = colors.hairlineBorder)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Fingerprint, null, tint = colors.inkSecondary, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "Fingerprint quick unlock",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.inkPrimary
                                        )
                                        Text(
                                            text = "Open your encrypted vault without retyping your password",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkMuted
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.biometricEnabled,
                                    onCheckedChange = onToggleBiometrics,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = colors.onAccent,
                                        checkedTrackColor = colors.accent
                                    )
                                )
                            }

                            HorizontalDivider(color = colors.hairlineBorder)

                            EditorialSecondaryButton(
                                text = "Sign out",
                                leadingIcon = Icons.AutoMirrored.Rounded.Logout,
                                onClick = onSignOut,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Appearance Card
                SettingsSectionCard(title = "Paper appearance") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeOptionChip(
                            label = "System",
                            selected = settings.themePreference == ThemePreference.SYSTEM,
                            onClick = { onSetTheme(ThemePreference.SYSTEM) },
                            modifier = Modifier.weight(1f)
                        )
                        ThemeOptionChip(
                            label = "Light Paper",
                            selected = settings.themePreference == ThemePreference.LIGHT,
                            onClick = { onSetTheme(ThemePreference.LIGHT) },
                            modifier = Modifier.weight(1f)
                        )
                        ThemeOptionChip(
                            label = "Dark Folio",
                            selected = settings.themePreference == ThemePreference.DARK,
                            onClick = { onSetTheme(ThemePreference.DARK) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Pasted Web Images Preference Card
                SettingsSectionCard(title = "Pasted web images") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Choose what happens when pasted AI replies or Markdown notes include web images.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ThemeOptionChip(
                                label = "Ask each time",
                                selected = settings.webImagePastePreference == WebImagePastePreference.ASK,
                                onClick = { onSetWebImagePastePreference(WebImagePastePreference.ASK) },
                                modifier = Modifier.weight(1f)
                            )
                            ThemeOptionChip(
                                label = "Always load",
                                selected = settings.webImagePastePreference == WebImagePastePreference.ALWAYS_LOAD,
                                onClick = { onSetWebImagePastePreference(WebImagePastePreference.ALWAYS_LOAD) },
                                modifier = Modifier.weight(1f)
                            )
                            ThemeOptionChip(
                                label = "Always hide",
                                selected = settings.webImagePastePreference == WebImagePastePreference.ALWAYS_HIDE,
                                onClick = { onSetWebImagePastePreference(WebImagePastePreference.ALWAYS_HIDE) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Cloud Backend Settings
                SettingsSectionCard(title = "Sync server") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CloudQueue, null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (settings.syncBackendType == SyncBackendType.SUPABASE) "Supabase" else "Built-in Sync Server",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.inkPrimary
                                )
                                Text(
                                    text = if (settings.syncBackendType == SyncBackendType.SUPABASE) {
                                        settings.supabaseUrl.ifBlank { "Not configured yet" }
                                    } else {
                                        settings.selfHostedUrl.ifBlank { "Not configured yet" }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            EditorialSecondaryButton(
                                text = "Configure",
                                onClick = { showSyncDialog = true },
                                modifier = Modifier.weight(1f)
                            )
                            EditorialSecondaryButton(
                                text = "Test connection",
                                onClick = {
                                    scope.launch {
                                        val ok = onTestServerConnection()
                                        snackbarHostState.showSnackbar(
                                            if (ok) "Connected to encrypted sync server."
                                            else "Could not reach sync server. Check the URL."
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Helpful Keyboard Cues Quick Reference Card
                SettingsSectionCard(title = "Automatic typing cues") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CueRow("Note:  or  //", "Creates a calm sage Note card")
                        CueRow("Important:  or  !", "Creates a warm amber Important callout")
                        CueRow("Question:  or  ?", "Creates a Question card")
                        CueRow("Tip:", "Creates a Tip highlight box")
                        CueRow("Todo:  or  []", "Creates a tappable checklist item")
                        CueRow("-  or  1.", "Creates a clean bullet or numbered list")
                        CueRow(">", "Creates an editorial pull-quote")
                    }
                }

                Text(
                    text = "BetterNotes v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 4.dp, bottom = 16.dp)
                )
            }
        }
    }

    if (showSyncDialog) {
        SyncBackendConfigDialog(
            settings = settings,
            onDismiss = { showSyncDialog = false },
            onSave = { type, selfUrl, supaUrl, supaKey ->
                onSaveSyncConfig(type, selfUrl, supaUrl, supaKey)
                showSyncDialog = false
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = EditorialTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.inkPrimary,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.paperSurface,
            border = BorderStroke(1.dp, colors.hairlineBorder)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun ThemeOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = EditorialTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.accentSoft else colors.paperSurfaceVariant,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.hairlineBorder)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) colors.accent else colors.inkPrimary
            )
        }
    }
}

@Composable
private fun CueRow(cue: String, description: String) {
    val colors = EditorialTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.paperSurfaceVariant,
            border = BorderStroke(1.dp, colors.hairlineBorder)
        ) {
            Text(
                text = cue,
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun formatSyncTime(epochMs: Long): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epochMs))
