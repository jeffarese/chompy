package com.jeffarese.rexmobile.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchFoldersTest {
    @Test
    fun historyBelongsToOneMachineSurvivesReopeningAndIgnoresUnscopedPaths() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("launch-test", Context.MODE_PRIVATE)
        prefs.edit().putString("recent_launch_folders", "/private/unattributed").commit()
        val settings = Settings(context, prefs)
        assertTrue(settings.recentLaunchFolders("a").isEmpty())
        settings.recordLaunchFolder("a", "/Users/alex/My Project")
        settings.recordLaunchFolder("a", "/tmp")
        settings.recordLaunchFolder("a", "/Users/alex/My Project")
        settings.recordLaunchFolder("a/laptop", "/home/beta/api")
        settings.recordLaunchFolder("a", "/broken\nname")
        val reopened = Settings(context, prefs)
        assertEquals(listOf("/Users/alex/My Project", "/tmp"), reopened.recentLaunchFolders("a"))
        assertEquals(listOf("/home/beta/api"), reopened.recentLaunchFolders("a/laptop"))
        assertTrue(reopened.recentLaunchFolders("b/laptop").isEmpty())
        repeat(30) { settings.recordLaunchFolder("b", "/tmp/$it") }
        val bounded = reopened.recentLaunchFolders("b")
        assertEquals("/tmp/29", bounded.first())
        assertFalse("/tmp/0" in bounded)
    }

    @Test
    fun identicalHomeAliasesAreDisambiguatedAndNeverReverseMapped() {
        val choices = shortcutsForFolders(
            listOf("/Users/alex/code", "/Users/alex/c++"),
            listOf("/home/beta/code", "file://local/Users/alex/c++", "file://local/Users/alex/My%20App", "/100%real"),
        )
        assertEquals(listOf("/Users/alex/code", "~/c++"), choices.recent.map { it.label })
        assertEquals(listOf("/home/beta/code", "/Users/alex/My App", "/100%real"), choices.active.map { it.path })
        assertEquals("/home/beta/code", choices.active.first().label)
        assertEquals("~/code", launchPath("~/code"))
        assertEquals("/srv/%20+", launchPath("/srv/%20+"))
    }

    @Test
    fun browseStaysInsideTheChosenDirectoryAndKeepsLiteralNames() {
        assertEquals("/code", childFolder("/", "code"))
        assertEquals("/code/Tom's repo ", childFolder("/code/", "Tom's repo "))
        assertEquals("/", parentFolder("/code/"))
        assertNull(parentFolder("/"))
        assertNull(parentFolder("~"))
        assertEquals("~", parentFolder("~/code"))
        for (invalid in listOf("", ".", "..", "a/b", "/absolute", "a\nb", "\u0000")) {
            assertNull(childFolder("/code", invalid))
        }
    }
}
