package com.betternotes.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.betternotes.app.data.local.ReadingSettings
import com.betternotes.app.domain.io.NoteExporter
import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.Folder
import com.betternotes.app.domain.model.Note
import com.betternotes.app.domain.model.NoteBlock
import com.betternotes.app.domain.model.NoteColorLabel
import com.betternotes.app.domain.model.NoteSourceType
import com.betternotes.app.domain.model.NoteWebImageMode
import com.betternotes.app.domain.model.WebImagePastePreference
import com.betternotes.app.domain.parser.AiSmartPasteParser
import com.betternotes.app.domain.parser.ClipboardRichTextExtractor
import com.betternotes.app.domain.parser.KeyboardCueDetector
import com.betternotes.app.ui.components.AnnotationKindChip
import com.betternotes.app.ui.components.EditorialCodeCard
import com.betternotes.app.ui.components.EditorialPrimaryButton
import com.betternotes.app.ui.components.EditorialSecondaryButton
import com.betternotes.app.ui.components.EditorialTableCard
import com.betternotes.app.ui.components.MathFormulaCard
import com.betternotes.app.ui.components.PaperTextureOverlay
import com.betternotes.app.ui.components.RichInlineTextFormatter
import com.betternotes.app.ui.components.SourceTypePill
import com.betternotes.app.ui.components.annotationIcon
import com.betternotes.app.ui.theme.EditorialTheme
import com.betternotes.app.ui.theme.NewsreaderFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private val INLINE_ITALIC_REGEX = Regex("""\*[^\s*](?:[^*\n]*?[^\s*])?\*""")

