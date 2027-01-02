package com.jeffarese.rexmobile.ui

import android.net.Uri
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EinkPlayerRecoveryTest {
    @get:Rule val rule = createComposeRule()

    @Test fun brokenSourceStopsAfterTwoRetriesAndOffersBrowser() {
        var tabs = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            EinkVideoPlayer(Uri.parse("file:///missing-preview.mp4"), onOpenExternal = { tabs++ })
        }
        fun waitFor(label: String) {
            rule.waitUntil(timeoutMillis = 10_000) {
                rule.mainClock.advanceTimeBy(100)
                rule.onAllNodes(androidx.compose.ui.test.hasText(label)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        waitFor("正在重新載入（1/2）…")
        waitFor("正在重新載入（2/2）…")
        waitFor("在手機重試")
        rule.mainClock.advanceTimeBy(15_000)
        rule.onNodeWithText("在手機重試").assertExists()
        assertEquals(0, tabs)
        rule.onNodeWithText("改用手機瀏覽器播放").performClick()
        rule.mainClock.advanceTimeBy(100)
        assertEquals(1, tabs)
    }
}
