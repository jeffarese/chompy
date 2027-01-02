package com.jeffarese.rexmobile.ui

/** Monotonic foreground time. READY and a moving audio clock are not proof of a video frame. */
internal class EinkPlaybackWatch(
    private val video: Boolean,
    startMs: Long,
    positionMs: Long,
) {
    var rendered = false
        private set
    var resumeMs = positionMs
        private set
    private var since = startMs
    private var started = false

    fun firstFrame(now: Long) {
        if (!rendered) since = now
        rendered = true
    }

    fun check(now: Long, position: Long, playingRequested: Boolean, ended: Boolean): String? {
        val missingFrame = video && !rendered
        if (ended) return if (missingFrame) "影片結束前沒有收到畫面" else null
        if (!playingRequested) {
            since = now
        } else if (missingFrame) {
            if (now - since >= 8_000) return "等候影片第一幀逾時"
        } else if (position != resumeMs) {
            started = true
            since = now
        } else if (now - since >= 12_000) {
            return if (started) "播放停滯" else "起播逾時"
        }
        // Audio may have advanced while video stayed black. Retry from the last visible position.
        if (!missingFrame) resumeMs = position.coerceAtLeast(0)
        return null
    }
}
