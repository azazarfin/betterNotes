package com.betternotes.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betternotes.app.data.repository.SyncStatus
import com.betternotes.app.domain.model.Folder
import com.betternotes.app.domain.model.Note
import com.betternotes.app.domain.model.NoteColorLabel
import com.betternotes.app.domain.model.NoteSourceType
import com.betternotes.app.domain.parser.ClipboardRichTextExtractor
import com.betternotes.app.ui.components.EditorialPrimaryButton
import com.betternotes.app.ui.components.EditorialSecondaryButton
import com.betternotes.app.ui.components.SourceTypePill
import com.betternotes.app.ui.theme.EditorialTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FeedFilter { ALL, PINNED, AI, DOCUMENTS, TRASH }

@Composable
fun HomeScreen(
    notes: List<Note>,
    folders: List<Folder>,
    isDeviceOnly: Boolean,
    syncStatus: SyncStatus,
    onCreateNewNote: () -> Unit,
    onSmartPasteNewNote: (String, String?) -> Unit,
    onImportDocumentUri: (Uri) -> Unit,
    onOpenNote: (Note) -> Unit,
    onTogglePin: (Note) -> Unit,
    onMoveToTrash: (Note) -> Unit,
    onRestoreFromTrash: (Note) -> Unit,
    onDeletePermanently: (Note) -> Unit,
    onCreateFolder: (String, NoteColorLabel) -> Unit,
    onSyncNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpgradeToAccount: () -> Unit
) {
    val colors = EditorialTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(FeedFilter.ALL) }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportDocumentUri(uri)
        }
    }

    fun launchDocumentPicker() {
        documentPicker.launch(
            arrayOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "text/markdown",
                "text/plain",
                "*/*"
            )
        )
    }

    fun triggerPasteFromAi() {
        val extracted = ClipboardRichTextExtractor.extract(context)
        if (extracted == null) {
            scope.launch {
                snackbarHostState.showSnackbar("Copy a reply from ChatGPT, Claude, or Gemini first, then tap Paste AI.")
            }
            return
        }
        onSmartPasteNewNote(extracted.plainText, extracted.htmlText)
    }

    val activeNotes = remember(notes) { notes.filter { !it.isTrashed } }
    val trashedNotes = remember(notes) { notes.filter { it.isTrashed } }

    val baseFilteredNotes = remember(activeNotes, trashedNotes, selectedFilter, selectedFolderId) {
        when {
            selectedFilter == FeedFilter.TRASH -> trashedNotes
            selectedFolderId != null -> activeNotes.filter { it.folderId == selectedFolderId }
            selectedFilter == FeedFilter.PINNED -> activeNotes.filter { it.isPinned }
            selectedFilter == FeedFilter.AI -> activeNotes.filter { it.sourceType == NoteSourceType.AI_PASTE }
            selectedFilter == FeedFilter.DOCUMENTS -> activeNotes.filter {
                it.sourceType in setOf(NoteSourceType.PDF, NoteSourceType.DOCX, NoteSourceType.MARKDOWN)
            }
            else -> activeNotes
        }
    }

    val filteredNotes by produceState(
        initialValue = baseFilteredNotes,
        key1 = baseFilteredNotes,
        key2 = searchQuery
    ) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            value = baseFilteredNotes
        } else {
            delay(160)
            value = withContext(Dispatchers.Default) {
                baseFilteredNotes.filter { it.searchableText().lowercase().contains(q) }
            }
        }
    }

    Scaffold(
        containerColor = colors.paperBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            // Calm, single-purpose bottom action dock above navigation bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = ::triggerPasteFromAi,
                        shape = RoundedCornerShape(16.dp),
                        color = colors.paperSurface,
                        border = BorderStroke(1.dp, colors.hairlineBorder),
                        shadowElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Paste AI",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.inkPrimary
                            )
                        }
                    }

                    Surface(
                        onClick = ::launchDocumentPicker,
                        shape = RoundedCornerShape(16.dp),
                        color = colors.paperSurface,
                        border = BorderStroke(1.dp, colors.hairlineBorder),
                        shadowElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.UploadFile,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Import",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.inkPrimary
                            )
                        }
                    }

                    Surface(
                        onClick = onCreateNewNote,
                        shape = RoundedCornerShape(16.dp),
                        color = colors.accent,
                        shadowElevation = 3.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = null,
                                tint = colors.onAccent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "New note",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onAccent
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding()),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "BetterNotes",
                        style = MaterialTheme.typography.displayLarge,
                        color = colors.inkPrimary
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isDeviceOnly) {
                            Surface(
                                onClick = onUpgradeToAccount,
                                shape = RoundedCornerShape(12.dp),
                                color = colors.paperSurfaceVariant,
                                border = BorderStroke(1.dp, colors.hairlineBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "On device",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.inkSecondary
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = onSyncNow,
                                modifier = Modifier.size(48.dp)
                            ) {
                                when {
                                    syncStatus.isSyncing -> CircularProgressIndicator(
                                        color = colors.accent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    syncStatus.error != null -> Icon(
                                        imageVector = Icons.Rounded.CloudOff,
                                        contentDescription = "Sync error — tap to retry",
                                        tint = colors.destructive
                                    )
                                    syncStatus.lastSyncedAt > 0L -> Icon(
                                        imageVector = Icons.Rounded.CloudDone,
                                        contentDescription = "Encrypted notes synced",
                                        tint = colors.success
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.Sync,
                                        contentDescription = "Sync encrypted notes",
                                        tint = colors.inkSecondary
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                tint = colors.inkPrimary
                            )
                        }
                    }
                }

                // Warm Linen Search Bar
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.paperSurfaceVariant,
                    border = BorderStroke(1.dp, colors.hairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search notes, AI replies, PDFs…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkMuted
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.inkPrimary),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Lightweight Optional Filter + Folders Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HomeFilterChip(
                        label = "All (${activeNotes.size})",
                        selected = selectedFolderId == null && selectedFilter == FeedFilter.ALL,
                        onClick = {
                            selectedFolderId = null
                            selectedFilter = FeedFilter.ALL
                        }
                    )
                    if (activeNotes.any { it.isPinned }) {
                        HomeFilterChip(
                            label = "Pinned",
                            selected = selectedFolderId == null && selectedFilter == FeedFilter.PINNED,
                            onClick = {
                                selectedFolderId = null
                                selectedFilter = FeedFilter.PINNED
                            }
                        )
                    }
                    HomeFilterChip(
                        label = "AI Replies",
                        selected = selectedFolderId == null && selectedFilter == FeedFilter.AI,
                        onClick = {
                            selectedFolderId = null
                            selectedFilter = FeedFilter.AI
                        }
                    )
                    HomeFilterChip(
                        label = "Documents",
                        selected = selectedFolderId == null && selectedFilter == FeedFilter.DOCUMENTS,
                        onClick = {
                            selectedFolderId = null
                            selectedFilter = FeedFilter.DOCUMENTS
                        }
                    )

                    folders.forEach { folder ->
                        HomeFilterChip(
                            label = folder.name,
                            dotColor = colors.dotFor(folder.colorLabel),
                            selected = selectedFolderId == folder.id,
                            onClick = {
                                selectedFolderId = folder.id
                                selectedFilter = FeedFilter.ALL
                            }
                        )
                    }

                    if (trashedNotes.isNotEmpty()) {
                        HomeFilterChip(
                            label = "Trash (${trashedNotes.size})",
                            selected = selectedFolderId == null && selectedFilter == FeedFilter.TRASH,
                            onClick = {
                                selectedFolderId = null
                                selectedFilter = FeedFilter.TRASH
                            }
                        )
                    }

                    Surface(
                        onClick = { showCreateFolderDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        color = colors.paperSurface,
                        border = BorderStroke(1.dp, colors.hairlineBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = "Create folder",
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Folder",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.inkSecondary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Sync error banner (quiet & actionable)
                AnimatedVisibility(visible = !syncStatus.error.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.destructiveSoft,
                        border = BorderStroke(1.dp, colors.destructive.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = syncStatus.error.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.destructive,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onSyncNow) {
                                Text("Retry", color = colors.destructive, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // Notes Feed or Warm Empty State
                if (filteredNotes.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = colors.paperSurface,
                                border = BorderStroke(1.dp, colors.hairlineBorder),
                                modifier = Modifier.size(60.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (selectedFilter == FeedFilter.TRASH) {
                                            Icons.Rounded.DeleteOutline
                                        } else {
                                            Icons.Rounded.Description
                                        },
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    searchQuery.isNotBlank() -> "No notes match \"$searchQuery\""
                                    selectedFilter == FeedFilter.TRASH -> "Trash is empty"
                                    selectedFilter == FeedFilter.AI -> "No AI replies saved yet"
                                    selectedFilter == FeedFilter.DOCUMENTS -> "No imported files yet"
                                    else -> "Your notebook is ready"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.inkPrimary
                            )
                            Text(
                                text = when {
                                    searchQuery.isNotBlank() -> "Try a shorter word or check another folder."
                                    selectedFilter == FeedFilter.AI -> "Copy a response from ChatGPT, Claude, or Gemini and tap Paste AI below."
                                    selectedFilter == FeedFilter.DOCUMENTS -> "Open any Markdown, Word (.docx), or PDF file to read and annotate it cleanly."
                                    else -> "Write freely, paste a formatted chatbot response, or import a Word, Markdown, or PDF file."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            if (searchQuery.isBlank() && selectedFilter != FeedFilter.TRASH) {
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    EditorialPrimaryButton(
                                        text = "New note",
                                        leadingIcon = Icons.Rounded.Add,
                                        onClick = onCreateNewNote
                                    )
                                    EditorialSecondaryButton(
                                        text = "Import file",
                                        leadingIcon = Icons.Rounded.UploadFile,
                                        onClick = ::launchDocumentPicker
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val foldersById = remember(folders) { folders.associateBy { it.id } }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredNotes, key = { it.id }) { note ->
                            EditorialNoteCard(
                                note = note,
                                folderName = note.folderId?.let { foldersById[it]?.name },
                                isTrashView = selectedFilter == FeedFilter.TRASH,
                                onClick = {
                                    if (selectedFilter != FeedFilter.TRASH) {
                                        onOpenNote(note)
                                    }
                                },
                                onTogglePin = { onTogglePin(note) },
                                onMoveToTrash = { onMoveToTrash(note) },
                                onRestore = { onRestoreFromTrash(note) },
                                onDeleteForever = { onDeletePermanently(note) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onCreate = { name, color ->
                onCreateFolder(name, color)
                showCreateFolderDialog = false
            }
        )
    }
}

@Composable
private fun EditorialNoteCard(
    note: Note,
    folderName: String?,
    isTrashView: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveToTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit
) {
    val colors = EditorialTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = colors.swatchFor(note.colorLabel),
        border = BorderStroke(1.dp, colors.hairlineBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (note.sourceType == NoteSourceType.PDF) {
                    Icon(
                        imageVector = Icons.Rounded.PictureAsPdf,
                        contentDescription = null,
                        tint = colors.importantTone.ink,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(18.dp)
                    )
                }
                Text(
                    text = note.title.ifBlank { "Untitled note" },
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (note.isPinned && !isTrashView) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = "Pinned",
                        tint = colors.accent,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(16.dp)
                    )
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreHoriz,
                            contentDescription = "Note actions",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = colors.paperSurface
                    ) {
                        if (isTrashView) {
                            DropdownMenuItem(
                                text = { Text("Restore note", color = colors.inkPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.RestoreFromTrash, null, tint = colors.success) },
                                onClick = {
                                    menuExpanded = false
                                    onRestore()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete forever", color = colors.destructive) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteForever, null, tint = colors.destructive) },
                                onClick = {
                                    menuExpanded = false
                                    onDeleteForever()
                                }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(if (note.isPinned) "Unpin" else "Pin to top", color = colors.inkPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.PushPin, null, tint = colors.inkSecondary) },
                                onClick = {
                                    menuExpanded = false
                                    onTogglePin()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Move to Trash", color = colors.destructive) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = colors.destructive) },
                                onClick = {
                                    menuExpanded = false
                                    onMoveToTrash()
                                }
                            )
                        }
                    }
                }
            }

            val snippet = remember(note.blocks, note.pdfAnnotations, note.pdfPageCount, note.sourceType) {
                note.previewSnippet(140)
            }
            if (snippet.isNotBlank()) {
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = formatRelativeDate(note.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )

                SourceTypePill(sourceType = note.sourceType)

                if (!folderName.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = folderName,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    dotColor: androidx.compose.ui.graphics.Color? = null
) {
    val colors = EditorialTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.inkPrimary else colors.paperSurface,
        border = BorderStroke(1.dp, if (selected) colors.inkPrimary else colors.hairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.paperBackground else colors.inkPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onCreate: (String, NoteColorLabel) -> Unit
) {
    val colors = EditorialTheme.colors
    var name by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(NoteColorLabel.OCHRE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paperSurface,
        title = {
            Text("New folder", style = MaterialTheme.typography.headlineSmall, color = colors.inkPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                EditorialLabeledField(
                    label = "Folder name",
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Work, Study, Recipes…"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NoteColorLabel.entries.filter { it != NoteColorLabel.NONE }.forEach { label ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(colors.dotFor(label))
                                .clickable(role = Role.RadioButton) { selectedColor = label }
                                .padding(3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selectedColor == label) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(colors.paperSurface)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name.trim(), selectedColor) },
                enabled = name.isNotBlank()
            ) {
                Text("Create", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.inkSecondary)
            }
        }
    )
}

private fun formatRelativeDate(epochMs: Long): String {
    val diff = System.currentTimeMillis() - epochMs
    return when {
        diff < 60_000 -> "Just now"
        diff < 3_600_000 -> "${diff / 60_000}m ago"
        diff < 86_400_000 -> "${diff / 3_600_000}h ago"
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(epochMs))
    }
}
