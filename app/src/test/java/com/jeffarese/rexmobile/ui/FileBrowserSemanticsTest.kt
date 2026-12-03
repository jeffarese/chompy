package com.jeffarese.rexmobile.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jeffarese.rexmobile.rex.RemoteEntry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What TalkBack reads for the file browser's rows: a button that says whether it opens a folder or a file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileBrowserSemanticsTest {
    @get:Rule val rule = createComposeRule()

    private fun clickLabel(label: String) = SemanticsMatcher("click label $label") {
        it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == label
    }

    @Test
    fun aFolderRowSaysItIsAFolder() {
        var opened = 0
        rule.setContent { EntryRow(RemoteEntry("src")) { opened++ } }
        rule.onNodeWithText("src", useUnmergedTree = false)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(clickLabel("Open folder"))
            .assert(SemanticsMatcher("reads Folder") { "Folder" in it.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }.orEmpty() })
            .performClick()
        assertEquals(1, opened)
    }

    @Test
    fun aFileRowReadsItsLanguage() {
        rule.setContent { EntryRow(RemoteEntry("Main.kt", file = true)) {} }
        rule.onNodeWithText("Main.kt").assert(clickLabel("Open file"))
        rule.onNodeWithText("Kotlin").assertExists()
    }
}
