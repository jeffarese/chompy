package com.jeffarese.rexmobile.ui

import org.junit.Assert.*
import org.junit.Test

class EinkMediaTapTest {
    private val first = "http://localhost:18790/preview/" + "a".repeat(32)
    private val second = first.replace("aaaa", "bbbb")
    private fun item(name: String, id: String = "1") = RecentMediaItem(id, name, "take-$id", "video", first)

    @Test fun newLabelsAreClaimedBeforeAnyRecentListArrives() {
        for (name in listOf("對讀稿.html", "clip.MP4", "畫面 1.png", "test.Aac", "音訊.mp3", "long-cut.webm")) {
            val tap = MediaTap("│  $name   │", 4)
            assertTrue(name, tap.looksLikeFile())
            assertTrue(tap.candidates(emptyList()).isEmpty())
            assertEquals(listOf(item(name)), tap.candidates(listOf(item(name))))
        }
    }

    @Test fun twoFoldersDoNotSilentlyPickTheFirstResult() {
        val tap = MediaTap("片段.mp4", 0)
        val choices = listOf(item("片段.mp4"), item("片段.mp4", "2"))
        assertEquals(choices, tap.candidates(choices + choices))
        assertEquals(2, tap.links(listOf("片段.mp4" to first, "片段.mp4" to second), null).size)
    }

    @Test fun wholeNamesAndTapPositionsMatter() {
        val row = "old-film.mp4    film.mp4"
        val recent = listOf(item("film.mp4"), item("old-film.mp4", "2"))
        assertEquals("2", MediaTap(row, 5).candidates(recent).single().id)
        assertEquals("1", MediaTap(row, 18).candidates(recent).single().id)
        assertFalse(MediaTap(row, 14).looksLikeFile())
        assertFalse(MediaTap("film.mp4.bak", 2).looksLikeFile())
        assertFalse(MediaTap("確認    draft.mp3", 0).looksLikeFile())
        assertFalse(MediaTap("README.md", 3).looksLikeFile())
        assertTrue(MediaTap("film.mp4", 3).links(listOf("other.mp4" to first), null).isEmpty())
    }

    @Test fun visibleUrlAndOscLabelUseLocalNetwork() {
        val mapped = rewriteLocalPreviewUrl(first, null)
        assertFalse(mapped.contains("localhost"))
        assertEquals(mapped, MediaTap(first, 20).links(emptyList(), null).single().resolvedUrl)
        assertEquals(mapped, MediaTap("試聽", 1).links(listOf("試聽" to first), null).single().resolvedUrl)
        assertEquals("/tmp/照片.jpg", MediaTap("/tmp/照片.jpg", 6).path())
    }

    @Test fun rexRedrawMayResetStyleWithoutClosingEachLink() {
        val file = "file:///Users/example/studio/temp/trial/%E9%90%98%20A+B.html"
        val label = "先看這一段"
        val vt = "\u001b[4m\u001b]8;;$file\u001b\\$label\u001b[0m\r\n\u001b]8;;$first\u0007完整版\u001b[0m"
        val links = screenPreviewLinks(vt)
        assertEquals(listOf(label to file, "完整版" to first), links)
        val tap = MediaTap("  $label", 4)
        assertTrue(tap.intercept(links, null, true, { fail("file URI escaped") }, {}))
        assertTrue(tap.links(links, null).isEmpty())
        val paths = tap.fileHints(links)
        assertEquals(setOf("/Users/example/studio/temp/trial/鐘 A+B.html"), paths)
        val right = item("鐘 A+B.html").copy(folder = "temp/trial")
        val wrong = right.copy(id = "2", folder = "temp/old")
        assertEquals(listOf(right), listOf(wrong, right).atPaths(paths))
        assertTrue(listOf(wrong).atPaths(paths).isEmpty())
        assertEquals(paths, MediaTap(file, 3).fileHints(emptyList()))
    }

    @Test fun fileTargetsNeverLaunchThroughAndroidOrFallThroughOnMissingRegistration() {
        assertNull(previewPath("file://server/tmp/clip.mp4"))
        assertNull(previewPath("file:///tmp/%2e%2e/clip.mp4"))
        assertNull(previewPath("file:///tmp/test.json"))
        assertNull(previewPath("file:///tmp/%GG.html"))
        val tap = MediaTap("試讀", 0, underlined = true)
        var requests = 0
        assertTrue(tap.intercept(emptyList(), null, true, { fail() }, { requests++ }))
        assertEquals(1, requests)
        assertFalse(tap.intercept(listOf("試讀" to "https://example.org/"), null, true, { fail() }, { fail() }))
        assertFalse(tap.copy(underlined = false).intercept(emptyList(), null, true, { fail() }, { fail() }))
        assertFalse(tap.intercept(emptyList(), null, false, { fail() }, { fail() }))
    }
}
