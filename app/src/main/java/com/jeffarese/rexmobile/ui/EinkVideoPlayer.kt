package com.jeffarese.rexmobile.ui

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.jeffarese.rexmobile.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val MAX_RETRIES = 2

private class Bookmark {
    var position = 0L
    var play = true
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun previewPlayer(context: Context): ExoPlayer {
    val buffer = DefaultLoadControl.Builder()
        .setBufferDurationsMsForStreaming(12_000, 30_000, 1_200, 2_500)
        .build()
    val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
    return ExoPlayer.Builder(context, renderers)
        .setLoadControl(buffer)
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .setHandleAudioBecomingNoisy(true)
        .build()
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun previewView(context: Context, texture: Boolean, video: Boolean): PlayerView {
    val view = if (texture) {
        LayoutInflater.from(context).inflate(R.layout.eink_player_texture, null) as PlayerView
    } else {
        PlayerView(context).apply { setEnableComposeSurfaceSyncWorkaround(true) }
    }
    return view.apply {
        controllerShowTimeoutMs = if (video) 4000 else 0
        setShowPreviousButton(false)
        setShowNextButton(false)
        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
    }
}

@Composable
internal fun EinkVideoPlayer(
    uri: Uri,
    onOpenExternal: (() -> Unit)?,
    video: Boolean = uri.lastPathSegment?.substringAfterLast('.')?.lowercase() in EINK_VIDEO_EXTS,
) {
    val bookmark = remember(uri) { Bookmark() }
    var attempt by remember(uri) { mutableIntStateOf(0) }
    var failure by remember(uri) { mutableStateOf<String?>(null) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!lifecycle.isAtLeast(Lifecycle.State.STARTED)) return

    val reason = failure
    if (reason != null) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(reason, color = Rex.text)
            if (attempt < MAX_RETRIES) {
                Text("正在重新載入（${attempt + 1}/$MAX_RETRIES）…", color = Rex.text)
                LaunchedEffect(uri, attempt) {
                    delay(600L * (attempt + 1))
                    attempt++
                    failure = null
                }
            } else {
                TextButton(onClick = { attempt = 0; failure = null }) { Text("在手機重試") }
            }
            if (onOpenExternal != null) {
                TextButton(onClick = onOpenExternal) { Text("改用手機瀏覽器播放") }
            }
        }
        return
    }

    key(uri, attempt) {
        var surface by remember { mutableStateOf<PlayerView?>(null) }
        AndroidView(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            factory = { context ->
                // Recreate both the output surface and decoder after a failed first frame.
                previewView(context, texture = video && attempt > 0, video = video)
                    .also { surface = it }
            },
            onRelease = { surface = null },
        )
        surface?.let { view ->
            LaunchedEffect(view) {
                try {
                    playUntilFailure(view, uri, video, bookmark)?.let { failure = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: RuntimeException) {
                    failure = "手機播放器初始化失敗"
                }
            }
        }
    }
}

// The composition owns precisely one foreground player. Dismissal, leaving the app,
// and retries all detach the view and release its decoder before opening another one.
private suspend fun playUntilFailure(view: PlayerView, uri: Uri, video: Boolean, bookmark: Bookmark): String? {
    val player = previewPlayer(view.context)
    val watch = EinkPlaybackWatch(video, SystemClock.elapsedRealtime(), bookmark.position)
    val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() = watch.firstFrame(SystemClock.elapsedRealtime())
    }
    try {
        player.addListener(listener)
        view.player = player
        player.setMediaItem(MediaItem.fromUri(uri), bookmark.position)
        player.playWhenReady = bookmark.play
        player.prepare()
        while (true) {
            delay(250)
            player.playerError?.let { return "播放失敗（${it.errorCodeName}）" }
            bookmark.play = player.playWhenReady
            val ended = player.playbackState == Player.STATE_ENDED
            val requested = player.playWhenReady &&
                player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
            val problem = watch.check(SystemClock.elapsedRealtime(), player.currentPosition, requested, ended)
            if (problem != null) return problem
            bookmark.position = if (ended) 0L else watch.resumeMs
            if (ended) bookmark.play = false
            view.keepScreenOn = requested && !ended
        }
    } finally {
        player.removeListener(listener)
        view.keepScreenOn = false
        view.player = null
        player.release()
    }
}
