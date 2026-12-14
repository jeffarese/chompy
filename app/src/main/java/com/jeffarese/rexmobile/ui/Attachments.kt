package com.jeffarese.rexmobile.ui

import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.rex.FileUpload
import com.jeffarese.rexmobile.rex.UploadFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Where sending attachments to the terminal has got to. */
sealed interface UploadStatus {
    data object Idle : UploadStatus
    data class Preparing(val count: Int) : UploadStatus
    data class Sending(val label: String, val sent: Long, val total: Long) : UploadStatus
    data class Sent(val label: String) : UploadStatus
    data class Failed(val message: String) : UploadStatus
}

/**
 * Sends photos, files and a copied image from the phone to the terminal's machine, where Rex types
 * their paths into the terminal: Claude Code then attaches an image whose path it is given. One
 * attachment state belongs to one terminal.
 */
class Attachments(
    private val context: Context,
    private val scope: CoroutineScope,
    private val uploader: FileUpload,
) {
    var status by mutableStateOf<UploadStatus>(UploadStatus.Idle)
        private set
    private var job: Job? = null
    val busy get() = status is UploadStatus.Preparing || status is UploadStatus.Sending

    /** Read and send [uris], in order, as one batch. */
    fun send(uris: List<Uri>) {
        if (uris.isEmpty() || busy) return
        job = scope.launch {
            status = UploadStatus.Preparing(uris.size)
            val files = try {
                withContext(Dispatchers.IO) {
                    // Every file is held in memory until the batch has gone, so the batch has the cap too.
                    var total = 0L
                    uris.map { uri ->
                        prepare(context.contentResolver, uri).also {
                            total += it.bytes.size
                            if (total > MAX_UPLOAD_BYTES) throw IllegalArgumentException("they are over ${MAX_UPLOAD_BYTES / (1024 * 1024)} MB together")
                        }
                    }
                }
            } catch (e: Exception) {
                return@launch fail(e.message ?: "couldn't read it")
            }
            upload(files)
        }
    }

    /**
     * Send images a keyboard put in the message box, such as one from its clipboard. The keyboard
     * lends them only for as long as the paste lasts, so they are read here and now, and made
     * smaller afterwards.
     */
    fun sendPasted(uris: List<Uri>) {
        if (uris.isEmpty() || busy) return
        val raws = try {
            uris.map { readRaw(context.contentResolver, it) }
        } catch (e: Exception) {
            job = scope.launch { fail(e.message ?: "couldn't read it") }
            return
        }
        job = scope.launch {
            status = UploadStatus.Preparing(raws.size)
            val files = try {
                withContext(Dispatchers.Default) { raws.map(::shrink) }
            } catch (e: Exception) {
                return@launch fail(e.message ?: "couldn't read it")
            }
            upload(files)
        }
    }

    private suspend fun upload(files: List<UploadFile>) {
        val label = if (files.size == 1) files[0].name else "${files.size} files"
        try {
            status = UploadStatus.Sending(label, 0, files.sumOf { it.bytes.size.toLong() })
            uploader.upload(files) { sent, total -> status = UploadStatus.Sending(label, sent, total) }
            status = UploadStatus.Sent(label)
            delay(SENT_SHOWN_MS)
            if (status is UploadStatus.Sent) status = UploadStatus.Idle
        } catch (e: Exception) {
            fail(e.message ?: "upload failed")
        }
    }

    /** Send the image on the clipboard. False if there is none. */
    fun pasteImage(): Boolean {
        val uri = clipboardImage(context) ?: return false
        send(listOf(uri))
        return true
    }

    fun dismiss() {
        if (!busy) status = UploadStatus.Idle
    }

    private suspend fun fail(message: String) {
        status = UploadStatus.Failed(message)
        delay(FAILED_SHOWN_MS)
        if (status is UploadStatus.Failed) status = UploadStatus.Idle
    }

    companion object {
        private const val SENT_SHOWN_MS = 2_500L
        private const val FAILED_SHOWN_MS = 6_000L
    }
}

/**
 * Whether the clipboard holds an image, from its description only: reading the clip itself makes
 * Android say the app pasted from the clipboard, which only a paste should do.
 */
