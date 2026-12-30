package com.betternotes.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.betternotes.app.data.crypto.VaultCrypto
import com.betternotes.app.ui.components.EditorialPrimaryButton
import com.betternotes.app.ui.components.EditorialSecondaryButton
import com.betternotes.app.ui.theme.EditorialTheme

@Composable
fun VaultLockScreen(
    email: String,
    biometricAvailable: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    onClearError: () -> Unit,
    onUnlockWithPassword: (String) -> Unit,
    onRecoverWithKey: (String, String) -> Unit,
    onRequestBiometricUnlock: () -> Unit,
    onSignOut: () -> Unit
) {
    val colors = EditorialTheme.colors
    var password by remember { mutableStateOf("") }
    var recoveryKey by remember { mutableStateOf("") }
    var recoveryMode by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.paperBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.paperSurface,
                border = BorderStroke(1.dp, colors.hairlineBorder),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (recoveryMode) Icons.Rounded.Key else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Text(
                text = if (recoveryMode) "Recover your vault" else "Your notes are locked",
                style = MaterialTheme.typography.displayMedium,
                color = colors.inkPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = email,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkSecondary
            )

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.paperSurface,
                border = BorderStroke(1.dp, colors.hairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (recoveryMode) {
                        EditorialLabeledField(
                            label = "Saved recovery key",
                            value = recoveryKey,
                            onValueChange = {
                                recoveryKey = it
                                onClearError()
                            },
                            placeholder = "XXXX-XXXX-XXXX-XXXX-…"
                        )
                    }

                    EditorialLabeledField(
                        label = if (recoveryMode) "New password" else "Account password",
                        value = password,
                        onValueChange = {
                            password = it
                            onClearError()
                        },
                        placeholder = if (recoveryMode) "At least ${VaultCrypto.MIN_NEW_PASSWORD_LENGTH} characters" else "Enter password to decrypt",
                        keyboardType = KeyboardType.Password,
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { visible = !visible }) {
                                Icon(
                                    imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (visible) "Hide password" else "Show password",
                                    tint = colors.inkMuted
                                )
                            }
                        }
                    )

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.destructiveSoft
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.destructive,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp)
                            )
                        }
                    }

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(26.dp))
                        }
                    } else if (recoveryMode) {
                        EditorialPrimaryButton(
                            text = "Reset password & unlock",
                            onClick = { onRecoverWithKey(recoveryKey, password) },
                            enabled = recoveryKey.isNotBlank() && password.length >= VaultCrypto.MIN_NEW_PASSWORD_LENGTH,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        EditorialPrimaryButton(
                            text = "Unlock vault",
                            onClick = { onUnlockWithPassword(password) },
                            enabled = password.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (!recoveryMode && biometricAvailable) {
                        EditorialSecondaryButton(
                            text = "Unlock with fingerprint",
                            leadingIcon = Icons.Rounded.Fingerprint,
                            onClick = onRequestBiometricUnlock,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    TextButton(
                        onClick = {
                            recoveryMode = !recoveryMode
                            password = ""
                            onClearError()
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = if (recoveryMode) "Back to password unlock" else "Forgot password? Use recovery key",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onSignOut) {
                Text(
                    text = "Switch account or sign out",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.inkMuted
                )
            }
        }
    }
}
