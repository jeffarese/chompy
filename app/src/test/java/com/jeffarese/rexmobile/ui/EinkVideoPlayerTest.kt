package com.jeffarese.rexmobile.ui

import android.view.SurfaceView
import android.view.TextureView
import androidx.activity.ComponentActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EinkVideoPlayerTest {
    @Test fun createAndReleaseBothOutputPathsAndKeepAudioControlsVisible() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val ctx = activity.get()
            for ((video, texture) in listOf(true to false, true to true, false to false)) {
                val view = previewView(ctx, texture, video)
                val player = previewPlayer(ctx)
                try {
                    view.player = player
                    assertTrue(if (texture) view.videoSurfaceView is TextureView else view.videoSurfaceView is SurfaceView)
                    assertEquals(if (video) 4000 else 0, view.controllerShowTimeoutMs)
                    assertSame(player, view.player)
                } finally {
                    view.player = null
                    player.release()
                }
            }
        } finally {
            activity.pause().stop().destroy()
        }
    }
}
