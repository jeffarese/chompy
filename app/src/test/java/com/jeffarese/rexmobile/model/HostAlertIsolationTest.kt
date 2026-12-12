package com.jeffarese.rexmobile.model

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A pane number can be repeated on any number of connected hosts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostAlertIsolationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val system = context.getSystemService(NotificationManager::class.java)
    private val notifier = Notifier(context) { 1_000_000L }

    private fun post(host: String): Notification {
        val question = ScreenPrompt(ScreenPrompt.Kind.MENU, "Proceed?", listOf(PromptOption(1, "Yes", selected = true), PromptOption(2, "No")))
        val prompt = PanePrompt(host, "s1", "t1", question, seenAt = 42)
        notifier.post(Alert(host, "s1", "t1", Alert.Kind.BLOCKED, host, null), host, prompt)
        return system.activeNotifications.single { it.notification.extras.getString(Notification.EXTRA_TITLE) == host }.notification
    }

    @Test
    fun twoHostsCanPostAndAlertForTheSamePaneNumber() {
        post("studio")
        val second = post("laptop")
        assertEquals(2, system.activeNotifications.size)
        assertFalse(second.group == NotificationCompat.GROUP_KEY_SILENT)
    }

    @Test
    fun secondHostCannotRetargetTheFirstHostsOpenOrAnswerButton() {
        // The two names even have the same String.hashCode().
        val first = post("Aa")
        val second = post("BB")
        assertNotEquals(first.contentIntent, second.contentIntent)
        assertNotEquals(first.actions.first().actionIntent, second.actions.first().actionIntent)
        assertEquals("Aa", shadowOf(first.contentIntent).savedIntent.getStringExtra(Notifier.EXTRA_HOST))
        assertEquals("Aa", Notifier.answerTap(shadowOf(first.actions.first().actionIntent).savedIntent)?.prompt?.hostId)
        assertEquals("BB", Notifier.answerTap(shadowOf(second.actions.first().actionIntent).savedIntent)?.prompt?.hostId)
    }
}
