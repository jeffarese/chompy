package com.jeffarese.rexmobile.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.jeffarese.rexmobile.model.FolderListing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FolderListTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun filteringIsLocalAndSelectionAndBrowsingUseTheOriginalPath() {
        val listing = FolderListing("/home/dev/projects", "/home/dev", listOf("api", "Mobile app", "mobile-tests", "news"))
        val visited = mutableListOf<String>()
        val picked = mutableListOf<String>()
        rule.setContent {
            FolderList(listing, true, onVisit = { visited += it }, onChoose = { picked += it })
        }
        rule.onNode(hasSetTextAction()).performTextInput("MOB")
        rule.onNodeWithText("api").assertDoesNotExist()
        rule.onNodeWithText("Mobile app").assertExists()
        assertTrue(visited.isEmpty() && picked.isEmpty())
        rule.onNodeWithContentDescription("Select Mobile app").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("/home/dev/projects/Mobile app"), picked)
        assertTrue(visited.isEmpty())
        rule.onNodeWithText("mobile-tests").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Parent folder").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("/home/dev/projects/mobile-tests", "/home/dev"), visited)
        assertEquals(1, picked.size)
    }
}
