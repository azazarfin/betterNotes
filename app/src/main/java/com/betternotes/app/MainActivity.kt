package com.betternotes.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Spanned
import android.widget.Toast
import androidx.core.text.HtmlCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.betternotes.app.data.repository.VaultLockState
import com.betternotes.app.domain.model.NoteSourceType
import com.betternotes.app.ui.MainViewModel
import com.betternotes.app.ui.screens.AuthOnboardingScreen
import com.betternotes.app.ui.screens.HomeScreen
import com.betternotes.app.ui.screens.NoteEditorScreen
import com.betternotes.app.ui.screens.PdfReaderScreen
import com.betternotes.app.ui.screens.SettingsScreen
import com.betternotes.app.ui.screens.VaultLockScreen
import com.betternotes.app.ui.theme.BetterNotesTheme
import com.betternotes.app.ui.theme.EditorialTheme

private sealed class AppRoute {
    data object Home : AppRoute()
    data class Editor(val noteId: String) : AppRoute()
    data class PdfReader(val noteId: String) : AppRoute()
    data object Settings : AppRoute()
    data object UpgradeAccount : AppRoute()
}

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val lockState by viewModel.lockState.collectAsState()
            val syncStatus by viewModel.syncStatus.collectAsState()
            val notes by viewModel.notes.collectAsState()
            val folders by viewModel.folders.collectAsState()
            val authLoading by viewModel.authLoading.collectAsState()
            val authError by viewModel.authError.collectAsState()
            val signUpSuccess by viewModel.signUpSuccess.collectAsState()
            val pendingOpenNoteId by viewModel.pendingOpenNoteId.collectAsState()
            val toastMessage by viewModel.toastMessage.collectAsState()

            LaunchedEffect(toastMessage) {
                toastMessage?.let { msg ->
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    viewModel.consumeToast()
                }
            }

            BetterNotesTheme(themePreference = settings.themePreference) {
                BetterNotesRoot(
                    viewModel = viewModel,
                    settings = settings,
                    lockState = lockState,
                    syncStatus = syncStatus,
                    notes = notes,
                    folders = folders,
                    authLoading = authLoading,
                    authError = authError,
                    signUpSuccess = signUpSuccess,
                    pendingOpenNoteId = pendingOpenNoteId,
                    onPromptBiometric = { onSuccess -> showBiometricPrompt(onSuccess) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val sharedCharSeq = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
                val sharedText = sharedCharSeq?.toString()
                var sharedHtml = intent.getStringExtra(Intent.EXTRA_HTML_TEXT)
                if (sharedHtml.isNullOrBlank() && sharedCharSeq is Spanned) {
                    sharedHtml = runCatching {
                        HtmlCompat.toHtml(sharedCharSeq, HtmlCompat.TO_HTML_PARAGRAPH_LINES_INDIVIDUAL)
                    }.getOrNull()
                }
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) {
                    viewModel.handleIncomingFileUri(streamUri)
                } else if (!sharedText.isNullOrBlank() || !sharedHtml.isNullOrBlank()) {
                    viewModel.handleIncomingSharedText(sharedText.orEmpty(), sharedHtml)
                }
            }
            Intent.ACTION_VIEW -> {
                intent.data?.let { uri ->
                    viewModel.handleIncomingFileUri(uri)
                }
            }
        }
    }

    private fun showBiometricPrompt(onAuthenticated: () -> Unit) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(
                this,
                "Set up fingerprint or screen lock in Android Settings first.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onAuthenticated()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock BetterNotes")
            .setSubtitle("Confirm your identity to open your encrypted notes")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun BetterNotesRoot(
    viewModel: MainViewModel,
    settings: com.betternotes.app.data.local.AppSettings,
    lockState: VaultLockState,
    syncStatus: com.betternotes.app.data.repository.SyncStatus,
    notes: List<com.betternotes.app.domain.model.Note>,
    folders: List<com.betternotes.app.domain.model.Folder>,
    authLoading: Boolean,
    authError: String?,
    signUpSuccess: com.betternotes.app.data.repository.SignUpSuccess?,
    pendingOpenNoteId: String?,
    onPromptBiometric: (() -> Unit) -> Unit
) {
    val colors = EditorialTheme.colors
    var route by remember { mutableStateOf<AppRoute>(AppRoute.Home) }

    BackHandler(enabled = lockState is VaultLockState.Unlocked && route != AppRoute.Home) {
        route = AppRoute.Home
    }

    // Open newly imported or shared notes automatically once loaded
    LaunchedEffect(pendingOpenNoteId, notes) {
        val targetId = pendingOpenNoteId ?: return@LaunchedEffect
        val found = notes.firstOrNull { it.id == targetId } ?: return@LaunchedEffect
        viewModel.consumePendingOpenNoteId()
        route = if (found.sourceType == NoteSourceType.PDF) {
            AppRoute.PdfReader(found.id)
        } else {
            AppRoute.Editor(found.id)
        }
    }

    // Show Recovery Key screen immediately after sign up before entering Home
    if (signUpSuccess != null) {
        AuthOnboardingScreen(
            settings = settings,
            isUpgradingFromLocal = false,
            isLoading = authLoading,
            errorMessage = authError,
            signUpSuccess = signUpSuccess,
            onClearError = viewModel::clearAuthError,
            onSignUp = viewModel::signUp,
            onSignIn = viewModel::signIn,
            onRecoverAccount = viewModel::recoverAccount,
            onSkipForDeviceOnly = viewModel::continueWithoutAccount,
            onFinishRecoveryStep = {
                viewModel.finishRecoveryKeyStep()
                route = AppRoute.Home
            },
            onSaveSyncConfig = viewModel::saveSyncConfig
        )
        return
    }

    when (lockState) {
        VaultLockState.Loading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.paperBackground),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.accent)
            }
        }

        VaultLockState.Onboarding -> {
            AuthOnboardingScreen(
                settings = settings,
                isUpgradingFromLocal = false,
                isLoading = authLoading,
                errorMessage = authError,
                signUpSuccess = null,
                onClearError = viewModel::clearAuthError,
                onSignUp = viewModel::signUp,
                onSignIn = viewModel::signIn,
                onRecoverAccount = viewModel::recoverAccount,
                onSkipForDeviceOnly = viewModel::continueWithoutAccount,
                onFinishRecoveryStep = {},
                onSaveSyncConfig = viewModel::saveSyncConfig
            )
        }

        is VaultLockState.Locked -> {
            VaultLockScreen(
                email = lockState.email,
                biometricAvailable = lockState.biometricAvailable,
                isLoading = authLoading,
                errorMessage = authError,
                onClearError = viewModel::clearAuthError,
                onUnlockWithPassword = viewModel::unlockWithPassword,
                onRecoverWithKey = { recoveryKey, newPassword ->
                    viewModel.recoverAccount(lockState.email, recoveryKey, newPassword)
                },
                onRequestBiometricUnlock = {
                    onPromptBiometric { viewModel.onBiometricAuthenticated() }
                },
                onSignOut = viewModel::signOut
            )
        }

        is VaultLockState.Unlocked -> {
            when (val current = route) {
                AppRoute.Home -> {
                    HomeScreen(
                        notes = notes,
                        folders = folders,
                        isDeviceOnly = lockState.isDeviceOnly,
                        syncStatus = syncStatus,
                        onCreateNewNote = {
                            val id = viewModel.createNewNote()
                            route = AppRoute.Editor(id)
                        },
                        onSmartPasteNewNote = viewModel::createNoteFromSmartPaste,
                        onImportDocumentUri = viewModel::importDocument,
                        onOpenNote = { note ->
                            route = if (note.sourceType == NoteSourceType.PDF) {
                                AppRoute.PdfReader(note.id)
                            } else {
                                AppRoute.Editor(note.id)
                            }
                        },
                        onTogglePin = viewModel::togglePin,
                        onMoveToTrash = viewModel::moveToTrash,
                        onRestoreFromTrash = viewModel::restoreFromTrash,
                        onDeletePermanently = viewModel::deletePermanently,
                        onCreateFolder = viewModel::createFolder,
                        onSyncNow = viewModel::syncNow,
                        onOpenSettings = { route = AppRoute.Settings },
                        onUpgradeToAccount = {
                            viewModel.clearAuthError()
                            route = AppRoute.UpgradeAccount
                        }
                    )
                }

                is AppRoute.Editor -> {
                    val activeNote = notes.firstOrNull { it.id == current.noteId }
                    if (activeNote == null) {
                        // Still writing newly created note to encrypted Room DB
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colors.paperBackground),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.accent)
                        }
                    } else {
                        NoteEditorScreen(
                            note = activeNote,
                            folders = folders,
                            isAccountEncrypted = !lockState.isDeviceOnly,
                            showKeyboardCueHint = settings.showKeyboardCueHint,
                            readingSettings = settings.readingSettings,
                            webImagePastePreference = settings.webImagePastePreference,
                            onUpdateReadingSettings = viewModel::updateReadingSettings,
                            onUpdateWebImagePastePreference = viewModel::setWebImagePastePreference,
                            onDownloadWebImage = viewModel::downloadWebImage,
                            onDownloadMissingWebImages = viewModel::downloadMissingWebImages,
                            onDismissCueHint = viewModel::dismissCueHint,
                            onSaveNote = viewModel::saveNote,
                            onAttachImage = viewModel::attachImage,
                            onMoveToTrash = { note ->
                                viewModel.moveToTrash(note)
                                route = AppRoute.Home
                            },
                            onBack = { route = AppRoute.Home }
                        )
                    }
                }

                is AppRoute.PdfReader -> {
                    val activeNote = notes.firstOrNull { it.id == current.noteId }
                    if (activeNote == null) {
                        route = AppRoute.Home
                    } else {
                        PdfReaderScreen(
                            note = activeNote,
                            onSaveNote = viewModel::saveNote,
                            onExtractToEditableNote = { path, title ->
                                viewModel.extractPdfToEditableNote(path, title)
                            },
                            onMoveToTrash = { note ->
                                viewModel.moveToTrash(note)
                                route = AppRoute.Home
                            },
                            onBack = { route = AppRoute.Home }
                        )
                    }
                }

                AppRoute.Settings -> {
                    SettingsScreen(
                        settings = settings,
                        isDeviceOnly = lockState.isDeviceOnly,
                        accountEmail = lockState.email,
                        syncStatus = syncStatus,
                        onSetTheme = viewModel::setThemePreference,
                        onSetWebImagePastePreference = viewModel::setWebImagePastePreference,
                        onToggleBiometrics = { enable ->
                            if (enable) {
                                onPromptBiometric { viewModel.setBiometricUnlock(true) }
                            } else {
                                viewModel.setBiometricUnlock(false)
                            }
                        },
                        onSyncNow = viewModel::syncNow,
                        onLockNow = {
                            route = AppRoute.Home
                            viewModel.lockVault()
                        },
                        onSignOut = {
                            route = AppRoute.Home
                            viewModel.signOut()
                        },
                        onUpgradeToAccount = {
                            viewModel.clearAuthError()
                            route = AppRoute.UpgradeAccount
                        },
                        onSaveSyncConfig = viewModel::saveSyncConfig,
                        onTestServerConnection = viewModel::testServerConnection,
                        onBack = { route = AppRoute.Home }
                    )
                }

                AppRoute.UpgradeAccount -> {
                    AuthOnboardingScreen(
                        settings = settings,
                        isUpgradingFromLocal = true,
                        isLoading = authLoading,
                        errorMessage = authError,
                        signUpSuccess = null,
                        onClearError = viewModel::clearAuthError,
                        onSignUp = viewModel::signUp,
                        onSignIn = { email, pwd ->
                            viewModel.signIn(email, pwd) { route = AppRoute.Home }
                        },
                        onRecoverAccount = { e, k, p ->
                            viewModel.recoverAccount(e, k, p) { route = AppRoute.Home }
                        },
                        onSkipForDeviceOnly = { route = AppRoute.Home },
                        onFinishRecoveryStep = { route = AppRoute.Home },
                        onSaveSyncConfig = viewModel::saveSyncConfig,
                        onCancelUpgrade = { route = AppRoute.Home }
                    )
                }
            }
        }
    }
}
