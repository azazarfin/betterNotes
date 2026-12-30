package com.betternotes.app.ui

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.betternotes.app.BetterNotesApp
import com.betternotes.app.data.local.AppSettings
import com.betternotes.app.data.local.ReadingSettings
import com.betternotes.app.data.repository.SignUpSuccess
import com.betternotes.app.data.repository.SyncStatus
import com.betternotes.app.data.repository.VaultLockState
import com.betternotes.app.data.sync.SelfHostedSyncBackend
import com.betternotes.app.data.sync.SupabaseSyncBackend
import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.Folder
import com.betternotes.app.domain.model.Note
import com.betternotes.app.domain.model.NoteBlock
import com.betternotes.app.domain.model.NoteColorLabel
import com.betternotes.app.domain.model.NoteSourceType
import com.betternotes.app.domain.model.NoteWebImageMode
import com.betternotes.app.domain.model.SyncBackendType
import com.betternotes.app.domain.model.ThemePreference
import com.betternotes.app.domain.model.WebImagePastePreference
import com.betternotes.app.domain.parser.AiSmartPasteParser
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.crypto.Cipher

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BetterNotesApp
    private val repo = app.vaultRepository
    private val settingsStore = app.settingsStore
    private val importer get() = app.documentImporter
    private val webImageDownloader get() = app.webImageDownloader

    val lockState: StateFlow<VaultLockState> = repo.lockState
    val syncStatus: StateFlow<SyncStatus> = repo.syncStatus
    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    val notes: StateFlow<List<Note>> = repo.observeAllNotes().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val folders: StateFlow<List<Folder>> = repo.observeFolders().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private val _authLoading = MutableStateFlow(false)
    val authLoading: StateFlow<Boolean> = _authLoading.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _signUpSuccess = MutableStateFlow<SignUpSuccess?>(null)
    val signUpSuccess: StateFlow<SignUpSuccess?> = _signUpSuccess.asStateFlow()

    private val _pendingOpenNoteId = MutableStateFlow<String?>(null)
    val pendingOpenNoteId: StateFlow<String?> = _pendingOpenNoteId.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var pendingSharedText: String? = null
    private var pendingSharedHtml: String? = null
    private var pendingSharedUri: Uri? = null
    private var debouncedSyncJob: Job? = null

    init {
        viewModelScope.launch {
            repo.initializeSession()
            processQueuedExternalIntentsIfUnlocked()
        }
    }

    fun onAppBackgrounded() {
        repo.onAppBackgrounded()
        // Flush any pending debounced cloud sync promptly before the app goes idle
        if (debouncedSyncJob?.isActive == true) {
            debouncedSyncJob?.cancel()
            scheduleCloudSync(immediate = true)
        }
    }

    fun onAppForegrounded() {
        viewModelScope.launch {
            repo.onAppForegrounded()
        }
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun consumePendingOpenNoteId(): String? {
        val id = _pendingOpenNoteId.value
        _pendingOpenNoteId.value = null
        return id
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun continueWithoutAccount() {
        viewModelScope.launch {
            runCatching {
                repo.continueWithoutAccount()
                seedStarterWelcomeNoteIfEmpty()
                processQueuedExternalIntentsIfUnlocked()
            }.onFailure { e ->
                _authError.value = e.message ?: "Could not initialize local encrypted vault."
            }
        }
    }

    fun signUp(email: String, password: String) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            runCatching { repo.signUp(email, password) }
                .onSuccess { success ->
                    _signUpSuccess.value = success
                    seedStarterWelcomeNoteIfEmpty()
                }
                .onFailure { e ->
                    _authError.value = e.message ?: "Could not create account."
                }
            _authLoading.value = false
        }
    }

    fun finishRecoveryKeyStep() {
        _signUpSuccess.value = null
        viewModelScope.launch { processQueuedExternalIntentsIfUnlocked() }
    }

    fun signIn(email: String, password: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            runCatching { repo.signIn(email, password) }
                .onSuccess {
                    onSuccess()
                    processQueuedExternalIntentsIfUnlocked()
                }
                .onFailure { e ->
                    _authError.value = e.message ?: "Incorrect email or password."
                }
            _authLoading.value = false
        }
    }

    fun unlockWithPassword(password: String) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            runCatching { repo.unlockWithPassword(password) }
                .onSuccess { processQueuedExternalIntentsIfUnlocked() }
                .onFailure { e -> _authError.value = e.message ?: "Incorrect password." }
            _authLoading.value = false
        }
    }

    fun createBiometricEncryptCipher(): Cipher? = repo.createBiometricEncryptCipher()

    fun createBiometricDecryptCipher(): Cipher? = repo.createBiometricDecryptCipher()

    fun onBiometricAuthenticated(authenticatedCipher: Cipher) {
        viewModelScope.launch {
            val ok = repo.unlockAfterBiometricSuccess(authenticatedCipher)
            if (ok) {
                processQueuedExternalIntentsIfUnlocked()
            } else {
                _authError.value = "Enter your password once to re-enable fingerprint unlock."
            }
        }
    }

    fun recoverAccount(email: String, recoveryKey: String, newPassword: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            runCatching { repo.recoverAccountWithKey(email, recoveryKey, newPassword) }
                .onSuccess {
                    onSuccess()
                    processQueuedExternalIntentsIfUnlocked()
                }
                .onFailure { e -> _authError.value = e.message ?: "Recovery failed." }
            _authLoading.value = false
        }
    }

    fun lockVault() {
        debouncedSyncJob?.cancel()
        viewModelScope.launch { repo.lockVault() }
    }

    fun signOut() {
        debouncedSyncJob?.cancel()
        viewModelScope.launch { repo.signOut() }
    }

    fun setBiometricUnlock(enabled: Boolean, authenticatedCipher: Cipher? = null) {
        viewModelScope.launch { repo.setBiometricUnlock(enabled, authenticatedCipher) }
    }

    fun setThemePreference(pref: ThemePreference) {
        viewModelScope.launch { settingsStore.setThemePreference(pref) }
    }

    fun dismissCueHint() {
        viewModelScope.launch { settingsStore.dismissKeyboardCueHint() }
    }

    fun updateReadingSettings(readingSettings: ReadingSettings) {
        viewModelScope.launch { settingsStore.setReadingSettings(readingSettings) }
    }

    fun setWebImagePastePreference(pref: WebImagePastePreference) {
        viewModelScope.launch { settingsStore.setWebImagePastePreference(pref) }
    }

    suspend fun downloadWebImage(url: String): Result<String> =
        webImageDownloader.downloadToLocalFile(url)

    suspend fun downloadMissingWebImages(
        blocks: List<NoteBlock>,
        onImageLoaded: (blockId: String, localPath: String) -> Unit,
        onImageFailed: (blockId: String, errorMessage: String) -> Unit
    ) {
        webImageDownloader.downloadMissingImages(
            blocks = blocks,
            onImageLoaded = onImageLoaded,
            onImageFailed = onImageFailed
        )
    }

    fun saveSyncConfig(
        backendType: SyncBackendType,
        selfHostedUrl: String,
        supabaseUrl: String,
        supabaseAnonKey: String
    ) {
        viewModelScope.launch {
            settingsStore.setSyncBackendConfig(backendType, selfHostedUrl, supabaseUrl, supabaseAnonKey)
        }
    }

    suspend fun testServerConnection(): Boolean {
        val s = settingsStore.current()
        val backend = when (s.syncBackendType) {
            SyncBackendType.SELF_HOSTED -> SelfHostedSyncBackend(s.selfHostedUrl)
            SyncBackendType.SUPABASE -> SupabaseSyncBackend(s.supabaseUrl, s.supabaseAnonKey)
        }
        return backend.healthCheck()
    }

    fun syncNow() {
        debouncedSyncJob?.cancel()
        viewModelScope.launch { repo.syncNow() }
    }

    fun createNewNote(): String {
        val newNote = Note()
        viewModelScope.launch {
            repo.saveNote(newNote)
            scheduleCloudSync(immediate = false)
        }
        return newNote.id
    }

    fun createNoteFromSmartPaste(plain: String, html: String?) {
        viewModelScope.launch {
            val parsed = AiSmartPasteParser.parseClipboard(plain, html)
            val title = parsed.suggestedTitle ?: "AI Note"
            val bodyBlocks = parsed.blocks.let { list ->
                val first = list.firstOrNull()
                if (first is NoteBlock.Heading && first.text == parsed.suggestedTitle) list.drop(1) else list
            }
            val pref = settingsStore.current().webImagePastePreference
            val webImageMode = if (parsed.hasWebImages) {
                when (pref) {
                    WebImagePastePreference.ASK -> NoteWebImageMode.PENDING
                    WebImagePastePreference.ALWAYS_LOAD -> NoteWebImageMode.SHOW
                    WebImagePastePreference.ALWAYS_HIDE -> NoteWebImageMode.HIDE
                }
            } else {
                NoteWebImageMode.SHOW
            }
            val note = Note(
                title = title,
                blocks = bodyBlocks + NoteBlock.Paragraph(),
                sourceType = if (parsed.isRichFormatted) NoteSourceType.AI_PASTE else NoteSourceType.MANUAL,
                webImageMode = webImageMode
            )
            val saved = repo.saveNote(note)
            _pendingOpenNoteId.value = saved.id
            _toastMessage.value = parsed.summaryLabel
            scheduleCloudSync(immediate = true)
        }
    }

    fun importDocument(uri: Uri) {
        if (!uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) {
            _toastMessage.value = "Blocked unsafe file link. Open files via Android's document picker."
            return
        }
        viewModelScope.launch {
            val pref = settingsStore.current().webImagePastePreference
            runCatching { importer.importFromUri(uri, pref) }
                .onSuccess { imported ->
                    val saved = repo.saveNote(imported)
                    _pendingOpenNoteId.value = saved.id
                    _toastMessage.value = "Opened ${imported.sourceFileName ?: imported.title}"
                    scheduleCloudSync(immediate = true)
                }
                .onFailure { e ->
                    _toastMessage.value = e.message ?: "Could not open that file."
                }
        }
    }

    fun extractPdfToEditableNote(pdfPath: String, title: String) {
        viewModelScope.launch {
            runCatching { importer.extractPdfToEditableNote(pdfPath, title) }
                .onSuccess { extracted ->
                    val saved = repo.saveNote(extracted)
                    _pendingOpenNoteId.value = saved.id
                    _toastMessage.value = "Extracted PDF into an editable note"
                    scheduleCloudSync(immediate = true)
                }
                .onFailure { e ->
                    _toastMessage.value = e.message ?: "Could not extract text from PDF."
                }
        }
    }

    suspend fun attachImage(uri: Uri): String = importer.copyImageToAppStorage(uri)

    fun saveNote(note: Note, syncImmediately: Boolean = false) {
        viewModelScope.launch {
            repo.saveNote(note)
            scheduleCloudSync(immediate = syncImmediately)
        }
    }

    fun togglePin(note: Note) {
        saveNote(note.copy(isPinned = !note.isPinned), syncImmediately = true)
    }

    fun moveToTrash(note: Note) {
        saveNote(note.copy(isTrashed = true, isPinned = false, trashedAt = System.currentTimeMillis()), syncImmediately = true)
    }

    fun restoreFromTrash(note: Note) {
        saveNote(note.copy(isTrashed = false, trashedAt = null), syncImmediately = true)
    }

    fun deletePermanently(note: Note) {
        viewModelScope.launch {
            repo.deleteNotePermanently(note)
            scheduleCloudSync(immediate = true)
        }
    }

    fun createFolder(name: String, color: NoteColorLabel) {
        viewModelScope.launch {
            repo.saveFolder(Folder(name = name, colorLabel = color))
            scheduleCloudSync(immediate = true)
        }
    }

    fun handleIncomingSharedText(text: String, html: String? = null) {
        if (lockState.value is VaultLockState.Unlocked) {
            createNoteFromSmartPaste(text, html)
        } else {
            pendingSharedText = text
            pendingSharedHtml = html
        }
    }

    fun handleIncomingFileUri(uri: Uri) {
        if (!uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) {
            _toastMessage.value = "Blocked unsafe file link. Open files via Android's document picker."
            return
        }
        if (lockState.value is VaultLockState.Unlocked) {
            importDocument(uri)
        } else {
            pendingSharedUri = uri
        }
    }

    private suspend fun processQueuedExternalIntentsIfUnlocked() {
        if (lockState.value !is VaultLockState.Unlocked) return
        if (pendingSharedText != null || pendingSharedHtml != null) {
            val text = pendingSharedText.orEmpty()
            val html = pendingSharedHtml
            pendingSharedText = null
            pendingSharedHtml = null
            createNoteFromSmartPaste(text, html)
        }
        pendingSharedUri?.let { uri ->
            pendingSharedUri = null
            importDocument(uri)
        }
    }

    /**
     * Coalesces rapid autosave writes into a single cloud sync after [CLOUD_SYNC_DEBOUNCE_MS]
     * so typing doesn't hammer cellular radios or spawn overlapping sync requests.
     */
    private fun scheduleCloudSync(immediate: Boolean) {
        val state = lockState.value as? VaultLockState.Unlocked ?: return
        if (state.isDeviceOnly) return
        debouncedSyncJob?.cancel()
        debouncedSyncJob = viewModelScope.launch {
            if (!immediate) {
                delay(CLOUD_SYNC_DEBOUNCE_MS)
            }
            repo.syncNow()
        }
    }

    private suspend fun seedStarterWelcomeNoteIfEmpty() {
        val existing = repo.observeAllNotes().first()
        if (existing.isNotEmpty()) return
        val welcomeNote = Note(
            title = "Welcome to BetterNotes",
            isPinned = true,
            sourceType = NoteSourceType.AI_PASTE,
            blocks = listOf(
                NoteBlock.Paragraph(
                    text = "Copy any reply from **ChatGPT**, **Claude**, or **Gemini** and tap **Smart paste** — headings, tables, math, and lists format themselves cleanly with zero messy symbols."
                ),
                NoteBlock.Heading(level = 2, text = "Automatic keyboard annotations"),
                NoteBlock.Paragraph(
                    text = "Just type a natural cue at the start of any line and keep writing:"
                ),
                NoteBlock.Annotation(
                    kind = AnnotationKind.NOTE,
                    text = "Type \"Note: \" or \"// \" to turn a thought into a calm sage note card."
                ),
                NoteBlock.Annotation(
                    kind = AnnotationKind.IMPORTANT,
                    text = "Type \"Important: \" or \"! \" to highlight something you cannot miss."
                ),
                NoteBlock.Annotation(
                    kind = AnnotationKind.TIP,
                    text = "Import any Markdown (.md), Word (.docx), or PDF file using the Import button on the home screen."
                ),
                NoteBlock.Heading(level = 2, text = "Clean AI tables & readable math"),
                NoteBlock.Table(
                    headers = listOf("You type or paste", "BetterNotes turns it into"),
                    rows = listOf(
                        listOf("ChatGPT / Claude reply", "Clean headings, tables, code cards"),
                        listOf("Todo: Call dentist", "A tappable checklist item"),
                        listOf("PDF or Word file", "Instant readable & annotated document")
                    )
                ),
                NoteBlock.MathFormula(latex = "E = \\frac{1}{2}mv^2 + mgh"),
                NoteBlock.ChecklistItem(text = "Try pasting a ChatGPT or Gemini answer right below", checked = false),
                NoteBlock.Paragraph()
            )
        )
        repo.saveNote(welcomeNote)
    }

    companion object {
        private const val CLOUD_SYNC_DEBOUNCE_MS = 3_000L
    }
}
