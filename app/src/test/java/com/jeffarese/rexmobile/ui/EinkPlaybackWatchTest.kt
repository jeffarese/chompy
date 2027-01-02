package com.jeffarese.rexmobile.ui

import org.junit.Assert.*
import org.junit.Test

class EinkPlaybackWatchTest {
    @Test fun readyWithAudioButNoPictureTimesOutWithoutSkippingVideo() {
        val w = EinkPlaybackWatch(true, 500, 1_500)
        assertNull(w.check(8_499, 9_499, true, false))
        assertNotNull(w.check(8_500, 9_500, true, false))
        assertEquals(1_500L, w.resumeMs)
    }

    @Test fun shortVideoWithoutAFrameIsNotSuccess() {
        assertNotNull(EinkPlaybackWatch(true, 0, 0).check(3000, 3000, true, true))
        val w = EinkPlaybackWatch(true, 0, 0)
        w.firstFrame(100)
        assertNull(w.check(3000, 3000, true, true))
    }

    @Test fun pausedOrSuppressedPlaybackDoesNotRetry() {
        val w = EinkPlaybackWatch(true, 0, 0)
        assertNull(w.check(40_000, 0, false, false))
        assertNull(w.check(47_999, 0, true, false))
        w.firstFrame(47_999)
        assertNull(w.check(80_000, 7_000, false, false))
        assertEquals(7_000L, w.resumeMs)
        assertNull(w.check(90_000, 7_000, true, false))
    }

    @Test fun stallAfterFrameAndSeekRetriesFromLastGoodPosition() {
        val w = EinkPlaybackWatch(true, 0, 0)
        w.firstFrame(7_000)
        assertNull(w.check(12_000, 0, true, false))
        assertNull(w.check(20_000, 25_000, true, false))
        assertNull(w.check(21_000, 3_000, true, false))
        assertNull(w.check(32_999, 3_000, true, false))
        assertNotNull(w.check(33_000, 3_000, true, false))
        assertEquals(3_000L, w.resumeMs)
    }

    @Test fun audioRequiresProgressButNeverAVideoFrame() {
        val w = EinkPlaybackWatch(false, 0, 0)
        assertNull(w.check(8_000, 0, true, false))
        assertNotNull(w.check(12_000, 0, true, false))
        for (t in 1L..60L) assertNull(w.check(12_000 + t * 1000, t * 1000, true, false))
        assertNull(w.check(100_000, 60_000, false, true))
    }
}
