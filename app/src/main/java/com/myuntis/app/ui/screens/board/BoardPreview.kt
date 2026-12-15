package com.myuntis.app.ui.screens.board

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.myuntis.app.data.network.model.BoardAttachment
import com.myuntis.app.ui.components.InAppAttachmentViewer
import com.myuntis.app.ui.components.LoadedPreviewFile
import com.myuntis.app.ui.components.PreviewItem
import com.myuntis.app.ui.components.decodeSampledBitmap
import java.io.File

data class ViewerState(val items: List<BoardAttachment>, val index: Int)

fun BoardAttachment.isImage() = mime.startsWith("image/")
fun BoardAttachment.isPdf()   = mime == "application/pdf"
fun BoardAttachment.canPreview() = isImage() || isPdf()

private sealed interface Load<out T> {
    object Loading : Load<Nothing>
    object Failed : Load<Nothing>
    class Ready<T>(val value: T) : Load<T>
}

private object ThumbCache {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    fun get(id: String): Bitmap? = cache.get(id)
    fun put(id: String, bitmap: Bitmap) { cache.put(id, bitmap) }
}

// ── Thumbnail inside a post ───────────────────────────────────
@Composable
fun ImageThumb(
    att: BoardAttachment,
    loadFile: suspend (BoardAttachment) -> File?,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val state by produceState<Load<ImageBitmap>>(
        initialValue = ThumbCache.get(att.id)?.let { Load.Ready(it.asImageBitmap()) } ?: Load.Loading,
        key1 = att.id
    ) {
        if (value is Load.Ready) return@produceState
        val bitmap = loadFile(att)?.let { decodeSampledBitmap(it, 500) }
        value = if (bitmap != null) {
            ThumbCache.put(att.id, bitmap)
            Load.Ready(bitmap.asImageBitmap())
        } else Load.Failed
    }

    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        when (val s = state) {
            is Load.Ready -> Image(
                s.value, att.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop
            )
            Load.Failed -> Icon(
                Icons.Outlined.BrokenImage, "Bild konnte nicht geladen werden",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Load.Loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
}

// ── Full-screen viewer ────────────────────────────────────────
@Composable
fun AttachmentViewer(
    items: List<BoardAttachment>,
    startIndex: Int,
    loadFile: suspend (BoardAttachment) -> File?,
    onOpenExternal: (BoardAttachment) -> Unit,
    onSave: (BoardAttachment) -> Unit,
    onDismiss: () -> Unit
) {
    val byId = remember(items) { items.associateBy { it.id } }
    val previewItems = remember(items) { items.map { PreviewItem(it.id, it.name, it.mime) } }
    InAppAttachmentViewer(
        items = previewItems,
        startIndex = startIndex,
        loadFile = { p ->
            val att = byId[p.id] ?: return@InAppAttachmentViewer null
            loadFile(att)?.let { LoadedPreviewFile(it, att.mime, att.name) }
        },
        onOpenExternal = { p, _ -> byId[p.id]?.let(onOpenExternal) },
        onSave = { p, _ -> byId[p.id]?.let(onSave) },
        onDismiss = onDismiss
    )
}