package com.betternotes.app.ui.screens

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.betternotes.app.data.crypto.VaultCrypto
import com.betternotes.app.data.local.AppSettings
import com.betternotes.app.data.repository.SignUpSuccess
import com.betternotes.app.domain.model.SyncBackendType
import com.betternotes.app.ui.components.EditorialPrimaryButton
import com.betternotes.app.ui.components.EditorialSecondaryButton
import com.betternotes.app.ui.theme.EditorialTheme
import com.betternotes.app.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.delay

private enum class AuthTab { SIGN_UP, SIGN_IN, RECOVER }

@Composable
fun AuthOnboardingScreen(
    settings: AppSettings,
    isUpgradingFromLocal: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    signUpSuccess: SignUpSuccess?,
    onClearError: () -> Unit,
    onSignUp: (String, String) -> Unit,
    onSignIn: (String, String) -> Unit,
    onRecoverAccount: (String, String, String) -> Unit,
    onSkipForDeviceOnly: () -> Unit,
    onFinishRecoveryStep: () -> Unit,
    onSaveSyncConfig: (SyncBackendType, String, String, String) -> Unit,
    onCancelUpgrade: (() -> Unit)? = null
) {
    val colors = EditorialTheme.colors
    var activeTab by remember { mutableStateOf(AuthTab.SIGN_UP) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var recoveryKeyInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.paperBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (isUpgradingFromLocal && onCancelUpgrade != null && signUpSuccess == null) {
                IconButton(
                    onClick = onCancelUpgrade,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Go back",
                        tint = colors.inkPrimary
                    )
                }
            }

            if (signUpSuccess != null) {
                RecoveryKeyHandoffView(
                    success = signUpSuccess,
                    onContinue = onFinishRecoveryStep
                )
            } else {
                Spacer(Modifier.height(if (isUpgradingFromLocal) 4.dp else 18.dp))

                // Warm editorial folded-folio mark
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.paperSurface,
                    border = BorderStroke(1.dp, colors.hairlineBorder),
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isUpgradingFromLocal) {
                            "Protect your notes everywhere"
                        } else {
                            "BetterNotes"
                        },
                        style = MaterialTheme.typography.displayLarge,
                        color = colors.inkPrimary
                    )
                    Text(
                        text = if (isUpgradingFromLocal) {
                            "Create an account to encrypt and sync your existing device notes so only your password can open them."
                        } else {
                            "Paste replies from ChatGPT, Claude, or Gemini — or open PDFs and Word files — and watch them format themselves."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.inkSecondary
                    )
                }

                // Segmented Auth Switch
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.paperSurfaceVariant,
                    border = BorderStroke(1.dp, colors.hairlineBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SegmentedAuthTab(
                            label = "Create account",
                            selected = activeTab == AuthTab.SIGN_UP,
                            onClick = {
                                activeTab = AuthTab.SIGN_UP
                                onClearError()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        SegmentedAuthTab(
                            label = "Sign in",
                            selected = activeTab == AuthTab.SIGN_IN || activeTab == AuthTab.RECOVER,
                            onClick = {
                                activeTab = AuthTab.SIGN_IN
                                onClearError()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Form Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.paperSurface,
                    border = BorderStroke(1.dp, colors.hairlineBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AnimatedContent(targetState = activeTab, label = "auth_mode") { tab ->
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                if (tab == AuthTab.RECOVER) {
                                    Text(
                                        text = "Unlock with your saved recovery key and set a new password.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkSecondary
                                    )
                                }

                                EditorialLabeledField(
                                    label = "Email address",
                                    value = email,
                                    onValueChange = {
                                        email = it
                                        onClearError()
                                    },
                                    placeholder = "you@example.com",
                                    keyboardType = KeyboardType.Email
                                )

                                if (tab == AuthTab.RECOVER) {
                                    EditorialLabeledField(
                                        label = "Saved recovery key",
                                        value = recoveryKeyInput,
                                        onValueChange = {
                                            recoveryKeyInput = it
                                            onClearError()
                                        },
                                        placeholder = "XXXX-XXXX-XXXX-XXXX-…"
                                    )
                                }

                                EditorialLabeledField(
                                    label = if (tab == AuthTab.RECOVER) "New password" else "Password",
                                    value = password,
                                    onValueChange = {
                                        password = it
                                        onClearError()
                                    },
                                    placeholder = if (tab == AuthTab.SIGN_UP || tab == AuthTab.RECOVER) {
                                        "At least ${VaultCrypto.MIN_NEW_PASSWORD_LENGTH} characters"
                                    } else {
                                        "Enter your password"
                                    },
                                    keyboardType = KeyboardType.Password,
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                            Icon(
                                                imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                                tint = colors.inkMuted
                                            )
                                        }
                                    }
                                )

                                if (!errorMessage.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = colors.destructiveSoft,
                                        border = BorderStroke(1.dp, colors.destructive.copy(alpha = 0.35f))
                                    ) {
                                        Text(
                                            text = errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.destructive,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp)
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = colors.success,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Notes are encrypted on your phone before syncing. Only your password opens them.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary
                                    )
                                }

                                if (isLoading) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = colors.accent,
                                            strokeWidth = 2.5.dp,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                } else {
                                    EditorialPrimaryButton(
                                        text = when (tab) {
                                            AuthTab.SIGN_UP -> "Create encrypted account"
                                            AuthTab.SIGN_IN -> "Unlock my notes"
                                            AuthTab.RECOVER -> "Reset password & unlock"
                                        },
                                        onClick = {
                                            when (tab) {
                                                AuthTab.SIGN_UP -> onSignUp(email, password)
                                                AuthTab.SIGN_IN -> onSignIn(email, password)
                                                AuthTab.RECOVER -> onRecoverAccount(email, recoveryKeyInput, password)
                                            }
                                        },
                                        enabled = email.isNotBlank() &&
                                            (if (tab == AuthTab.SIGN_IN) password.isNotBlank() else password.length >= VaultCrypto.MIN_NEW_PASSWORD_LENGTH) &&
                                            (tab != AuthTab.RECOVER || recoveryKeyInput.isNotBlank()),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                if (tab == AuthTab.SIGN_IN) {
                                    TextButton(
                                        onClick = {
                                            activeTab = AuthTab.RECOVER
                                            onClearError()
                                        },
                                        modifier = Modifier.align(Alignment.CenterHorizontally)
                                    ) {
                                        Text(
                                            text = "Forgot password? Use recovery key",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.inkSecondary
                                        )
                                    }
                                } else if (tab == AuthTab.RECOVER) {
                                    TextButton(
                                        onClick = {
                                            activeTab = AuthTab.SIGN_IN
                                            onClearError()
                                        },
                                        modifier = Modifier.align(Alignment.CenterHorizontally)
                                    ) {
                                        Text(
                                            text = "Back to sign in",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.inkSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Skip option for non-technical users who want to start right away
                if (!isUpgradingFromLocal) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EditorialSecondaryButton(
                            text = "Skip — save on this device",
                            onClick = onSkipForDeviceOnly,
                            enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Your notes stay private on this phone. You can add cloud backup anytime in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }

                // Subtle sync backend selector for self-hosted / Supabase
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { showServerDialog = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudQueue,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (settings.syncBackendType == SyncBackendType.SUPABASE) {
                                "Sync backend: Supabase"
                            } else {
                                "Sync server: ${settings.selfHostedUrl.removePrefix("http://").removePrefix("https://")}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                    }
                }
            }
        }
    }

    if (showServerDialog) {
        SyncBackendConfigDialog(
            settings = settings,
            onDismiss = { showServerDialog = false },
            onSave = { type, selfUrl, supaUrl, supaKey ->
                onSaveSyncConfig(type, selfUrl, supaUrl, supaKey)
                showServerDialog = false
            }
        )
    }
}

@Composable
private fun RecoveryKeyHandoffView(
    success: SignUpSuccess,
    onContinue: () -> Unit
) {
    val colors = EditorialTheme.colors
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    Spacer(Modifier.height(16.dp))

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.importantTone.container,
        border = BorderStroke(1.dp, colors.importantTone.border),
        modifier = Modifier.size(56.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = colors.importantTone.ink,
                modifier = Modifier.size(28.dp)
            )
        }
    }

    Text(
        text = "Save your safety recovery code",
        style = MaterialTheme.typography.displayMedium,
        color = colors.inkPrimary
    )

    Text(
        text = "Because your notes are encrypted so only you can read them, we cannot reset your password for you. Keep this code somewhere safe — like a photo or password manager.",
        style = MaterialTheme.typography.bodyLarge,
        color = colors.inkSecondary
    )

    if (success.migratedLocalNotesCount > 0) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colors.successSoft,
            border = BorderStroke(1.dp, colors.noteTone.border)
        ) {
            Text(
                text = "Moved and encrypted ${success.migratedLocalNotesCount} note${if (success.migratedLocalNotesCount == 1) "" else "s"} from this device into ${success.email}.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.success,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.paperSurface,
        border = BorderStroke(1.dp, colors.hairlineBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = success.recoveryKey,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 15.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                color = colors.inkPrimary,
                textAlign = TextAlign.Center
            )

            EditorialSecondaryButton(
                text = if (copied) "Copied to clipboard" else "Copy recovery code",
                leadingIcon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = ClipData.newPlainText("BetterNotes Recovery Key", success.recoveryKey).apply {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            description.extras = PersistableBundle().apply {
                                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                            }
                        }
                    }
                    cm?.setPrimaryClip(clip)
                    copied = true
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    Spacer(Modifier.height(6.dp))

    EditorialPrimaryButton(
        text = "I've saved it — open my notes",
        onClick = onContinue,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SegmentedAuthTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = EditorialTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(11.dp),
        color = if (selected) colors.paperSurface else colors.paperSurfaceVariant,
        border = if (selected) BorderStroke(1.dp, colors.hairlineBorder) else null
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) colors.inkPrimary else colors.inkSecondary
            )
        }
    }
}

@Composable
fun EditorialLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val colors = EditorialTheme.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.inkPrimary
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted
                )
            },
            singleLine = true,
            visualTransformation = visualTransformation,
            trailingIcon = trailingIcon,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.hairlineBorder,
                focusedContainerColor = colors.paperBackground.copy(alpha = 0.5f),
                unfocusedContainerColor = colors.paperBackground.copy(alpha = 0.5f),
                focusedTextColor = colors.inkPrimary,
                unfocusedTextColor = colors.inkPrimary,
                cursorColor = colors.accent
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun SyncBackendConfigDialog(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (SyncBackendType, String, String, String) -> Unit
) {
    val colors = EditorialTheme.colors
    var backend by remember { mutableStateOf(settings.syncBackendType) }
    var selfUrl by remember { mutableStateOf(settings.selfHostedUrl) }
    var supaUrl by remember { mutableStateOf(settings.supabaseUrl) }
    var supaKey by remember { mutableStateOf(settings.supabaseAnonKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paperSurface,
        title = {
            Text(
                text = "Cloud sync backend",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.inkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegmentedAuthTab(
                        label = "Built-in server",
                        selected = backend == SyncBackendType.SELF_HOSTED,
                        onClick = { backend = SyncBackendType.SELF_HOSTED },
                        modifier = Modifier.weight(1f)
                    )
                    SegmentedAuthTab(
                        label = "Supabase",
                        selected = backend == SyncBackendType.SUPABASE,
                        onClick = { backend = SyncBackendType.SUPABASE },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (backend == SyncBackendType.SELF_HOSTED) {
                    EditorialLabeledField(
                        label = "Server URL",
                        value = selfUrl,
                        onValueChange = { selfUrl = it },
                        placeholder = "https://notes.yourdomain.com"
                    )
                    Text(
                        text = "Enter your self-hosted BetterNotes HTTPS server URL. Use http://10.0.2.2:8787 for local emulator dev.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted
                    )
                } else {
                    EditorialLabeledField(
                        label = "Supabase Project URL",
                        value = supaUrl,
                        onValueChange = { supaUrl = it },
                        placeholder = "https://your-project.supabase.co"
                    )
                    EditorialLabeledField(
                        label = "Supabase Anon Key",
                        value = supaKey,
                        onValueChange = { supaKey = it },
                        placeholder = "eyJhbGciOi…"
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(backend, selfUrl, supaUrl, supaKey) }) {
                Text("Save", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.inkSecondary)
            }
        }
    )
}
