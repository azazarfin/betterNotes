package com.betternotes.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.betternotes.app.domain.io.NoteExporter
import com.betternotes.app.domain.model.Note
import com.betternotes.app.domain.model.PdfAnnotation
import com.betternotes.app.domain.parser.KeyboardCueDetector
import com.betternotes.app.ui.components.EditorialPrimaryButton
import com.betternotes.app.ui.components.annotationIcon
import com.betternotes.app.ui.theme.EditorialTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Memory-bounded, mutex-synchronized PDF renderer holder.
 * - Opened off the main thread.
 * - Caches rendered page bitmaps in an [LruCache] capped to 1/8th heap (max 32 MB) so scrolling
 *   or zooming multi-page PDFs never triggers OOM.
 * - Coordinates native teardown with [mutex] so closing while a page is mid-render never crashes.
 */
private class SafePdfRendererHolder private constructor(
    private val pfd: ParcelFileDescriptor?,
    private val renderer: PdfRenderer?
) {
    private val mutex = Mutex()
    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var closed = false

    val pageCount: Int = renderer?.pageCount ?: 0

    private val bitmapCache: LruCache<String, Bitmap> = run {
        val maxKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L)
            .coerceIn(8 * 1024L, 32 * 1024L)
            .toInt()
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    suspend fun renderPage(index: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val r = renderer ?: return@withContext null
        if (closed || index !in 0 until pageCount) return@withContext null
        val cacheKey = "${index}_$targetWidthPx"
        bitmapCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }
        mutex.withLock {
            if (closed) return@withLock null
            bitmapCache.get(cacheKey)?.let { cached ->
                if (!cached.isRecycled) return@withLock cached
            }
            runCatching {
                r.openPage(index).use { page ->
                    val safeW = targetWidthPx.coerceIn(320, MAX_RENDER_WIDTH_PX)
                    val scale = safeW.toFloat() / page.width.coerceAtLeast(1)
                    val heightPx = (page.height * scale).roundToInt().coerceIn(1, MAX_RENDER_HEIGHT_PX)
                    val bmp = createBitmap(safeW, heightPx, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmapCache.put(cacheKey, bmp)
                    bmp
                }
            }.getOrNull()
        }
    }

    fun closeAsync() {
        closed = true
        closeScope.launch {
            mutex.withLock {
                bitmapCache.evictAll()
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }
    }

    companion object {
        private const val MAX_RENDER_WIDTH_PX = 1600
        private const val MAX_RENDER_HEIGHT_PX = 2800

        suspend fun open(filePath: String): SafePdfRendererHolder = withContext(Dispatchers.IO) {
            val file = File(filePath)
            val opened = if (file.exists()) {
                runCatching {
                    val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    val r = PdfRenderer(fd)
                    fd to r
                }.getOrNull()
            } else null
            SafePdfRendererHolder(opened?.first, opened?.second)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    note: Note,
    onSaveNote: (Note) -> Unit,
    onExtractToEditableNote: (String, String) -> Unit,
    onMoveToTrash: (Note) -> Unit,
    onBack: () -> Unit
) {
    val colors = EditorialTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var draft by remember(note.id) { mutableStateOf(note) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var showOverflow by remember { mutableStateOf(false) }
    var showAnnotationsSheet by remember { mutableStateOf(false) }
    var selectedAnnotation by remember { mutableStateOf<PdfAnnotation?>(null) }

    var composerPageIndex by remember { mutableIntStateOf(-1) }
    var composerX by remember { mutableFloatStateOf(0.5f) }
    var composerY by remember { mutableFloatStateOf(0.25f) }
    var composerText by remember { mutableStateOf("") }
    val composerFocusRequester = remember { FocusRequester() }

    LaunchedEffect(composerPageIndex) {
        if (composerPageIndex >= 0) {
            runCatching { composerFocusRequester.requestFocus() }
        }
    }

    // Open PdfRenderer off the Main thread
    val holderState = produceState<Pair<Boolean, SafePdfRendererHolder?>>(
        initialValue = true to null,
        key1 = draft.pdfLocalPath
    ) {
        val path = draft.pdfLocalPath
        value = if (path.isNullOrBlank()) {
            false to null
        } else {
            false to SafePdfRendererHolder.open(path)
        }
    }
    val isLoadingDocument = holderState.value.first
    val holder = holderState.value.second

    DisposableEffect(holder) {
        onDispose { holder?.closeAsync() }
    }

    val totalPages = holder?.pageCount ?: draft.pdfPageCount
    val currentVisiblePage by remember(totalPages) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages.coerceAtLeast(1))
        }
    }

    val screenWidthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.toPx()
    }.roundToInt().coerceIn(540, 1200)

    fun commitAnnotation() {
        val raw = composerText.trim()
        if (raw.isEmpty() || composerPageIndex < 0) {
            composerPageIndex = -1
            composerText = ""
            return
        }
        val (kind, cleanText) = KeyboardCueDetector.parsePdfAnnotationInput(raw)
        val newAnn = PdfAnnotation(
            pageIndex = composerPageIndex,
            xFraction = composerX,
            yFraction = composerY,
            kind = kind,
            text = cleanText
        )
        val updated = draft.copy(pdfAnnotations = draft.pdfAnnotations + newAnn)
        draft = updated
        onSaveNote(updated)
        composerPageIndex = -1
        composerText = ""
        scope.launch {
            snackbarHostState.showSnackbar("Added ${kind.displayName} note on page ${newAnn.pageIndex + 1}")
        }
    }

    Scaffold(
        containerColor = colors.paperBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.paperSurface)
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to notes", tint = colors.inkPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = draft.title.ifBlank { draft.sourceFileName ?: "PDF Document" },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (totalPages > 0) {
                            "Page $currentVisiblePage of $totalPages · ${draft.pdfAnnotations.size} notes"
                        } else {
                            "PDF document"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted
                    )
                }

                IconButton(
                    onClick = { showAnnotationsSheet = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkBorder,
                        contentDescription = "View all PDF annotations",
                        tint = if (draft.pdfAnnotations.isNotEmpty()) colors.accent else colors.inkSecondary
                    )
                }

                Box {
                    IconButton(onClick = { showOverflow = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.MoreVert, "More PDF options", tint = colors.inkSecondary)
                    }
                    DropdownMenu(
                        expanded = showOverflow,
                        onDismissRequest = { showOverflow = false },
                        containerColor = colors.paperSurface
                    ) {
                        DropdownMenuItem(
                            text = { Text("Extract text to editable note", color = colors.inkPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Description, null, tint = colors.accent) },
                            onClick = {
                                showOverflow = false
                                draft.pdfLocalPath?.let { path ->
                                    onExtractToEditableNote(path, draft.title)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Export annotations as PDF", color = colors.inkPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null, tint = colors.inkSecondary) },
                            onClick = {
                                showOverflow = false
                                scope.launch {
                                    runCatching {
                                        val out = NoteExporter.exportToPdfFile(context, draft)
                                        NoteExporter.sharePdf(context, out)
                                    }
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share annotations text", color = colors.inkPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Share, null, tint = colors.inkSecondary) },
                            onClick = {
                                showOverflow = false
                                NoteExporter.shareText(context, draft)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Move to Trash", color = colors.destructive) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = colors.destructive) },
                            onClick = {
                                showOverflow = false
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
                HorizontalDivider(color = colors.hairlineBorder)
                if (composerPageIndex >= 0) {
                    val (liveKind, _) = KeyboardCueDetector.parsePdfAnnotationInput(composerText)
                    val tone = colors.toneFor(liveKind)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(tone.pillBg)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = annotationIcon(liveKind),
                                    contentDescription = null,
                                    tint = tone.ink,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "${liveKind.displayName} · Page ${composerPageIndex + 1}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = tone.ink
                                )
                            }
                            IconButton(
                                onClick = {
                                    composerPageIndex = -1
                                    composerText = ""
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Close, "Cancel note", tint = colors.inkMuted, modifier = Modifier.size(18.dp))
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.paperSurfaceVariant)
                                .border(1.dp, tone.border, RoundedCornerShape(12.dp))
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                                if (composerText.isEmpty()) {
                                    Text(
                                        text = "Type ! important, ? question, Tip:, or any note…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkMuted
                                    )
                                }
                                BasicTextField(
                                    value = composerText,
                                    onValueChange = { composerText = it },
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkPrimary),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(composerFocusRequester)
                                )
                            }
                            IconButton(
                                onClick = ::commitAnnotation,
                                enabled = composerText.isNotBlank()
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Save annotation",
                                    tint = if (composerText.isNotBlank()) colors.accent else colors.inkMuted
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Tap anywhere on a page to drop a note",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { zoomScale = (zoomScale - 0.2f).coerceAtLeast(0.85f) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Rounded.ZoomOut, "Zoom out", tint = colors.inkSecondary)
                            }
                            IconButton(
                                onClick = { zoomScale = (zoomScale + 0.2f).coerceAtMost(1.8f) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Rounded.ZoomIn, "Zoom in", tint = colors.inkSecondary)
                            }
                            Surface(
                                onClick = {
                                    composerPageIndex = (currentVisiblePage - 1).coerceAtLeast(0)
                                    composerX = 0.82f
                                    composerY = 0.16f
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = colors.accentSoft
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.AddComment, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Annotate", style = MaterialTheme.typography.labelLarge, color = colors.accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (isLoadingDocument) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.accent)
            }
        } else if (holder == null || totalPages == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.PictureAsPdf, null, tint = colors.inkMuted, modifier = Modifier.size(44.dp))
                    Text(
                        text = "PDF file is stored on the original device",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary
                    )
                    Text(
                        text = "Your ${draft.pdfAnnotations.size} encrypted annotations are synced and viewable from the bookmark button above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary
                    )
                    EditorialPrimaryButton(
                        text = "View saved annotations",
                        onClick = { showAnnotationsSheet = true }
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(count = totalPages, key = { it }) { pageIndex ->
                    val pageAnnotations = remember(draft.pdfAnnotations, pageIndex) {
                        draft.pdfAnnotations.filter { it.pageIndex == pageIndex }
                    }
                    PdfPageCard(
                        holder = holder,
                        pageIndex = pageIndex,
                        baseWidthPx = screenWidthPx,
                        zoomScale = zoomScale,
                        annotations = pageAnnotations,
                        onTapPage = { xFrac, yFrac ->
                            composerPageIndex = pageIndex
                            composerX = xFrac
                            composerY = yFrac
                        },
                        onTapAnnotationPin = { selectedAnnotation = it }
                    )
                }
            }
        }
    }

    selectedAnnotation?.let { ann ->
        val tone = colors.toneFor(ann.kind)
        ModalBottomSheet(
            onDismissRequest = { selectedAnnotation = null },
            containerColor = colors.paperSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(tone.pillBg)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(annotationIcon(ann.kind), null, tint = tone.ink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${ann.kind.displayName} · Page ${ann.pageIndex + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = tone.ink
                        )
                    }
                    IconButton(
                        onClick = {
                            val updated = draft.copy(
                                pdfAnnotations = draft.pdfAnnotations.filterNot { it.id == ann.id }
                            )
                            draft = updated
                            onSaveNote(updated)
                            selectedAnnotation = null
                        }
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete annotation", tint = colors.destructive)
                    }
                }
                Text(
                    text = ann.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.inkPrimary
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showAnnotationsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAnnotationsSheet = false },
            containerColor = colors.paperSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Annotations (${draft.pdfAnnotations.size})",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.inkPrimary
                )
                if (draft.pdfAnnotations.isEmpty()) {
                    Text(
                        text = "Tap anywhere on a PDF page to attach a typed note, question, or important callout.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 20.dp)
                    ) {
                        items(draft.pdfAnnotations.sortedBy { it.pageIndex }, key = { it.id }) { ann ->
                            val tone = colors.toneFor(ann.kind)
                            Surface(
                                onClick = {
                                    showAnnotationsSheet = false
                                    scope.launch { listState.animateScrollToItem(ann.pageIndex) }
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = tone.container,
                                border = BorderStroke(1.dp, tone.border)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(annotationIcon(ann.kind), null, tint = tone.ink, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "${ann.kind.displayName} · Page ${ann.pageIndex + 1}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = tone.ink
                                        )
                                    }
                                    Text(
                                        text = ann.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageCard(
    holder: SafePdfRendererHolder,
    pageIndex: Int,
    baseWidthPx: Int,
    zoomScale: Float,
    annotations: List<PdfAnnotation>,
    onTapPage: (Float, Float) -> Unit,
    onTapAnnotationPin: (PdfAnnotation) -> Unit
) {
    val colors = EditorialTheme.colors
    val clampedZoom = zoomScale.coerceIn(0.85f, 1.8f)
    val targetWidth = (baseWidthPx * clampedZoom).roundToInt().coerceIn(540, 1600)

    var bmp by remember(holder, pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(holder, pageIndex, targetWidth) {
        val rendered = holder.renderPage(pageIndex, targetWidth)
        if (rendered != null) {
            bmp = rendered
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Page ${pageIndex + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
            modifier = Modifier.padding(start = 4.dp)
        )

        val currentBmp = bmp?.takeIf { !it.isRecycled }
        val aspect = if (currentBmp != null && currentBmp.height > 0) {
            currentBmp.width.toFloat() / currentBmp.height.toFloat()
        } else 0.707f

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val zoomedWidth = maxWidth * clampedZoom
            val horizontalModifier = if (clampedZoom > 1.01f) {
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxWidth()
            }
            Box(
                modifier = horizontalModifier,
                contentAlignment = Alignment.Center
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .width(zoomedWidth)
                        .aspectRatio(aspect)
                        .shadow(2.dp, RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.paperSurface)
                        .border(1.dp, colors.hairlineBorder, RoundedCornerShape(12.dp))
                        .pointerInput(pageIndex) {
                            detectTapGestures { offset ->
                                val xf = (offset.x / size.width.toFloat()).coerceIn(0.06f, 0.94f)
                                val yf = (offset.y / size.height.toFloat()).coerceIn(0.06f, 0.94f)
                                onTapPage(xf, yf)
                            }
                        }
                ) {
                    if (currentBmp != null) {
                        Image(
                            bitmap = currentBmp.asImageBitmap(),
                            contentDescription = "PDF page ${pageIndex + 1}",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                color = colors.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    val widthPx = constraints.maxWidth.toFloat()
                    val heightPx = constraints.maxHeight.toFloat()
                    annotations.forEach { ann ->
                        val tone = colors.toneFor(ann.kind)
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = (ann.xFraction * widthPx - 18.dp.toPx()).roundToInt().coerceAtLeast(4),
                                        y = (ann.yFraction * heightPx - 18.dp.toPx()).roundToInt().coerceAtLeast(4)
                                    )
                                }
                                .size(34.dp)
                                .shadow(3.dp, CircleShape)
                                .clip(CircleShape)
                                .background(tone.container)
                                .border(1.5.dp, tone.ink, CircleShape)
                                .clickable { onTapAnnotationPin(ann) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = annotationIcon(ann.kind),
                                contentDescription = "${ann.kind.displayName}: ${ann.text}",
                                tint = tone.ink,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
