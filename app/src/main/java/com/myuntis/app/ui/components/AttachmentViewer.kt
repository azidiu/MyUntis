package com.myuntis.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class PreviewItem(
    val id: String,
    val name: String,
    val mime: String
) {
    val isImage: Boolean get() = mime.startsWith("image/", ignoreCase = true)
    val isPdf: Boolean get() = mime.equals("application/pdf", ignoreCase = true)
}

data class LoadedPreviewFile(
    val file: File,
    val resolvedMime: String = "",
    val resolvedName: String = ""
)

sealed interface PreviewLoadState<out T> {
    data object Loading : PreviewLoadState<Nothing>
    data object Failed : PreviewLoadState<Nothing>
    data class Ready<T>(val value: T) : PreviewLoadState<T>
}

suspend fun decodeSampledBitmap(file: File, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}

@Composable
fun InAppAttachmentViewer(
    items: List<PreviewItem>,
    startIndex: Int,
    loadFile: suspend (PreviewItem) -> LoadedPreviewFile?,
    onOpenExternal: (PreviewItem, LoadedPreviewFile?) -> Unit,
    onSave: ((PreviewItem, LoadedPreviewFile?) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    if (items.isEmpty()) {
        onDismiss()
        return
    }
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, items.lastIndex)) }
    val item = items[index]
    var loadedFile by remember(item.id) { mutableStateOf<LoadedPreviewFile?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, "Schließen", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = loadedFile?.resolvedName?.ifBlank { item.name } ?: item.name,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (items.size > 1) {
                            Text(
                                text = "${index + 1} von ${items.size}",
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    if (items.size > 1) {
                        IconButton(onClick = { if (index > 0) index-- }, enabled = index > 0) {
                            Icon(
                                Icons.Outlined.ChevronLeft,
                                "Vorherige",
                                tint = Color.White.copy(alpha = if (index > 0) 1f else 0.3f)
                            )
                        }
                        IconButton(
                            onClick = { if (index < items.lastIndex) index++ },
                            enabled = index < items.lastIndex
                        ) {
                            Icon(
                                Icons.Outlined.ChevronRight,
                                "Nächste",
                                tint = Color.White.copy(alpha = if (index < items.lastIndex) 1f else 0.3f)
                            )
                        }
                    }
                    if (onSave != null) {
                        IconButton(onClick = { onSave(item, loadedFile) }) {
                            Icon(Icons.Outlined.Download, "In Downloads speichern", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { onOpenExternal(item, loadedFile) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, "In anderer App öffnen", tint = Color.White)
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(item.id) {
                        val state by produceState<PreviewLoadState<LoadedPreviewFile>>(
                            PreviewLoadState.Loading,
                            item.id
                        ) {
                            val res = loadFile(item)
                            loadedFile = res
                            value = res?.let { PreviewLoadState.Ready(it) } ?: PreviewLoadState.Failed
                        }
                        when (val s = state) {
                            PreviewLoadState.Loading ->
                                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                            PreviewLoadState.Failed ->
                                ViewerMessage("Die Datei konnte nicht geladen werden.")
                            is PreviewLoadState.Ready -> {
                                val effectiveMime = s.value.resolvedMime.ifBlank { item.mime }
                                when {
                                    effectiveMime.startsWith("image/", ignoreCase = true) ->
                                        ImagePreview(s.value.file, item.name)
                                    effectiveMime.equals("application/pdf", ignoreCase = true) ||
                                        s.value.file.extension.equals("pdf", ignoreCase = true) ->
                                        PdfPreview(s.value.file)
                                    else ->
                                        UnsupportedPreviewFallback(
                                            onOpenExternal = { onOpenExternal(item, s.value) }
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
private fun BoxScope.UnsupportedPreviewFallback(onOpenExternal: () -> Unit) {
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Dieses Dateiformat kann nicht direkt in der Vorschau angezeigt werden.",
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Button(onClick = onOpenExternal) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("In anderer App öffnen")
        }
    }
}

@Composable
private fun BoxScope.ViewerMessage(text: String) {
    Text(
        text = text,
        color = Color.White,
        textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.Center).padding(32.dp)
    )
}

@Composable
private fun BoxScope.ImagePreview(file: File, name: String) {
    val state by produceState<PreviewLoadState<ImageBitmap>>(PreviewLoadState.Loading, file) {
        value = decodeSampledBitmap(file, 2400)?.let {
            PreviewLoadState.Ready(it.asImageBitmap())
        } ?: PreviewLoadState.Failed
    }
    when (val s = state) {
        PreviewLoadState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        PreviewLoadState.Failed -> ViewerMessage("Das Bild kann nicht angezeigt werden.")
        is PreviewLoadState.Ready -> ZoomableImage(s.value, name)
    }
}

@Composable
private fun ZoomableImage(bitmap: ImageBitmap, description: String) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(bitmap) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    offset = if (scale <= 1f) Offset.Zero else offset + pan
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = description,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit
        )
    }
}

private class PdfHolder(val renderer: PdfRenderer, val pfd: ParcelFileDescriptor) {
    val lock = Mutex()
    fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

@Composable
private fun BoxScope.PdfPreview(file: File) {
    val holder by produceState<PreviewLoadState<PdfHolder>>(PreviewLoadState.Loading, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    PreviewLoadState.Ready(PdfHolder(PdfRenderer(pfd), pfd))
                } catch (e: Exception) {
                    pfd.close()
                    throw e
                }
            }.getOrElse { PreviewLoadState.Failed }
        }
    }

    DisposableEffect(holder) {
        val h = holder
        onDispose { if (h is PreviewLoadState.Ready) h.value.close() }
    }

    when (val h = holder) {
        PreviewLoadState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        PreviewLoadState.Failed -> ViewerMessage(
            "Dieses PDF kann hier nicht angezeigt werden.\nTippe oben auf „In anderer App öffnen“."
        )
        is PreviewLoadState.Ready -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
            val renderWidth = (widthPx * 1.5f).toInt().coerceIn(600, 1800)
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(h.value.renderer.pageCount) { i -> PdfPage(h.value, i, renderWidth) }
            }
        }
    }
}

@Composable
private fun PdfPage(holder: PdfHolder, index: Int, renderWidth: Int) {
    val page by produceState<PreviewLoadState<ImageBitmap>>(PreviewLoadState.Loading, holder, index) {
        value = withContext(Dispatchers.IO) {
            holder.lock.withLock {
                runCatching {
                    val p = holder.renderer.openPage(index)
                    try {
                        val scale = renderWidth.toFloat() / p.width
                        val bitmap = Bitmap.createBitmap(
                            renderWidth,
                            (p.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        PreviewLoadState.Ready(bitmap.asImageBitmap())
                    } finally {
                        p.close()
                    }
                }.getOrElse { PreviewLoadState.Failed }
            }
        }
    }

    when (val s = page) {
        is PreviewLoadState.Ready ->
            Image(s.value, "Seite ${index + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
        else -> Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.707f)
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            if (s == PreviewLoadState.Failed) Text("Seite ${index + 1} fehlt", color = Color.White)
            else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Color.White)
        }
    }
}
