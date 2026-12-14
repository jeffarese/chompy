package com.jeffarese.rexmobile.ui.acp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.ui.Rex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

internal data class ChatImage(val name: String, val asset: String = "", val uri: String = "")

internal class MediaViewer(val client: AcpClient) {
    var link by mutableStateOf<Destination?>(null)
    var gallery by mutableStateOf<List<ChatImage>>(emptyList())
    var index by mutableIntStateOf(0)
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val lock = Mutex()

    fun open(images: List<ChatImage>, selected: Int) {
        gallery = images
        index = selected
    }

    /** Assets are content addressed. A project path is only fetched after a tap,
     * and may have changed since the previous preview. */
    suspend fun load(image: ChatImage): Bitmap? = lock.withLock {
        if (image.asset.isNotEmpty()) cache.get(image.asset)?.let { return it }
        val bytes = client.image(image.asset, image.uri) ?: return null
        val bitmap = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w !in 1..16384 || h !in 1..16384 || w.toLong() * h > 32_000_000L) return@withContext null
            val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
            while (maxOf(w, h) / opts.inSampleSize > 2048) opts.inSampleSize *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
        if (bitmap != null && image.asset.isNotEmpty()) cache.put(image.asset, bitmap)
        bitmap
    }
}

internal val LocalMedia = staticCompositionLocalOf<MediaViewer?> { null }

@Composable
internal fun MediaRows(item: JsonObject) {
    val viewer = LocalMedia.current ?: return
    val attachments = item.rows("attachments")
    val media = item.rows("media")
    val images = buildList {
        for (row in attachments + media) {
            val asset = row.obj("preview")?.string("asset") ?: row.string("asset")
            val name = row.string("name").ifBlank { "Image" }
            val uri = row.string("uri")
            if (asset.isNotBlank()) add(ChatImage(name, asset))
            else if (imagePath(uri) && destination(uri) == null) add(ChatImage(name, uri = uri))
        }
    }
    if (images.isNotEmpty()) {
        Row(Modifier.padding(top = 9.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            images.forEachIndexed { index, image ->
                if (style.enabled("showImages") && image.asset.isNotEmpty()) {
                    Box(Modifier.size(if (images.size > 1) 146.dp else 196.dp, 120.dp).panel(14.dp)
                        .clickable(onClickLabel = "Preview ${image.name}") { viewer.open(images, index) },
                        contentAlignment = Alignment.Center) {
                        LoadedImage(viewer, image, Modifier.fillMaxSize())
                    }
                } else Chip(image.name, Icons.Outlined.Image) { viewer.open(images, index) }
            }
        }
    }
    val files = attachments.filter { it.obj("preview") == null } +
        media.filter { it.flag("unavailable") || (it.string("uri").isNotBlank() && !imagePath(it.string("uri")) && destination(it.string("uri")) == null) }
    for (row in files) {
        Row(Modifier.padding(top = 7.dp).panel(12.dp).padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, null, tint = Rex.textDim, modifier = Modifier.size(16.dp))
            Text(row.string("name").ifBlank { "File" }, color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (style.enabled("showLinks")) {
        val text = item.string("text")
        val links = remember(media, text) {
            (media.mapNotNull { destination(it.string("uri"), it.string("name")) } + proseLinks(text)).distinctBy { it.uri }
        }
        for (link in links) {
            Row(
                Modifier.fillMaxWidth().padding(top = 7.dp).panel(15.dp)
                    .clickable(role = Role.Button, onClickLabel = "Inspect link") { viewer.link = link }
                    .padding(start = 11.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(30.dp).background(style.accent.copy(.14f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Language, null, tint = style.accent, modifier = Modifier.size(17.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(link.name, color = Rex.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(link.host, color = Rex.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                CopyAction(link.uri, "Copy link")
                Icon(Icons.Outlined.ChevronRight, null, tint = Rex.textDim, modifier = Modifier.size(17.dp))
            }
        }
    }
}

@Composable
private fun LoadedImage(viewer: MediaViewer, image: ChatImage, modifier: Modifier) {
    var bitmap by remember(viewer, image) { mutableStateOf<Bitmap?>(null) }
    var finished by remember(viewer, image) { mutableStateOf(false) }
    val ready = viewer.client.ready
    LaunchedEffect(viewer, image, ready) {
        if (ready && bitmap == null) {
            finished = false
            bitmap = viewer.load(image)
            finished = true
        }
    }
    val value = bitmap
    when {
        value != null -> Image(value.asImageBitmap(), image.name, modifier, contentScale = ContentScale.Fit)
        !finished && ready -> CircularProgressIndicator(Modifier.size(18.dp), color = style.accent, strokeWidth = 2.dp)
        else -> Text("Preview unavailable", color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
    }
}

@Composable
internal fun MediaDialogs(viewer: MediaViewer) {
    viewer.link?.let { link ->
        val handler = LocalUriHandler.current
        var failed by remember { mutableStateOf(false) }
        ChatSheet("Link destination", { viewer.link = null }) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Language, null, tint = style.accent, modifier = Modifier.size(19.dp))
                    Text(link.host, color = style.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                SelectionContainer {
                    Text(link.uri, fontFamily = Rex.mono, color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 14.dp))
                }
                if (failed) Text("No browser could open this link.", color = Rex.error, fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CopyAction(link.uri, "Copy URL")
                Primary("Open in browser", Modifier.weight(1f), Icons.AutoMirrored.Outlined.OpenInNew) {
                    runCatching { handler.openUri(link.uri) }.onSuccess { viewer.link = null }.onFailure { failed = true }
                }
            }
        }
    }
    val gallery = viewer.gallery
    val current = gallery.getOrNull(viewer.index) ?: return
    fun close() { viewer.gallery = emptyList() }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Rex.bg).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(current.name, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                ActionIcon(Icons.Outlined.Close, "Close preview", color = Rex.text, onClick = ::close)
            }
            key(current) {
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val transform = rememberTransformableState { zoom, pan, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        val x = width * (scale - 1f) / 2f
                        val y = height * (scale - 1f) / 2f
                        offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                    }
                    LoadedImage(viewer, current, Modifier.fillMaxSize().transformable(transform)
                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = {
                            scale = if (scale > 1f) 1f else 2.5f
                            offset = Offset.Zero
                        }) }.graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        })
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    if (gallery.size > 1) {
                        ActionIcon(Icons.Outlined.ChevronLeft, "Previous image", enabled = viewer.index > 0) { viewer.index-- }
                        Text("${viewer.index + 1} of ${gallery.size}", color = Rex.textDim, fontSize = 14.sp)
                        ActionIcon(Icons.Outlined.ChevronRight, "Next image", enabled = viewer.index < gallery.lastIndex) { viewer.index++ }
                        Spacer(Modifier.width(10.dp))
                    }
                    Chip("${(scale * 100).toInt()}%", Icons.Outlined.CenterFocusStrong) { offset = Offset.Zero; scale = 1f }
                }
            }
        }
    }
}