fun clipboardHasImage(context: Context): Boolean {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val description = cm.primaryClipDescription ?: return false
    return (0 until description.mimeTypeCount).any { description.getMimeType(it).startsWith("image/") }
}

/** The image on the clipboard, as a copied screenshot or photo leaves it, or null. */
fun clipboardImage(context: Context): Uri? {
    if (!clipboardHasImage(context)) return null
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return null
    for (i in 0 until clip.itemCount) {
        val uri = clip.getItemAt(i).uri ?: continue
        val type = context.contentResolver.getType(uri)
        if (type == null || type.startsWith("image/")) return uri
    }
    return null
}

/**
 * The most sent at once, one file or a batch of them: a phone's videos can run to gigabytes, and every
 * file of a batch is read into memory.
 */
const val MAX_UPLOAD_BYTES = 50L * 1024 * 1024

/** A photo is made smaller than this, on its longest side, before it is sent. */
const val MAX_IMAGE_EDGE = 2048

/** A photo smaller than this, and not too big on its longest side, is sent as it is. */
private const val KEEP_IMAGE_BYTES = 1_500_000L

/**
 * Read [uri] as a file to send. A photo too big to need, or in a format the terminal's programs may
 * not read (HEIC), is made a JPEG of at most [MAX_IMAGE_EDGE] pixels on its longest side: Claude reads
 * images at about that size anyway, and a phone's full photo would take a while over mobile data.
 */
fun prepare(resolver: ContentResolver, uri: Uri): UploadFile = shrink(readRaw(resolver, uri))

/** A file as it was read, before a photo is made smaller. */
class RawFile(val name: String, val type: String, val bytes: ByteArray)

/** Read [uri] whole, with its name and type. */
fun readRaw(resolver: ContentResolver, uri: Uri, maxUploadBytes: Long = MAX_UPLOAD_BYTES): RawFile {
    val type = resolver.getType(uri).orEmpty()
    val name = displayName(resolver, uri) ?: "attachment"
    val size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
    if (size > maxUploadBytes) throw IllegalArgumentException("$name is over ${maxUploadBytes / (1024 * 1024)} MB")
    // Providers can report an unknown or stale length. Stop at the cap
    // instead of reading an entire video into the process before checking.
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size().toLong() + n > maxUploadBytes) {
                throw IllegalArgumentException("$name is over ${maxUploadBytes / (1024 * 1024)} MB")
            }
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    } ?: throw IllegalArgumentException("couldn't open $name")
    // A keyboard's image may come without a name or extension, which Claude needs to see it as an image.
    val named = if ('.' !in name && type.startsWith("image/")) "$name.${type.removePrefix("image/").substringBefore('+')}" else name
    return RawFile(named, type, bytes)
}

/** [raw] as it is sent: a photo too big to need, or HEIC, as a JPEG of at most [MAX_IMAGE_EDGE] pixels. */
fun shrink(raw: RawFile): UploadFile {
    val type = raw.type
    val bytes = raw.bytes
    var name = raw.name
    if (!type.startsWith("image/") || type == "image/gif" || type == "image/svg+xml") return UploadFile(name, bytes)

    val heic = type == "image/heic" || type == "image/heif"
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val edge = max(bounds.outWidth, bounds.outHeight)
    if (!heic && bytes.size <= KEEP_IMAGE_BYTES && edge in 1..MAX_IMAGE_EDGE) return UploadFile(name, bytes)

    val bitmap = decodeScaled(bytes, bounds.outWidth, bounds.outHeight) ?: return UploadFile(name, bytes)
    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
    bitmap.recycle()
    name = name.substringBeforeLast('.', name) + ".jpg"
    return UploadFile(name, out.toByteArray())
}

private const val JPEG_QUALITY = 85

