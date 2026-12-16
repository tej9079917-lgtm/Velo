package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.browser.DownloadedMediaItem
import com.example.browser.PdfDocumentItem
import com.example.media.PdfEngine
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PdfToolsSheet(
    pdfEngine: PdfEngine,
    savedPdfs: List<PdfDocumentItem>,
    activePdf: PdfDocumentItem?,
    lastExportedImages: List<DownloadedMediaItem>,
    isBusy: Boolean,
    hasActiveWebPage: Boolean,
    activePageTitle: String,
    onImportPdfUri: (Uri) -> Unit,
    onImportPdfUriForImages: (Uri, (PdfDocumentItem) -> Unit) -> Unit,
    onConvertImagesToPdf: (List<Uri>, String) -> Unit,
    onConvertTextToPdf: (String, String) -> Unit,
    onConvertWebPageToPdf: () -> Unit,
    onOpenPdf: (PdfDocumentItem) -> Unit,
    onCloseActivePdf: () -> Unit,
    onExtractPdfToImages: (
        item: PdfDocumentItem,
        format: PdfEngine.PdfImageFormat,
        selectionMode: String,
        customRange: String,
        currentPageOneBased: Int,
        highDpi: Boolean
    ) -> Unit,
    onOpenExportedImage: (DownloadedMediaItem) -> Unit,
    onShareExportedImage: (DownloadedMediaItem) -> Unit,
    onClearExportedImages: () -> Unit,
    onOpenDownloadsFolder: () -> Unit,
    onExportPdfToUri: (PdfDocumentItem, Uri) -> Unit,
    onHidePdfInVault: (PdfDocumentItem) -> Unit,
    onDeletePdf: (PdfDocumentItem) -> Unit,
    onBeforeLaunchSystemPicker: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var pendingExportDoc by remember { mutableStateOf<Pair<PdfDocumentItem, Int>?>(null) }

    if (activePdf != null) {
        PdfReaderView(
            pdfEngine = pdfEngine,
            document = activePdf,
            isBusy = isBusy,
            lastExportedImages = lastExportedImages,
            onExportToUri = { uri -> onExportPdfToUri(activePdf, uri) },
            onRequestExtractImages = { currentPageOneBased ->
                pendingExportDoc = activePdf to currentPageOneBased
            },
            onOpenExportedImage = onOpenExportedImage,
            onShareExportedImage = onShareExportedImage,
            onHideInVault = { onHidePdfInVault(activePdf) },
            onBeforeLaunchSystemPicker = onBeforeLaunchSystemPicker,
            onClose = onCloseActivePdf
        )
        pendingExportDoc?.let { (doc, curPage) ->
            PdfToImagesExportDialog(
                document = doc,
                currentPageOneBased = curPage,
                onDismiss = { pendingExportDoc = null },
                onConfirm = { fmt, mode, range, highDpi ->
                    pendingExportDoc = null
                    onExtractPdfToImages(doc, fmt, mode, range, curPage, highDpi)
                }
            )
        }
        return
    }

    BackHandler(onBack = onDismiss)
    var showTextToPdfDialog by remember { mutableStateOf(false) }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportPdfUri(uri)
    }

    val pickPdfForImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportPdfUriForImages(uri) { importedDoc ->
                pendingExportDoc = importedDoc to 1
            }
        }
    }

    val pickImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onConvertImagesToPdf(uris, "Images_${uris.size}_Pages")
        }
    }

    val pickImagesFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onConvertImagesToPdf(uris, "Images_${uris.size}_Pages")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "PDF Viewer & Converter",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "PDF → PNG/JPG, Images/Webpage/Text → PDF",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Spacer(modifier = Modifier.width(8.dp))
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp).testTag("close_pdf_tools_button")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close PDF tools")
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "PDF Converters & Reader",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PdfActionCard(
                        icon = Icons.Default.Collections,
                        title = "PDF → Images",
                        subtitle = "PNG/JPG to Gallery",
                        accent = ShieldEmerald,
                        enabled = !isBusy,
                        onClick = {
                            onBeforeLaunchSystemPicker()
                            try {
                                pickPdfForImagesLauncher.launch(arrayOf("application/pdf", "application/octet-stream"))
                            } catch (_: Throwable) {
                                try { pickPdfForImagesLauncher.launch(arrayOf("*/*")) } catch (_: Throwable) {}
                            }
                        },
                        tag = "pdf_to_images_pick_button",
                        modifier = Modifier.weight(1f)
                    )
                    PdfActionCard(
                        icon = Icons.Default.FolderOpen,
                        title = "Open PDF",
                        subtitle = "Read from device",
                        accent = MaterialTheme.colorScheme.primary,
                        enabled = !isBusy,
                        onClick = {
                            onBeforeLaunchSystemPicker()
                            try {
                                openPdfLauncher.launch(arrayOf("application/pdf", "application/octet-stream"))
                            } catch (_: Throwable) {
                                try { openPdfLauncher.launch(arrayOf("*/*")) } catch (_: Throwable) {}
                            }
                        },
                        tag = "pdf_open_file_button",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PdfActionCard(
                        icon = Icons.Default.Language,
                        title = "Webpage → PDF",
                        subtitle = if (hasActiveWebPage) activePageTitle.take(24) else "Open a page first",
                        accent = MaterialTheme.colorScheme.tertiary,
                        enabled = hasActiveWebPage && !isBusy,
                        onClick = onConvertWebPageToPdf,
                        tag = "pdf_webpage_convert_button",
                        modifier = Modifier.weight(1f)
                    )
                    PdfActionCard(
                        icon = Icons.Default.Image,
                        title = "Images → PDF",
                        subtitle = "Combine photos",
                        accent = WarningAmber,
                        enabled = !isBusy,
                        onClick = {
                            onBeforeLaunchSystemPicker()
                            try {
                                pickImagesLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            } catch (_: Throwable) {
                                try { pickImagesFallbackLauncher.launch(arrayOf("image/*")) } catch (_: Throwable) {}
                            }
                        },
                        tag = "pdf_images_convert_button",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                PdfActionCard(
                    icon = Icons.Default.Description,
                    title = "Text / Notes → PDF",
                    subtitle = "Create clean paginated A4 PDF document",
                    accent = MaterialTheme.colorScheme.secondary,
                    enabled = !isBusy,
                    onClick = { showTextToPdfDialog = true },
                    tag = "pdf_text_convert_button",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Exported Page Images Strip (visible immediately after PDF -> Image conversion)
            if (lastExportedImages.isNotEmpty()) {
                item {
                    ExportedPdfImagesStrip(
                        images = lastExportedImages,
                        onOpenImage = onOpenExportedImage,
                        onShareImage = onShareExportedImage,
                        onOpenFolder = onOpenDownloadsFolder,
                        onClear = onClearExportedImages
                    )
                }
            }

            // Saved PDFs Library
            item {
                Text(
                    text = "Saved PDFs (${savedPdfs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            if (savedPdfs.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No PDFs saved yet. Pick any PDF with \"PDF → Images\" or \"Open PDF\", or convert a webpage, images, or text above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(savedPdfs, key = { it.id }) { doc ->
                    SavedPdfCard(
                        item = doc,
                        onOpen = { onOpenPdf(doc) },
                        onExtractImages = { pendingExportDoc = doc to 1 },
                        onHideInVault = { onHidePdfInVault(doc) },
                        onDelete = { onDeletePdf(doc) }
                    )
                }
            }
        }
    }

    pendingExportDoc?.let { (doc, curPage) ->
        PdfToImagesExportDialog(
            document = doc,
            currentPageOneBased = curPage,
            onDismiss = { pendingExportDoc = null },
            onConfirm = { fmt, mode, range, highDpi ->
                pendingExportDoc = null
                onExtractPdfToImages(doc, fmt, mode, range, curPage, highDpi)
            }
        )
    }

    if (showTextToPdfDialog) {
        var titleInput by remember { mutableStateOf("") }
        var bodyInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTextToPdfDialog = false },
            title = { Text("Text / Notes to PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Document Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = bodyInput,
                        onValueChange = { bodyInput = it },
                        label = { Text("Document Content") },
                        minLines = 5,
                        maxLines = 9,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (bodyInput.isNotBlank()) {
                            onConvertTextToPdf(titleInput.ifBlank { "Velo Document" }, bodyInput)
                            showTextToPdfDialog = false
                        }
                    },
                    enabled = bodyInput.isNotBlank()
                ) {
                    Text("Create PDF")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTextToPdfDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PdfToImagesExportDialog(
    document: PdfDocumentItem,
    currentPageOneBased: Int,
    onDismiss: () -> Unit,
    onConfirm: (
        format: PdfEngine.PdfImageFormat,
        selectionMode: String,
        customRange: String,
        highDpi: Boolean
    ) -> Unit
) {
    var selectedFormat by remember { mutableStateOf(PdfEngine.PdfImageFormat.PNG) }
    var selectionMode by remember { mutableStateOf("all") }
    var customRange by remember { mutableStateOf("1-${minOf(3, document.pageCount)}") }
    var highDpi by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("PDF → Images")
                Text(
                    text = "${document.title} (${document.pageCount} page${if (document.pageCount == 1) "" else "s"})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Image Format", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PdfEngine.PdfImageFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { selectedFormat = fmt },
                            label = { Text(fmt.label) },
                            modifier = Modifier.testTag("pdf_img_fmt_${fmt.ext}")
                        )
                    }
                }

                Text("Pages to Export", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectionMode == "all",
                        onClick = { selectionMode = "all" },
                        label = { Text("All (${document.pageCount})") },
                        modifier = Modifier.testTag("pdf_img_pages_all")
                    )
                    FilterChip(
                        selected = selectionMode == "current",
                        onClick = { selectionMode = "current" },
                        label = { Text("Page $currentPageOneBased") },
                        modifier = Modifier.testTag("pdf_img_pages_current")
                    )
                    FilterChip(
                        selected = selectionMode == "range",
                        onClick = { selectionMode = "range" },
                        label = { Text("Custom Range") },
                        modifier = Modifier.testTag("pdf_img_pages_range")
                    )
                }

                if (selectionMode == "range") {
                    OutlinedTextField(
                        value = customRange,
                        onValueChange = { customRange = it },
                        label = { Text("Page range (e.g. 1-3, 5)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_img_custom_range_input")
                    )
                }

                Text("Resolution Quality", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = highDpi,
                        onClick = { highDpi = true },
                        label = { Text("HD Crisp") }
                    )
                    FilterChip(
                        selected = !highDpi,
                        onClick = { highDpi = false },
                        label = { Text("Standard (Smaller)") }
                    )
                }

                Text(
                    text = "Saved directly to Downloads/Velo, Android Gallery, and Velo Downloads Manager.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedFormat, selectionMode, customRange, highDpi) },
                modifier = Modifier.testTag("confirm_pdf_to_images_button")
            ) {
                Text("Export ${selectedFormat.label}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ExportedPdfImagesStrip(
    images: List<DownloadedMediaItem>,
    onOpenImage: (DownloadedMediaItem) -> Unit,
    onShareImage: (DownloadedMediaItem) -> Unit,
    onOpenFolder: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        color = ShieldEmerald.copy(alpha = 0.08f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ShieldEmerald.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exported ${images.size} Image(s) to Downloads & Gallery",
                        style = MaterialTheme.typography.titleSmall,
                        color = ShieldEmerald
                    )
                    Text(
                        text = "Tap any page thumbnail to inspect or share",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onOpenFolder) { Text("Folder") }
                IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss exported preview", modifier = Modifier.size(16.dp))
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(images, key = { it.id }) { img ->
                    ExportedImageThumbCard(
                        item = img,
                        onOpen = { onOpenImage(img) },
                        onShare = { onShareImage(img) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportedImageThumbCard(
    item: DownloadedMediaItem,
    onOpen: () -> Unit,
    onShare: () -> Unit
) {
    var thumb by remember(item.localPath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.localPath) {
        thumb = withContext(Dispatchers.IO) {
            try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(item.localPath, opts)
            } catch (_: Exception) {
                null
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .width(122.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
    ) {
        Column(modifier = Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.formatLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onShare, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Share, contentDescription = "Share exported image", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun PdfReaderView(
    pdfEngine: PdfEngine,
    document: PdfDocumentItem,
    isBusy: Boolean,
    lastExportedImages: List<DownloadedMediaItem>,
    onExportToUri: (Uri) -> Unit,
    onRequestExtractImages: (currentPageOneBased: Int) -> Unit,
    onOpenExportedImage: (DownloadedMediaItem) -> Unit,
    onShareExportedImage: (DownloadedMediaItem) -> Unit,
    onHideInVault: () -> Unit,
    onBeforeLaunchSystemPicker: () -> Unit = {},
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    var currentPage by remember(document.filePath) { mutableIntStateOf(0) }
    var zoomScale by remember(document.filePath) { mutableFloatStateOf(1.4f) }
    var invertColors by remember { mutableStateOf(false) }
    var renderedBitmap by remember(document.filePath) { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(true) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) onExportToUri(uri)
    }

    LaunchedEffect(document.filePath, currentPage, zoomScale, invertColors) {
        isRendering = true
        val bmp = pdfEngine.renderPdfPage(
            filePath = document.filePath,
            pageIndex = currentPage,
            scale = zoomScale,
            invertColors = invertColors
        )
        renderedBitmap = bmp
        isRendering = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (invertColors) Color(0xFF0B0F19) else MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(48.dp).testTag("close_pdf_reader_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back from PDF reader")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Page ${currentPage + 1} of ${document.pageCount} • ${(zoomScale / 1.4f * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(6.dp))
            }
            IconButton(
                onClick = { invertColors = !invertColors },
                modifier = Modifier.size(48.dp).testTag("pdf_invert_toggle_button")
            ) {
                Icon(
                    imageVector = if (invertColors) Icons.Default.LightMode else Icons.Default.DarkMode,
                    contentDescription = "Toggle PDF night mode"
                )
            }
            IconButton(
                onClick = {
                    onBeforeLaunchSystemPicker()
                    try {
                        exportLauncher.launch("${document.title}.pdf")
                    } catch (_: Throwable) {
                    }
                },
                modifier = Modifier.size(48.dp).testTag("pdf_export_button")
            ) {
                Icon(Icons.Default.FileDownload, contentDescription = "Export PDF")
            }
            if (!document.deleteTempFileOnClose) {
                IconButton(
                    onClick = onHideInVault,
                    modifier = Modifier.size(48.dp).testTag("pdf_hide_vault_button")
                ) {
                    Icon(Icons.Default.EnhancedEncryption, contentDescription = "Hide PDF in Secret Vault")
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(if (invertColors) Color(0xFF0B0F19) else MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            val bmp = renderedBitmap
            if (bmp != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF Page ${currentPage + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    )
                }
            }
            if (isRendering) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        if (lastExportedImages.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(lastExportedImages, key = { it.id }) { img ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.clickable { onOpenExportedImage(img) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = ShieldEmerald, modifier = Modifier.size(16.dp))
                            Text(img.title.take(20), style = MaterialTheme.typography.labelSmall)
                            IconButton(onClick = { onShareExportedImage(img) }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Share, contentDescription = "Share image", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { if (currentPage > 0) currentPage-- },
                        enabled = currentPage > 0,
                        modifier = Modifier.size(48.dp).testTag("pdf_prev_page_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous page")
                    }
                    Text(
                        text = "${currentPage + 1}/${document.pageCount}",
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                    IconButton(
                        onClick = { if (currentPage < document.pageCount - 1) currentPage++ },
                        enabled = currentPage < document.pageCount - 1,
                        modifier = Modifier.size(48.dp).testTag("pdf_next_page_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next page")
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { zoomScale = (zoomScale - 0.35f).coerceAtLeast(0.8f) },
                        modifier = Modifier.size(44.dp).testTag("pdf_zoom_out_button")
                    ) {
                        Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
                    }
                    IconButton(
                        onClick = { zoomScale = (zoomScale + 0.35f).coerceAtMost(2.8f) },
                        modifier = Modifier.size(44.dp).testTag("pdf_zoom_in_button")
                    ) {
                        Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
                    }
                    if (!document.deleteTempFileOnClose) {
                        TextButton(
                            onClick = { onRequestExtractImages(currentPage + 1) },
                            modifier = Modifier.testTag("pdf_reader_to_images_button")
                        ) {
                            Text("To Images")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfActionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier
) {
    val alpha = if (enabled) 1f else 0.45f
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .height(104.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(accent.copy(alpha = 0.16f * alpha), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent.copy(alpha = alpha), modifier = Modifier.size(20.dp))
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SavedPdfCard(
    item: PdfDocumentItem,
    onOpen: () -> Unit,
    onExtractImages: () -> Unit,
    onHideInVault: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val kb = (item.byteSize / 1024L).coerceAtLeast(1L)
                    Text(
                        text = "${item.pageCount} page(s) • $kb KB",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete PDF", tint = MaterialTheme.colorScheme.error)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen, modifier = Modifier.weight(1f)) {
                    Text("View")
                }
                OutlinedButton(
                    onClick = onExtractImages,
                    modifier = Modifier.testTag("saved_pdf_to_images_${item.id}")
                ) {
                    Text("To Images")
                }
                OutlinedButton(onClick = onHideInVault) {
                    Icon(Icons.Default.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Vault")
                }
            }
        }
    }
}