private fun TextStyle.scaled(factor: Float): TextStyle =
    copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    note: Note,
    folders: List<Folder>,
    isAccountEncrypted: Boolean,
    showKeyboardCueHint: Boolean,
    readingSettings: ReadingSettings,
    webImagePastePreference: WebImagePastePreference,
    onUpdateReadingSettings: (ReadingSettings) -> Unit,
    onUpdateWebImagePastePreference: (WebImagePastePreference) -> Unit,
    onDownloadWebImage: suspend (String) -> Result<String>,
    onDownloadMissingWebImages: suspend (List<NoteBlock>, (String, String) -> Unit, (String, String) -> Unit) -> Unit,
    onDismissCueHint: () -> Unit,
    onSaveNote: (Note) -> Unit,
    onAttachImage: suspend (android.net.Uri) -> String,
    onMoveToTrash: (Note) -> Unit,
    onBack: () -> Unit
) {
    val colors = EditorialTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var draft by remember(note.id) { mutableStateOf(note) }
    var focusedBlockId by remember(note.id) { mutableStateOf<String?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showStyleSheet by remember { mutableStateOf(false) }
    var showReadingSheet by remember { mutableStateOf(false) }
    var showAnnotationPicker by remember { mutableStateOf(false) }
    var showWebImagesPrompt by remember(note.id) {
        mutableStateOf(note.hasWebImages && note.webImageMode == NoteWebImageMode.PENDING)
    }
    var loadingImageIds by remember(note.id) { mutableStateOf<Set<String>>(emptySet()) }
    var failedImageErrors by remember(note.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var previewImageBlock by remember(note.id) { mutableStateOf<NoteBlock.Image?>(null) }
    var activeDownloadJob by remember(note.id) { mutableStateOf<Job?>(null) }
    var undoSnapshot by remember { mutableStateOf<Note?>(null) }
    var hasPendingChanges by remember { mutableStateOf(false) }
    // Local live reading settings for zero-disk-write 60-120fps slider dragging; persisted on finish
    var liveReadingSettings by remember(readingSettings) { mutableStateOf(readingSettings) }

    val textScale = liveReadingSettings.textScale

    val latestDraft by rememberUpdatedState(draft)
    val latestDirty by rememberUpdatedState(hasPendingChanges)
    val latestOnSave by rememberUpdatedState(onSaveNote)
    val latestWebImagePref by rememberUpdatedState(webImagePastePreference)

    fun updateDraft(transform: (Note) -> Note) {
        draft = transform(draft)
        hasPendingChanges = true
    }

    // Automatically upgrade legacy v1.0.0 notes that contain raw `![alt](https://...)` paragraphs
    // or `1\.` escaped headings so existing notes fix themselves cleanly the moment they are opened!
    LaunchedEffect(note.id) {
        val upgraded = AiSmartPasteParser.upgradeLegacyBlocksIfNeeded(draft.blocks)
        if (upgraded != null) {
            val discoveredNewWebImages = upgraded.any { it is NoteBlock.Image && it.isWebImage } && !draft.hasWebImages
            val nextMode = if (discoveredNewWebImages) {
                when (latestWebImagePref) {
                    WebImagePastePreference.ASK -> NoteWebImageMode.PENDING
                    WebImagePastePreference.ALWAYS_LOAD -> NoteWebImageMode.SHOW
                    WebImagePastePreference.ALWAYS_HIDE -> NoteWebImageMode.HIDE
                }
            } else {
                draft.webImageMode
            }
            updateDraft { it.copy(blocks = upgraded, webImageMode = nextMode) }
            if (discoveredNewWebImages && nextMode == NoteWebImageMode.PENDING) {
                showWebImagesPrompt = true
            }
        }
    }

    // Download any missing web images when this note's web images are set to SHOW,
    // without cancelling in-flight downloads as individual images finish and update draft.
    LaunchedEffect(draft.id, draft.webImageMode, draft.webImageCount) {
        if (draft.webImageMode != NoteWebImageMode.SHOW) return@LaunchedEffect
        val toDownload = withContext(Dispatchers.IO) {
            draft.blocks.filterIsInstance<NoteBlock.Image>().filter { img ->
                img.isWebImage &&
                    (img.localPath.isBlank() || !File(img.localPath).exists()) &&
                    img.id !in loadingImageIds &&
                    !failedImageErrors.containsKey(img.id)
            }
        }
        if (toDownload.isEmpty()) return@LaunchedEffect
        val ids = toDownload.map { it.id }.toSet()
        loadingImageIds = loadingImageIds + ids
        activeDownloadJob = scope.launch {
            try {
                onDownloadMissingWebImages(
                    toDownload,
                    { blockId, localPath ->
                        loadingImageIds = loadingImageIds - blockId
                        failedImageErrors = failedImageErrors - blockId
                        updateDraft { cur ->
                            val updatedBlocks = cur.blocks.map { blk ->
                                if (blk is NoteBlock.Image && blk.id == blockId) {
                                    blk.copy(localPath = localPath)
                                } else blk
                            }
                            cur.copy(blocks = updatedBlocks)
                        }
                    },
                    { blockId, err ->
                        loadingImageIds = loadingImageIds - blockId
                        failedImageErrors = failedImageErrors + (blockId to err)
                    }
                )
            } finally {
                loadingImageIds = loadingImageIds - ids
            }
        }
    }

    // Auto-save smoothly after 450ms of typing pause
    LaunchedEffect(draft, hasPendingChanges) {
        if (hasPendingChanges) {
            delay(450)
            onSaveNote(draft)
            hasPendingChanges = false
        }
    }

    // Flush any pending keystrokes safely with up-to-date state if user leaves before debounce finishes
    DisposableEffect(Unit) {
        onDispose {
            if (latestDirty) {
                latestOnSave(latestDraft)
            }
        }
    }

    fun applyWebImageChoice(loadImages: Boolean, rememberChoice: Boolean) {
        showWebImagesPrompt = false
        val nextMode = if (loadImages) NoteWebImageMode.SHOW else NoteWebImageMode.HIDE
        if (loadImages) {
            failedImageErrors = emptyMap()
        } else {
            activeDownloadJob?.cancel()
            activeDownloadJob = null
            loadingImageIds = emptySet()
        }
        updateDraft { it.copy(webImageMode = nextMode) }
        if (rememberChoice) {
            onUpdateWebImagePastePreference(
                if (loadImages) WebImagePastePreference.ALWAYS_LOAD else WebImagePastePreference.ALWAYS_HIDE
            )
            scope.launch {
                snackbarHostState.showSnackbar(
                    if (loadImages) "Saved — web images will load automatically (changeable in Settings)."
                    else "Saved — pasted web images will stay hidden (changeable in Settings)."
                )
            }
        }
    }

    fun retrySingleWebImage(block: NoteBlock.Image) {
        if (!block.isWebImage) return
        failedImageErrors = failedImageErrors - block.id
        loadingImageIds = loadingImageIds + block.id
        scope.launch {
            val result = onDownloadWebImage(block.remoteUrl)
            loadingImageIds = loadingImageIds - block.id
            result.onSuccess { localPath ->
                updateDraft { cur ->
                    val nextBlocks = cur.blocks.map { blk ->
                        if (blk is NoteBlock.Image && blk.id == block.id) {
                            blk.copy(localPath = localPath)
                        } else blk
                    }
                    cur.copy(blocks = nextBlocks)
                }
            }.onFailure { err ->
                failedImageErrors = failedImageErrors + (block.id to (err.message ?: "Couldn't load image"))
            }
        }
    }

    fun flushAndBack() {
        if (hasPendingChanges) {
            onSaveNote(draft)
            hasPendingChanges = false
        }
        onBack()
    }

    BackHandler {
        flushAndBack()
    }

    fun removeBlockAt(index: Int) {
        updateDraft { cur ->
            val list = cur.blocks.toMutableList()
            if (index !in list.indices) return@updateDraft cur
            list.removeAt(index)
            if (list.isEmpty()) list.add(NoteBlock.Paragraph())
            cur.copy(blocks = list)
        }
        focusedBlockId = draft.blocks.getOrNull((index - 1).coerceAtLeast(0))?.id
    }

    fun insertSmartPasteFromClipboard() {
        val extracted = ClipboardRichTextExtractor.extract(context)
        if (extracted == null) {
            scope.launch { snackbarHostState.showSnackbar("Clipboard has no text to paste.") }
            return
        }
        val plain = extracted.plainText
        val html = extracted.htmlText

        val previous = draft
        val parsed = AiSmartPasteParser.parseClipboard(plain, html)
        val promoteTitle = draft.title.isBlank() && !parsed.suggestedTitle.isNullOrBlank()
        val pasteBlocks = if (promoteTitle) {
            val first = parsed.blocks.firstOrNull()
            if (first is NoteBlock.Heading && first.text == parsed.suggestedTitle) {
                parsed.blocks.drop(1)
            } else parsed.blocks
        } else parsed.blocks

        val insertIndex = draft.blocks.indexOfFirst { it.id == focusedBlockId }
            .let { if (it >= 0) it else draft.blocks.lastIndex }

        val updatedBlocks = draft.blocks.toMutableList()
        val targetBlock = updatedBlocks.getOrNull(insertIndex)
        if (targetBlock is NoteBlock.Paragraph && targetBlock.text.isBlank()) {
            updatedBlocks.removeAt(insertIndex)
            updatedBlocks.addAll(insertIndex, pasteBlocks)
        } else {
            updatedBlocks.addAll((insertIndex + 1).coerceAtMost(updatedBlocks.size), pasteBlocks)
        }
        if (updatedBlocks.lastOrNull() !is NoteBlock.Paragraph) {
            updatedBlocks.add(NoteBlock.Paragraph())
        }

        val newTitle = if (promoteTitle) parsed.suggestedTitle.orEmpty() else draft.title
        val nextWebImageMode = if (parsed.hasWebImages) {
            when (latestWebImagePref) {
                WebImagePastePreference.ASK -> NoteWebImageMode.PENDING
                WebImagePastePreference.ALWAYS_LOAD -> NoteWebImageMode.SHOW
                WebImagePastePreference.ALWAYS_HIDE -> NoteWebImageMode.HIDE
            }
        } else {
            draft.webImageMode
        }

        undoSnapshot = previous
        focusedBlockId = null // Immediately show rich formatted bold/headings/tables instead of raw syntax
        updateDraft {
            it.copy(
                title = newTitle,
                blocks = updatedBlocks,
                webImageMode = nextWebImageMode,
                sourceType = if (parsed.isRichFormatted && it.sourceType == NoteSourceType.MANUAL) {
                    NoteSourceType.AI_PASTE
                } else it.sourceType
            )
        }
        if (parsed.hasWebImages && nextWebImageMode == NoteWebImageMode.PENDING) {
            showWebImagesPrompt = true
        }

        scope.launch {
            val res = snackbarHostState.showSnackbar(
                message = parsed.summaryLabel,
                actionLabel = "Undo",
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                showWebImagesPrompt = false
                activeDownloadJob?.cancel()
                undoSnapshot?.let { snap ->
                    val plainBlocks = snap.blocks.toMutableList().apply {
                        add(NoteBlock.Paragraph(text = plain.trim()))
                    }
                    updateDraft { snap.copy(blocks = plainBlocks) }
                }
            }
        }
    }

    fun handleInlineSmartPasteIfDetected(blockIndex: Int, oldText: String, newText: String): Boolean {
        val delta = newText.length - oldText.length
        if (delta < 16) return false

        // Inspect Android clipboard on sudden paste spikes so native long-press -> Paste
        // ALSO captures rich bold/italic/heading HTML & Spanned spans from Gemini/ChatGPT/Claude!
        val clip = ClipboardRichTextExtractor.extract(context)
        val clipMatchesPaste = clip != null &&
            clip.plainText.trim().isNotEmpty() &&
            (newText.contains(clip.plainText.trim().take(40)) || clip.plainText.trim() == newText.trim())

        val hasNewlineStructure = newText.contains("\n")
        val looksStructured = hasNewlineStructure ||
            (clipMatchesPaste && !clip?.htmlText.isNullOrBlank()) ||
            newText.contains("**") ||
            newText.contains("```") ||
            newText.contains("|---") ||
            newText.contains("$$") ||
            newText.contains("\\frac") ||
            newText.contains("![")
        if (!looksStructured) return false

        val previous = draft
        val pastedPortion = if (oldText.isNotEmpty() && newText.startsWith(oldText)) {
            newText.removePrefix(oldText)
        } else {
            newText
        }
        val parsed = if (clipMatchesPaste) {
            AiSmartPasteParser.parseClipboard(clip!!.plainText, clip.htmlText)
        } else {
            AiSmartPasteParser.parseMarkdown(pastedPortion)
        }
        if (!parsed.isRichFormatted && parsed.blocks.size <= 1) return false

        val promoteTitle = draft.title.isBlank() && !parsed.suggestedTitle.isNullOrBlank()
        val pasteBlocks = if (promoteTitle) {
            val first = parsed.blocks.firstOrNull()
            if (first is NoteBlock.Heading && first.text == parsed.suggestedTitle) {
                parsed.blocks.drop(1)
            } else parsed.blocks
        } else parsed.blocks

        val updated = draft.blocks.toMutableList()
        if (oldText.isNotBlank() && newText.startsWith(oldText)) {
            // Preserve whatever the user had already typed before pasting
            updated[blockIndex] = NoteBlock.Paragraph(id = updated[blockIndex].id, text = oldText.trimEnd())
            updated.addAll(blockIndex + 1, pasteBlocks)
        } else {
            updated.removeAt(blockIndex)
            updated.addAll(blockIndex, pasteBlocks)
        }
        if (updated.lastOrNull() !is NoteBlock.Paragraph) {
            updated.add(NoteBlock.Paragraph())
        }
        val newTitle = if (promoteTitle) parsed.suggestedTitle.orEmpty() else draft.title
        val nextWebImageMode = if (parsed.hasWebImages) {
            when (latestWebImagePref) {
                WebImagePastePreference.ASK -> NoteWebImageMode.PENDING
                WebImagePastePreference.ALWAYS_LOAD -> NoteWebImageMode.SHOW
                WebImagePastePreference.ALWAYS_HIDE -> NoteWebImageMode.HIDE
            }
        } else {
            draft.webImageMode
        }

        undoSnapshot = previous
        updateDraft {
            it.copy(
                title = newTitle,
                blocks = updated,
                webImageMode = nextWebImageMode,
                sourceType = if (it.sourceType == NoteSourceType.MANUAL) NoteSourceType.AI_PASTE else it.sourceType
            )
        }
        focusedBlockId = null
        if (parsed.hasWebImages && nextWebImageMode == NoteWebImageMode.PENDING) {
            showWebImagesPrompt = true
        }
        scope.launch {
            val res = snackbarHostState.showSnackbar(
                message = "${parsed.summaryLabel} automatically",
                actionLabel = "Keep plain",
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                showWebImagesPrompt = false
                activeDownloadJob?.cancel()
                undoSnapshot?.let { snap ->
                    val reverted = snap.blocks.toMutableList()
                    if (blockIndex in reverted.indices) {
                        reverted[blockIndex] = NoteBlock.Paragraph(id = reverted[blockIndex].id, text = newText)
                    }
                    updateDraft { snap.copy(blocks = reverted) }
                }
            }
        }
        return true
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { onAttachImage(uri) }.onSuccess { localPath ->
                    updateDraft { current ->
                        val next = current.blocks.toMutableList()
                        next.add(NoteBlock.Image(localPath = localPath))
                        next.add(NoteBlock.Paragraph())
                        current.copy(blocks = next)
                    }
                }.onFailure {
                    snackbarHostState.showSnackbar("Could not attach that photo.")
                }
            }
        }
    }

    val canvasColor = colors.readingCanvasFor(draft.colorLabel, liveReadingSettings.warmth)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
    ) {
        // Subtle tactile cotton-paper grain overlay strictly on the note reading page
        PaperTextureOverlay(
            enabled = liveReadingSettings.textureEnabled,
            intensity = liveReadingSettings.textureIntensity,
            isDark = colors.isDark,
            modifier = Modifier.fillMaxSize()
        )

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = ::flushAndBack,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to notes",
                        tint = colors.inkPrimary
                    )
                }

                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isAccountEncrypted) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "End-to-end encrypted",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = if (hasPendingChanges) "Saving…" else "Saved",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.inkMuted,
                        maxLines = 1
                    )
                }

                // Reading Settings (Aa) — warmth, text size, and paper texture for this reading view
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { showReadingSheet = true }
                        .semantics { contentDescription = "Reading settings" },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Aa",
                        fontFamily = NewsreaderFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = if (showReadingSheet || !liveReadingSettings.isDefault) colors.accent else colors.inkSecondary
                    )
                }

                IconButton(
                    onClick = { updateDraft { it.copy(isPinned = !it.isPinned) } },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = if (draft.isPinned) "Unpin note" else "Pin note",
                        tint = if (draft.isPinned) colors.accent else colors.inkSecondary
                    )
                }

                IconButton(
                    onClick = { showStyleSheet = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = "Note paper color and folder",
                        tint = colors.inkSecondary
                    )
                }

                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More note options",
                            tint = colors.inkSecondary
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = colors.paperSurface
                    ) {
                        if (draft.hasWebImages) {
                            val currentlyShown = draft.webImageMode == NoteWebImageMode.SHOW
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (currentlyShown) {
                                            "Hide web images (${draft.webImageCount})"
                                        } else {
                                            "Load web images (${draft.webImageCount})"
                                        },
                                        color = colors.inkPrimary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (currentlyShown) Icons.Rounded.HideImage else Icons.Rounded.Image,
                                        contentDescription = null,
                                        tint = colors.inkSecondary
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    applyWebImageChoice(loadImages = !currentlyShown, rememberChoice = false)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Export as PDF", color = colors.inkPrimary) },
                            leadingIcon = {
                                Icon(Icons.Rounded.PictureAsPdf, null, tint = colors.inkSecondary)
                            },
                            onClick = {
                                showOverflowMenu = false
                                scope.launch {
                                    runCatching {
                                        val pdf = NoteExporter.exportToPdfFile(context, draft)
                                        NoteExporter.sharePdf(context, pdf)
                                    }.onFailure {
                                        snackbarHostState.showSnackbar("Could not export PDF.")
                                    }
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share as clean text", color = colors.inkPrimary) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Share, null, tint = colors.inkSecondary)
                            },
                            onClick = {
                                showOverflowMenu = false
                                NoteExporter.shareText(context, draft)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Move to Trash", color = colors.destructive) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = colors.destructive)
                            },
                            onClick = {
                                showOverflowMenu = false
                                onMoveToTrash(draft)
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.paperSurface)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                HorizontalDivider(color = colors.hairlineBorder, thickness = 1.dp)

                AnimatedVisibility(visible = showAnnotationPicker, enter = fadeIn(), exit = fadeOut()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnnotationKind.entries.forEach { kind ->
                            AnnotationKindChip(
                                kind = kind,
                                selected = false,
                                onClick = {
                                    showAnnotationPicker = false
                                    val newBlock = NoteBlock.Annotation(kind = kind, text = "")
                                    updateDraft { current ->
                                        val list = current.blocks.toMutableList()
                                        val idx = list.indexOfFirst { it.id == focusedBlockId }
                                            .let { if (it >= 0) it + 1 else list.size }
                                        list.add(idx.coerceAtMost(list.size), newBlock)
                                        current.copy(blocks = list)
                                    }
                                    focusedBlockId = newBlock.id
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Hero action: Smart AI Paste
                    Surface(
                        onClick = ::insertSmartPasteFromClipboard,
                        shape = RoundedCornerShape(12.dp),
                        color = colors.accentSoft,
                        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Smart paste",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.accent
                            )
                        }
                    }

                    EditorToolbarPill(
                        icon = Icons.AutoMirrored.Rounded.StickyNote2,
                        label = "Annotate",
                        active = showAnnotationPicker,
                        onClick = { showAnnotationPicker = !showAnnotationPicker }
                    )

                    EditorToolbarPill(
                        icon = Icons.Rounded.CheckBox,
                        label = "Todo",
                        onClick = {
                            val block = NoteBlock.ChecklistItem()
                            updateDraft { cur ->
                                val list = cur.blocks.toMutableList()
                                val idx = list.indexOfFirst { it.id == focusedBlockId }
                                    .let { if (it >= 0) it + 1 else list.size }
                                list.add(idx.coerceAtMost(list.size), block)
                                cur.copy(blocks = list)
                            }
                            focusedBlockId = block.id
                        }
                    )

                    EditorToolbarPill(
                        icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        label = "Bullet",
                        onClick = {
                            val block = NoteBlock.BulletItem()
                            updateDraft { cur ->
                                val list = cur.blocks.toMutableList()
                                val idx = list.indexOfFirst { it.id == focusedBlockId }
                                    .let { if (it >= 0) it + 1 else list.size }
                                list.add(idx.coerceAtMost(list.size), block)
                                cur.copy(blocks = list)
                            }
                            focusedBlockId = block.id
                        }
                    )

                    EditorToolbarPill(
                        icon = Icons.Rounded.Title,
                        label = "Heading",
                        onClick = {
                            val block = NoteBlock.Heading(level = 2)
                            updateDraft { cur ->
                                val list = cur.blocks.toMutableList()
                                val idx = list.indexOfFirst { it.id == focusedBlockId }
                                    .let { if (it >= 0) it + 1 else list.size }
                                list.add(idx.coerceAtMost(list.size), block)
                                cur.copy(blocks = list)
                            }
                            focusedBlockId = block.id
                        }
                    )

                    EditorToolbarPill(
                        icon = Icons.Rounded.Image,
                        label = "Photo",
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            // Filter out hidden/pending web image blocks so hidden images leave zero blank gaps
            val visibleEntries = remember(draft.blocks, draft.webImageMode) {
                draft.blocks.withIndex().filter { (_, blk) ->
                    !(blk is NoteBlock.Image && blk.isWebImage && draft.webImageMode != NoteWebImageMode.SHOW)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                // Gentle dismissible keyboard-cue whisper bar for non-technical users
                if (showKeyboardCueHint) {
                    item(key = "cue_hint_banner") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.paperSurfaceVariant.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, colors.hairlineBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Type Note:, Important:, !, ?, Todo: or - and it formats automatically. Tap Smart paste for ChatGPT, Claude or Gemini.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onDismissCueHint,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Dismiss typing tip",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Editorial Serif Note Title
                item(key = "note_title_field") {
                    val titleStyle = MaterialTheme.typography.headlineLarge.scaled(textScale)
                    Box(modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)) {
                        if (draft.title.isEmpty()) {
                            Text(
                                text = "Untitled note",
                                style = titleStyle,
                                color = colors.inkMuted.copy(alpha = 0.65f)
                            )
                        }
                        BasicTextField(
                            value = draft.title,
                            onValueChange = { newTitle ->
                                updateDraft { it.copy(title = newTitle.replace("\n", " ")) }
                            },
                            textStyle = titleStyle.copy(color = colors.inkPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) focusedBlockId = null }
                        )
                    }
                }

                // Subtle metadata row (Source pill + Folder pill + Web images status pill) right below Note Title
                val assignedFolder = folders.firstOrNull { it.id == draft.folderId }
                val showHiddenWebImagesChip = draft.hasWebImages && draft.webImageMode == NoteWebImageMode.HIDE
                val showLoadingWebImagesChip = draft.hasWebImages &&
                    draft.webImageMode == NoteWebImageMode.SHOW &&
                    loadingImageIds.isNotEmpty()
                if (draft.sourceType != NoteSourceType.MANUAL || assignedFolder != null || showHiddenWebImagesChip || showLoadingWebImagesChip) {
                    item(key = "note_meta_pills") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(top = 2.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SourceTypePill(sourceType = draft.sourceType)
                            if (assignedFolder != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.paperSurfaceVariant)
                                        .clickable { showStyleSheet = true }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = colors.dotFor(assignedFolder.colorLabel),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = assignedFolder.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.inkSecondary
                                    )
                                }
                            }
                            if (showHiddenWebImagesChip) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.paperSurfaceVariant)
                                        .border(1.dp, colors.hairlineBorder, RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button) {
                                            applyWebImageChoice(loadImages = true, rememberChoice = false)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.HideImage,
                                        contentDescription = null,
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "${draft.webImageCount} ${if (draft.webImageCount == 1) "image" else "images"} hidden · Show",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.inkSecondary
                                    )
                                }
                            }
                            if (showLoadingWebImagesChip) {
                                val loadedCount = (draft.webImageCount - loadingImageIds.size).coerceAtLeast(0)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.accentSoft)
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(
                                        color = colors.accent,
                                        strokeWidth = 1.8.dp,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Loading images ($loadedCount/${draft.webImageCount})…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accent
                                    )
                                }
                            }
                        }
                    }
                }

                // Inline gentle decision bar if user dismissed the Web Images sheet without choosing yet
                if (draft.hasWebImages && draft.webImageMode == NoteWebImageMode.PENDING && !showWebImagesPrompt) {
                    item(key = "pending_web_images_bar") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.paperSurface,
                            border = BorderStroke(1.dp, colors.hairlineBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${draft.webImageCount} web ${if (draft.webImageCount == 1) "image" else "images"} in this note",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.inkPrimary
                                    )
                                    Text(
                                        text = "Load via internet or keep hidden",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted
                                    )
                                }
                                Surface(
                                    onClick = { applyWebImageChoice(loadImages = false, rememberChoice = false) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.paperSurfaceVariant,
                                    border = BorderStroke(1.dp, colors.hairlineBorder)
                                ) {
                                    Text(
                                        text = "Hide",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.inkSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                                Surface(
                                    onClick = { applyWebImageChoice(loadImages = true, rememberChoice = false) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.accent
                                ) {
                                    Text(
                                        text = "Load",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.onAccent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Rich Native Blocks with editorial block-aware vertical rhythm:
                // generous space above headings, airy separation between paragraphs, tight sibling list groups
                itemsIndexed(
                    items = visibleEntries,
                    key = { _, entry -> entry.value.id }
                ) { visiblePos, entry ->
                    val index = entry.index
                    val block = entry.value
                    val isFocused = focusedBlockId == block.id
                    val prevBlock = visibleEntries.getOrNull(visiblePos - 1)?.value
                    val topGap = when {
                        visiblePos == 0 -> 6.dp
                        block is NoteBlock.Heading -> when (block.level) {
                            1 -> 24.dp
                            else -> 20.dp
                        }
                        block is NoteBlock.BulletItem && prevBlock is NoteBlock.BulletItem -> 6.dp
                        block is NoteBlock.NumberedItem && prevBlock is NoteBlock.NumberedItem -> 6.dp
                        block is NoteBlock.ChecklistItem && prevBlock is NoteBlock.ChecklistItem -> 4.dp
                        prevBlock is NoteBlock.Heading -> 6.dp
                        block is NoteBlock.Annotation || block is NoteBlock.Table ||
                            block is NoteBlock.Code || block is NoteBlock.MathFormula ||
                            block is NoteBlock.Image -> 14.dp
                        prevBlock is NoteBlock.Annotation || prevBlock is NoteBlock.Table ||
                            prevBlock is NoteBlock.Code || prevBlock is NoteBlock.MathFormula ||
                            prevBlock is NoteBlock.Image -> 14.dp
                        else -> 14.dp
                    }

                    Box(modifier = Modifier.fillMaxWidth().padding(top = topGap)) {
                    when (block) {
                        is NoteBlock.Heading -> {
                            val style = when (block.level) {
                                1 -> MaterialTheme.typography.headlineMedium
                                2 -> MaterialTheme.typography.titleLarge
                                else -> MaterialTheme.typography.headlineSmall
                            }.scaled(textScale)
                            EditableRichBlock(
                                text = block.text,
                                placeholder = "Heading",
                                textStyle = style.copy(color = colors.inkPrimary),
                                isFocused = isFocused,
                                onFocusChanged = { focused ->
                                    if (focused) focusedBlockId = block.id
                                    else if (focusedBlockId == block.id) focusedBlockId = null
                                },
                                onBackspaceWhenEmpty = {
                                    updateDraft { cur ->
                                        val list = cur.blocks.toMutableList()
                                        list[index] = NoteBlock.Paragraph(id = block.id)
                                        cur.copy(blocks = list)
                                    }
                                },
                                onTextChange = { next ->
                                    if (next.contains('\n')) {
                                        val parts = next.split('\n', limit = 2)
                                        val newPara = NoteBlock.Paragraph(text = parts.getOrElse(1) { "" })
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = block.copy(text = parts[0])
                                            list.add(index + 1, newPara)
                                            cur.copy(blocks = list)
                                        }
                                        focusedBlockId = newPara.id
                                    } else {
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = block.copy(text = next)
                                            cur.copy(blocks = list)
                                        }
                                    }
                                }
                            )
                        }

                        is NoteBlock.Paragraph -> {
                            EditableRichBlock(
                                text = block.text,
                                placeholder = if (index == 0) "Start writing, paste an AI reply, or type Note: …" else "Write here…",
                                textStyle = MaterialTheme.typography.bodyLarge.scaled(textScale).copy(color = colors.inkPrimary),
                                isFocused = isFocused,
                                onFocusChanged = { focused ->
                                    if (focused) focusedBlockId = block.id
                                    else if (focusedBlockId == block.id) focusedBlockId = null
                                },
                                onBackspaceWhenEmpty = {
                                    if (draft.blocks.size > 1 && index > 0) {
                                        removeBlockAt(index)
                                    }
                                },
                                onTextChange = { next ->
                                    if (handleInlineSmartPasteIfDetected(index, block.text, next)) return@EditableRichBlock

                                    // Check instant keyboard cue conversion!
                                    val converted = KeyboardCueDetector.convertParagraphIfTriggered(block.id, next)
                                    if (converted != null) {
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = converted
                                            if (converted is NoteBlock.Divider) {
                                                val after = NoteBlock.Paragraph()
                                                list.add(index + 1, after)
                                                focusedBlockId = after.id
                                            }
                                            cur.copy(blocks = list)
                                        }
                                        return@EditableRichBlock
                                    }

                                    // Split into a new paragraph on Enter so every line gets keyboard cues cleanly
                                    if (next.contains('\n')) {
                                        val parts = next.split('\n', limit = 2)
                                        val nextBlock = NoteBlock.Paragraph(text = parts.getOrElse(1) { "" })
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = block.copy(text = parts[0])
                                            list.add(index + 1, nextBlock)
                                            cur.copy(blocks = list)
                                        }
                                        focusedBlockId = nextBlock.id
                                    } else {
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = block.copy(text = next)
                                            cur.copy(blocks = list)
                                        }
                                    }
                                }
                            )
                        }

                        is NoteBlock.BulletItem -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = (block.indent * 18).dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 10.dp, end = 10.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent)
                                )
                                EditableRichBlock(
                                    text = block.text,
                                    placeholder = "List item",
                                    textStyle = MaterialTheme.typography.bodyLarge.scaled(textScale).copy(color = colors.inkPrimary),
                                    isFocused = isFocused,
                                    onFocusChanged = { focused ->
                                        if (focused) focusedBlockId = block.id
                                        else if (focusedBlockId == block.id) focusedBlockId = null
                                    },
                                    onBackspaceWhenEmpty = {
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = NoteBlock.Paragraph(id = block.id)
                                            cur.copy(blocks = list)
                                        }
                                    },
                                    onTextChange = { next ->
                                        if (next.contains('\n')) {
                                            val parts = next.split('\n', limit = 2)
                                            if (parts[0].isBlank()) {
                                                // Exit bullet list cleanly on empty Enter
                                                val plain = NoteBlock.Paragraph(id = block.id)
                                                updateDraft { cur ->
                                                    val list = cur.blocks.toMutableList()
                                                    list[index] = plain
                                                    cur.copy(blocks = list)
                                                }
                                                focusedBlockId = plain.id
                                            } else {
                                                val nextBullet = NoteBlock.BulletItem(
                                                    text = parts.getOrElse(1) { "" },
                                                    indent = block.indent
                                                )
                                                updateDraft { cur ->
                                                    val list = cur.blocks.toMutableList()
                                                    list[index] = block.copy(text = parts[0])
                                                    list.add(index + 1, nextBullet)
                                                    cur.copy(blocks = list)
                                                }
                                                focusedBlockId = nextBullet.id
                                            }
                                        } else {
                                            updateDraft { cur ->
                                                val list = cur.blocks.toMutableList()
                                                list[index] = block.copy(text = next)
                                                cur.copy(blocks = list)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        is NoteBlock.NumberedItem -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = (block.indent * 18).dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "${block.number}.",
                                    style = MaterialTheme.typography.bodyLarge.scaled(textScale).copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.accent
                                    ),
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .widthIn(min = 22.dp)
                                )
                                EditableRichBlock(
                                    text = block.text,
                                    placeholder = "Step ${block.number}",
                                    textStyle = MaterialTheme.typography.bodyLarge.scaled(textScale).copy(color = colors.inkPrimary),
                                    isFocused = isFocused,
                                    onFocusChanged = { focused ->
                                        if (focused) focusedBlockId = block.id
                                        else if (focusedBlockId == block.id) focusedBlockId = null
                                    },
                                    onBackspaceWhenEmpty = {
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = NoteBlock.Paragraph(id = block.id)
                                            cur.copy(blocks = list)
                                        }
                                    },
                                    onTextChange = { next ->
                                        if (next.contains('\n')) {
                                            val parts = next.split('\n', limit = 2)
                                            if (parts[0].isBlank()) {
                                                val plain = NoteBlock.Paragraph(id = block.id)
                                                updateDraft { cur ->
                                                    val list = cur.blocks.toMutableList()
                                                    list[index] = plain
                                                    cur.copy(blocks = list)
                                                }
                                                focusedBlockId = plain.id
                                            } else {
                                                val nextItem = NoteBlock.NumberedItem(
                                                    number = block.number + 1,
                                                    text = parts.getOrElse(1) { "" },
                                                    indent = block.indent
                                                )
                                                updateDraft { cur ->
                                                    val list = cur.blocks.toMutableList()
                                                    list[index] = block.copy(text = parts[0])
                                                    list.add(index + 1, nextItem)
                                                    cur.copy(blocks = list)
                                                }
                                                focusedBlockId = nextItem.id
                                            }
                                        } else {
                                            updateDraft { cur ->
                                                val list = cur.blocks.toMutableList()
                                                list[index] = block.copy(text = next)
                                                cur.copy(blocks = list)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        is NoteBlock.ChecklistItem -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                IconButton(
                                    onClick = {
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = block.copy(checked = !block.checked)
                                            cur.copy(blocks = list)
                                        }
                                    },
                                    modifier = Modifier
                                        .size(34.dp)
                                        .padding(end = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (block.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                        contentDescription = if (block.checked) "Mark incomplete" else "Mark complete",
                                        tint = if (block.checked) colors.success else colors.inkMuted,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                EditableRichBlock(
                                    text = block.text,
                                    placeholder = "To-do item",
                                    textStyle = MaterialTheme.typography.bodyLarge.scaled(textScale).copy(
                                        color = if (block.checked) colors.inkMuted else colors.inkPrimary,
                                        textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None
                                    ),
                                    isFocused = isFocused,
                                    onFocusChanged = { focused ->
                                        if (focused) focusedBlockId = block.id
                                        else if (focusedBlockId == block.id) focusedBlockId = null
                                    },
                                    onBackspaceWhenEmpty = {
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = NoteBlock.Paragraph(id = block.id)
                                            cur.copy(blocks = list)
                                        }
                                    },
                                    onTextChange = { next ->
                                        if (next.contains('\n')) {
                                            val parts = next.split('\n', limit = 2)
                                            if (parts[0].isBlank()) {
                                                val plain = NoteBlock.Paragraph(id = block.id)
                                                updateDraft { cur ->
                                                    val list = cur.blocks.toMutableList()
                                                    list[index] = plain
                                                    cur.copy(blocks = list)
                                                }
                                                focusedBlockId = plain.id
                                            } else {
                                                val nextTodo = NoteBlock.ChecklistItem(text = parts.getOrElse(1) { "" })
                                                updateDraft { cur ->
                                                    val list = cur.blocks.toMutableList()
                                                    list[index] = block.copy(text = parts[0])
                                                    list.add(index + 1, nextTodo)
                                                    cur.copy(blocks = list)
                                                }
                                                focusedBlockId = nextTodo.id
                                            }
                                        } else {
                                            updateDraft { cur ->
                                                val list = cur.blocks.toMutableList()
                                                list[index] = block.copy(text = next)
                                                cur.copy(blocks = list)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(top = 4.dp)
                                )
                            }
                        }

                        is NoteBlock.Annotation -> {
                            val tone = colors.toneFor(block.kind)
                            val shape = RoundedCornerShape(14.dp)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(tone.container)
                                    .border(1.dp, tone.border, shape)
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    // Tap pill to cycle annotation style effortlessly
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(tone.pillBg)
                                            .clickable(role = Role.Button) {
                                                val all = AnnotationKind.entries
                                                val nextKind = all[(all.indexOf(block.kind) + 1) % all.size]
                                                updateDraft { cur ->
                                                    val list = cur.blocks.toMutableList()
                                                    list[index] = block.copy(kind = nextKind)
                                                    cur.copy(blocks = list)
                                                }
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                            .semantics { contentDescription = "Change annotation type" },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = annotationIcon(block.kind),
                                            contentDescription = null,
                                            tint = tone.ink,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = block.kind.displayName,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = tone.ink
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            // Revert cleanly to normal paragraph if tapped
                                            updateDraft { cur ->
                                                val list = cur.blocks.toMutableList()
                                                list[index] = NoteBlock.Paragraph(id = block.id, text = block.text)
                                                cur.copy(blocks = list)
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Convert back to plain text",
                                            tint = tone.ink.copy(alpha = 0.7f),
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }

                                Spacer(Modifier.height(8.dp))

                                val textStyle = if (block.kind == AnnotationKind.QUOTE) {
                                    TextStyle(
                                        fontFamily = NewsreaderFontFamily,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = (17f * textScale).sp,
                                        lineHeight = (25f * textScale).sp,
                                        color = colors.inkPrimary
                                    )
                                } else {
                                    MaterialTheme.typography.bodyLarge.scaled(textScale).copy(color = colors.inkPrimary)
                                }

                                EditableRichBlock(
                                    text = block.text,
                                    placeholder = "Write your ${block.kind.displayName.lowercase()}…",
                                    textStyle = textStyle,
                                    isFocused = isFocused,
                                    onFocusChanged = { focused ->
                                        if (focused) focusedBlockId = block.id
                                        else if (focusedBlockId == block.id) focusedBlockId = null
                                    },
                                    onTextChange = { next ->
                                        updateDraft { cur ->
                                            val list = cur.blocks.toMutableList()
                                            list[index] = block.copy(text = next)
                                            cur.copy(blocks = list)
                                        }
                                    }
                                )
                            }
                        }

                        is NoteBlock.Table -> {
                            TapToManageBlock(
                                label = "Table",
                                isSelected = isFocused,
                                onToggleSelect = { focusedBlockId = if (isFocused) null else block.id },
                                onRemove = { removeBlockAt(index) }
                            ) {
                                EditorialTableCard(
                                    headers = block.headers,
                                    rows = block.rows,
                                    textScale = textScale,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        }

                        is NoteBlock.Code -> {
                            EditorialCodeCard(
                                language = block.language,
                                code = block.code,
                                textScale = textScale,
                                onRemove = { removeBlockAt(index) },
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        is NoteBlock.MathFormula -> {
                            TapToManageBlock(
                                label = "Equation",
                                isSelected = isFocused,
                                onToggleSelect = { focusedBlockId = if (isFocused) null else block.id },
                                onRemove = { removeBlockAt(index) }
                            ) {
                                MathFormulaCard(
                                    latex = block.latex,
                                    textScale = textScale,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        }

                        is NoteBlock.Divider -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HorizontalDivider(
                                    color = colors.hairlineBorder,
                                    thickness = 1.dp,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { removeBlockAt(index) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove divider",
                                        tint = colors.inkMuted.copy(alpha = 0.55f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        is NoteBlock.Image -> {
                            val localFile = remember(block.localPath) {
                                block.localPath.takeIf { it.isNotBlank() }?.let(::File)
                            }
                            val hasLocalFile by produceState(initialValue = false, key1 = block.localPath) {
                                value = if (localFile == null) false
                                else withContext(Dispatchers.IO) { localFile.exists() }
                            }
                            val isLoadingImg = loadingImageIds.contains(block.id)
                            val imgError = failedImageErrors[block.id]

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.paperSurface)
                                    .border(1.dp, colors.hairlineBorder, RoundedCornerShape(14.dp))
                                    .padding(8.dp)
                            ) {
                                when {
                                    hasLocalFile -> {
                                        AsyncImage(
                                            model = localFile,
                                            contentDescription = block.caption.ifBlank { "Attached photo" },
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 360.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { previewImageBlock = block }
                                        )
                                    }
                                    isLoadingImg -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(148.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.paperSurfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    color = colors.accent,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Text(
                                                    text = "Loading image…",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = colors.inkMuted
                                                )
                                            }
                                        }
                                    }
                                    imgError != null -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.paperSurfaceVariant)
                                                .padding(horizontal = 14.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.BrokenImage,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Couldn't load image",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = colors.inkPrimary
                                                )
                                                Text(
                                                    text = "Check your internet connection or try again.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.inkMuted
                                                )
                                            }
                                            Surface(
                                                onClick = { retrySingleWebImage(block) },
                                                shape = RoundedCornerShape(10.dp),
                                                color = colors.accentSoft,
                                                border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.25f))
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Refresh,
                                                        contentDescription = null,
                                                        tint = colors.accent,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        text = "Retry",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = colors.accent
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    block.isWebImage -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(120.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.paperSurfaceVariant)
                                                .clickable { retrySingleWebImage(block) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Download,
                                                    contentDescription = null,
                                                    tint = colors.accent,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "Tap to load image",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = colors.accent
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        AsyncImage(
                                            model = block.localPath,
                                            contentDescription = block.caption.ifBlank { "Attached photo" },
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 320.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BasicTextField(
                                        value = block.caption,
                                        onValueChange = { cap ->
                                            updateDraft { cur ->
                                                val list = cur.blocks.toMutableList()
                                                list[index] = block.copy(caption = cap)
                                                cur.copy(blocks = list)
                                            }
                                        },
                                        textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.inkSecondary),
                                        cursorBrush = SolidColor(colors.accent),
                                        decorationBox = { inner ->
                                            if (block.caption.isEmpty()) {
                                                Text(
                                                    "Add a caption…",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.inkMuted
                                                )
                                            }
                                            inner()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                    IconButton(
                                        onClick = { removeBlockAt(index) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove photo",
                                            tint = colors.inkMuted,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    } // closes block spacing Box
                }

                // Generous bottom tap target to keep writing effortlessly
                item(key = "add_paragraph_tap_zone") {
                    val lastIsEmptyPara = (draft.blocks.lastOrNull() as? NoteBlock.Paragraph)?.text?.isEmpty() == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 88.dp)
                            .clickable {
                                val last = draft.blocks.lastOrNull()
                                if (last is NoteBlock.Paragraph && last.text.isEmpty()) {
                                    focusedBlockId = last.id
                                } else {
                                    val newP = NoteBlock.Paragraph()
                                    updateDraft { it.copy(blocks = it.blocks + newP) }
                                    focusedBlockId = newP.id
                                }
                            }
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        if (!lastIsEmptyPara) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = colors.inkMuted.copy(alpha = 0.5f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Tap to continue writing",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showStyleSheet) {
        ModalBottomSheet(
            onDismissRequest = { showStyleSheet = false },
            containerColor = colors.paperSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Paper tint",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.inkPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NoteColorLabel.entries.forEach { label ->
                        val selected = draft.colorLabel == label
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { updateDraft { it.copy(colorLabel = label) } }
                                .padding(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(colors.swatchFor(label))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) colors.accent else colors.hairlineBorder,
                                        shape = CircleShape
                                    )
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = label.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colors.accent else colors.inkSecondary
                            )
                        }
                    }
                }

                if (folders.isNotEmpty()) {
                    HorizontalDivider(color = colors.hairlineBorder)
                    Text(
                        text = "Folder",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterPillItem(
                            label = "No folder",
                            selected = draft.folderId == null,
                            onClick = { updateDraft { it.copy(folderId = null) } }
                        )
                        folders.forEach { folder ->
                            FilterPillItem(
                                label = folder.name,
                                selected = draft.folderId == folder.id,
                                onClick = { updateDraft { it.copy(folderId = folder.id) } }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showReadingSheet) {
        ReadingSettingsSheet(
            settings = liveReadingSettings,
            onPreview = { liveReadingSettings = it },
            onCommit = {
                liveReadingSettings = it
                onUpdateReadingSettings(it)
            },
            onDismiss = {
                if (liveReadingSettings != readingSettings) {
                    onUpdateReadingSettings(liveReadingSettings)
                }
                showReadingSheet = false
            }
        )
    }

    if (showWebImagesPrompt && draft.hasWebImages) {
        WebImagesPromptSheet(
            imageCount = draft.webImageCount,
            onLoadImages = { rememberChoice ->
                applyWebImageChoice(loadImages = true, rememberChoice = rememberChoice)
            },
            onHideImages = { rememberChoice ->
                applyWebImageChoice(loadImages = false, rememberChoice = rememberChoice)
            },
            onDismiss = { showWebImagesPrompt = false }
        )
    }

    previewImageBlock?.let { imgBlock ->
        val imgFile = remember(imgBlock.localPath) {
            imgBlock.localPath.takeIf { it.isNotBlank() }?.let(::File)
        }
        val exists by produceState<Boolean?>(initialValue = null, key1 = imgBlock.localPath) {
            value = if (imgFile == null) false else withContext(Dispatchers.IO) { imgFile.exists() }
        }
        when (exists) {
            true -> if (imgFile != null) {
                ImagePreviewDialog(
                    imageFile = imgFile,
                    caption = imgBlock.caption,
                    onDismiss = { previewImageBlock = null }
                )
            }
            false -> previewImageBlock = null
            null -> {}
        }
    }
    } // closes outer paper-texture Box
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebImagesPromptSheet(
    imageCount: Int,
    onLoadImages: (rememberChoice: Boolean) -> Unit,
    onHideImages: (rememberChoice: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EditorialTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rememberChoice by remember { mutableStateOf(false) }
    val noun = if (imageCount == 1) "web image" else "web images"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.paperSurface,
        scrimColor = Color.Black.copy(alpha = 0.22f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 6.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.accentSoft,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Load $imageCount $noun?",
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.inkPrimary
                    )
                    Text(
                        text = "Found in your pasted note",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted
                    )
                }
            }

            Text(
                text = "Load them using your internet connection so they appear cleanly and stay saved offline, or hide all image links across the entire note for pure text reading.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkSecondary
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EditorialPrimaryButton(
                    text = if (imageCount == 1) "Load image" else "Load all $imageCount images",
                    leadingIcon = Icons.Rounded.Download,
                    onClick = { onLoadImages(rememberChoice) },
                    modifier = Modifier.fillMaxWidth()
                )
                EditorialSecondaryButton(
                    text = "Hide images in this note",
                    leadingIcon = Icons.Rounded.HideImage,
                    onClick = { onHideImages(rememberChoice) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.paperSurfaceVariant.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, colors.hairlineBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { rememberChoice = !rememberChoice }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Remember my choice",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.inkPrimary
                        )
                        Text(
                            text = "Apply automatically to future pastes (changeable in Settings)",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted
                        )
                    }
                    Switch(
                        checked = rememberChoice,
                        onCheckedChange = { rememberChoice = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onAccent,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.inkMuted,
                            uncheckedTrackColor = colors.paperSurfaceSubtle,
                            uncheckedBorderColor = colors.hairlineBorder
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ImagePreviewDialog(
    imageFile: File,
    caption: String,
    onDismiss: () -> Unit
) {
    val colors = EditorialTheme.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.9f))
                .clickable(onClick = onDismiss)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close image preview",
                    tint = Color.White
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AsyncImage(
                    model = imageFile,
                    contentDescription = caption.ifBlank { "Image preview" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                if (caption.isNotBlank()) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.inkPrimary.copy(alpha = 0.5f))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingSettingsSheet(
    settings: ReadingSettings,
    onPreview: (ReadingSettings) -> Unit,
    onCommit: (ReadingSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EditorialTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.paperSurface,
        scrimColor = Color.Black.copy(alpha = 0.16f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 4.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            // Header + Reset
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Reading view",
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.inkPrimary
                    )
                    Text(
                        text = "Applies to notes while reading & writing",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted
                    )
                }
                if (!settings.isDefault) {
                    TextButton(onClick = { onCommit(ReadingSettings()) }) {
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent
                        )
                    }
                }
            }

            // 1. Text Size Control
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Text size",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.inkPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.paperSurfaceVariant
                    ) {
                        Text(
                            text = "${(settings.textScale * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkPrimary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = {
                            onCommit(settings.copy(textScale = (settings.textScale - 0.05f).coerceAtLeast(0.85f)))
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = colors.paperSurfaceVariant,
                        border = BorderStroke(1.dp, colors.hairlineBorder)
                    ) {
                        Text(
                            text = "A-",
                            fontFamily = NewsreaderFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = colors.inkPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    Slider(
                        value = settings.textScale,
                        onValueChange = { onPreview(settings.copy(textScale = it)) },
                        onValueChangeFinished = { onCommit(settings) },
                        valueRange = 0.85f..1.40f,
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accent,
                            activeTrackColor = colors.accent,
                            inactiveTrackColor = colors.paperSurfaceSubtle
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    Surface(
                        onClick = {
                            onCommit(settings.copy(textScale = (settings.textScale + 0.05f).coerceAtMost(1.40f)))
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = colors.paperSurfaceVariant,
                        border = BorderStroke(1.dp, colors.hairlineBorder)
                    ) {
                        Text(
                            text = "A+",
                            fontFamily = NewsreaderFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp,
                            color = colors.inkPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.hairlineBorder)

            // 2. Paper Warmth Control (presets + smooth slider)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Page warmth",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.inkPrimary
                    )
                    Text(
                        text = when {
                            settings.warmth < 0.25f -> if (colors.isDark) "Cool obsidian" else "Crisp ivory"
                            settings.warmth < 0.72f -> if (colors.isDark) "Warm folio" else "Warm cream"
                            else -> if (colors.isDark) "Candlelight" else "Antique parchment"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.inkSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val presets = if (colors.isDark) {
                        listOf(
                            Triple("Obsidian", 0.05f, Color(0xFF141312)),
                            Triple("Folio", 0.50f, Color(0xFF161412)),
                            Triple("Candle", 1.0f, Color(0xFF1F1912))
                        )
                    } else {
                        listOf(
                            Triple("Ivory", 0.0f, Color(0xFFFAF8F4)),
                            Triple("Warm", 0.55f, Color(0xFFF5ECDC)),
                            Triple("Parchment", 1.0f, Color(0xFFEBDBC0))
                        )
                    }
                    presets.forEach { (label, targetWarmth, previewColor) ->
                        val isClose = kotlin.math.abs(settings.warmth - targetWarmth) < 0.14f
                        Surface(
                            onClick = { onCommit(settings.copy(warmth = targetWarmth)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = previewColor,
                            border = BorderStroke(
                                width = if (isClose) 2.dp else 1.dp,
                                color = if (isClose) colors.accent else colors.hairlineBorder
                            )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isClose) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (colors.isDark) Color(0xFFF5EFE6) else Color(0xFF1E1A16)
                                )
                            }
                        }
                    }
                }

                Slider(
                    value = settings.warmth,
                    onValueChange = { onPreview(settings.copy(warmth = it)) },
                    onValueChangeFinished = { onCommit(settings) },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.paperSurfaceSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            HorizontalDivider(color = colors.hairlineBorder)

            // 3. Paper Texture Overlay (On/Off + Intensity slider)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Paper texture",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.inkPrimary
                        )
                        Text(
                            text = if (settings.textureEnabled) {
                                "Subtle cotton grain overlay (${(settings.textureIntensity * 100f).roundToInt()}%)"
                            } else {
                                "Turned off — smooth flat paper"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted
                        )
                    }
                    Switch(
                        checked = settings.textureEnabled,
                        onCheckedChange = { enabled ->
                            onCommit(settings.copy(textureEnabled = enabled))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onAccent,
                            checkedTrackColor = colors.accent
                        )
                    )
                }

                AnimatedVisibility(visible = settings.textureEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Subtle",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                        Slider(
                            value = settings.textureIntensity,
                            onValueChange = { onPreview(settings.copy(textureIntensity = it)) },
                            onValueChangeFinished = { onCommit(settings) },
                            valueRange = 0.15f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accent,
                                activeTrackColor = colors.accent,
                                inactiveTrackColor = colors.paperSurfaceSubtle
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Rich",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun TapToManageBlock(
    label: String,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onRemove: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = EditorialTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        AnimatedVisibility(visible = isSelected, enter = fadeIn(), exit = fadeOut()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(start = 4.dp)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.destructiveSoft)
                        .clickable(role = Role.Button, onClick = onRemove)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .semantics { contentDescription = "Remove $label" },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = colors.destructive,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Remove",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.destructive
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleSelect)
        ) {
            content()
        }
    }
}

@Composable
private fun EditableRichBlock(
    text: String,
    placeholder: String,
    textStyle: TextStyle,
    isFocused: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBackspaceWhenEmpty: (() -> Unit)? = null
) {
    val colors = EditorialTheme.colors
    val focusRequester = remember { FocusRequester() }
    var hadRealFocus by remember { mutableStateOf(false) }
    var tfv by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (tfv.text != text) {
        tfv = TextFieldValue(text, TextRange(text.length))
    }

    val hasRichSyntax = remember(text) {
        text.contains("**") || text.contains("__") || text.contains("~~") || text.contains("==") ||
            text.contains("`") || text.contains("$") || text.contains("\\(") || text.contains("](") ||
            INLINE_ITALIC_REGEX.containsMatchIn(text)
    }

    LaunchedEffect(isFocused) {
        if (isFocused) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    if (!isFocused && hasRichSyntax && text.isNotBlank()) {
        // Memoized magazine-rendered inline formatting when reading, 1-tap anywhere to edit!
        val formattedText = remember(text, colors, textStyle.color) {
            RichInlineTextFormatter.format(text, colors, textStyle.color)
        }
        Text(
            text = formattedText,
            style = textStyle,
            modifier = modifier
                .fillMaxWidth()
                .clickable { onFocusChanged(true) }
                .padding(vertical = 2.dp)
        )
    } else {
        Box(modifier = modifier.fillMaxWidth()) {
            if (text.isEmpty()) {
                Text(
                    text = placeholder,
                    style = textStyle.copy(color = colors.inkMuted.copy(alpha = 0.55f))
                )
            }
            BasicTextField(
                value = tfv,
                onValueChange = { updated ->
                    tfv = updated
                    if (updated.text != text) {
                        onTextChange(updated.text)
                    }
                },
                textStyle = textStyle,
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            hadRealFocus = true
                            onFocusChanged(true)
                        } else if (hadRealFocus) {
                            hadRealFocus = false
                            onFocusChanged(false)
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        if (
                            event.type == KeyEventType.KeyDown &&
                            event.key == Key.Backspace &&
                            text.isEmpty() &&
                            onBackspaceWhenEmpty != null
                        ) {
                            onBackspaceWhenEmpty()
                            true
                        } else {
                            false
                        }
                    }
            )
        }
    }
}

@Composable
private fun EditorToolbarPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val colors = EditorialTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (active) colors.paperSurfaceSubtle else colors.paperSurfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, if (active) colors.accent else colors.hairlineBorder)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 40.dp)
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) colors.accent else colors.inkSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) colors.accent else colors.inkPrimary
            )
        }
    }
}

@Composable
private fun FilterPillItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = EditorialTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.accentSoft else colors.paperSurfaceVariant,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.hairlineBorder)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.accent else colors.inkPrimary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