/** Decode an image to at most [MAX_IMAGE_EDGE] on its longest side, turned the way its EXIF says where the platform can. */
private fun decodeScaled(bytes: ByteArray, width: Int, height: Int): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = minOf(1f, MAX_IMAGE_EDGE.toFloat() / max(w, h))
            decoder.setTargetSize(max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        var sample = 1
        while (max(width, height) / (sample * 2) >= MAX_IMAGE_EDGE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching null
        val scale = minOf(1f, MAX_IMAGE_EDGE.toFloat() / max(decoded.width, decoded.height))
        if (scale >= 1f) decoded
        else Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt(), (decoded.height * scale).roundToInt(), true)
            .also { if (it !== decoded) decoded.recycle() }
    }
}.getOrNull()

private fun displayName(resolver: ContentResolver, uri: Uri): String? =
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')

/**
 * The paper clip beside the message box: a photo or video, any file, or the image on the clipboard.
 * What is picked is sent to the terminal's machine, which types its path into the terminal.
 */
@Composable
fun AttachButton(attachments: Attachments, enabled: Boolean) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var clipHasImage by remember { mutableStateOf(false) }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKED)) { attachments.send(it) }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { attachments.send(it.take(MAX_PICKED)) }
    val usable = enabled && !attachments.busy
    Box {
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .clickable(enabled = usable) {
                    clipHasImage = clipboardHasImage(context)
                    open = true
                }
                .semantics { contentDescription = "Attach" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.AttachFile, null, tint = if (usable) Rex.text else Rex.textFaint, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Rex.surfaceHigh) {
            DropdownMenuItem(
                text = { Text("Photo or video", color = Rex.text) },
                leadingIcon = { Icon(Icons.Outlined.Image, null, tint = Rex.text) },
                onClick = {
                    open = false
                    media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                },
            )
            DropdownMenuItem(
                text = { Text("File", color = Rex.text) },
                leadingIcon = { Icon(Icons.Outlined.InsertDriveFile, null, tint = Rex.text) },
                onClick = {
                    open = false
                    documents.launch(arrayOf("*/*"))
                },
            )
            DropdownMenuItem(
                text = { Text(if (clipHasImage) "Paste copied image" else "No image copied", color = if (clipHasImage) Rex.text else Rex.textFaint) },
                leadingIcon = { Icon(Icons.Outlined.ContentPaste, null, tint = if (clipHasImage) Rex.text else Rex.textFaint) },
                enabled = clipHasImage,
                onClick = {
                    open = false
                    attachments.pasteImage()
                },
            )
        }
    }
}

/** How many photos or files one pick sends at most. */
private const val MAX_PICKED = 10

/** A line over the message box while attachments go to the terminal, and for a moment after. */
@Composable
fun UploadStatusRow(attachments: Attachments) {
    val status = attachments.status
    if (status is UploadStatus.Idle) return
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(12.dp)).background(Rex.surfaceHigh)
            .clickable(enabled = status is UploadStatus.Failed || status is UploadStatus.Sent) { attachments.dismiss() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (icon, tint) = when (status) {
            is UploadStatus.Sent -> Icons.Outlined.CheckCircle to Rex.done
            is UploadStatus.Failed -> Icons.Outlined.ErrorOutline to Rex.blocked
            else -> Icons.Outlined.AttachFile to Rex.text
        }
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        val text = when (status) {
            is UploadStatus.Preparing -> if (status.count == 1) "Getting it ready…" else "Getting ${status.count} ready…"
            is UploadStatus.Sending -> "Sending ${status.label} · ${percent(status.sent, status.total)}%"
            is UploadStatus.Sent -> "Sent ${status.label}: its path is in the terminal"
            is UploadStatus.Failed -> "Couldn't send: ${status.message}"
            UploadStatus.Idle -> ""
        }
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(text, color = Rex.text, fontSize = 13.sp, maxLines = if (status is UploadStatus.Failed) 3 else 1, overflow = TextOverflow.Ellipsis)
            if (status is UploadStatus.Sending) {
                LinearProgressIndicator(
                    progress = { if (status.total > 0) status.sent.toFloat() / status.total else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    color = Rex.accent,
                    trackColor = Rex.divider,
                )
            }
        }
    }
}

private fun percent(sent: Long, total: Long) = if (total <= 0) 0 else (sent * 100 / total).toInt().coerceIn(0, 100)
