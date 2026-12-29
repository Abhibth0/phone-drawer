package com.abhishek.phonedrawer

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.datastore.ThemeMode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AppUiTest {
    @get:Rule val ui = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var root: File
    private lateinit var before: AppSettings

    private fun text(id: Int, vararg args: Any) = DeviceSupport.context.getString(id, *args)

    @Before fun setUp() {
        DeviceSupport.grantStorage()
        root = DeviceSupport.freshFolder()
        File(root, "Projects/Android").mkdirs()
        File(root, "Projects/notes.txt").writeText("hello phone drawer")
        File(root, "alpha.txt").writeText("a")
        File(root, "beta.txt").writeText("bb")
        runBlocking { before = DeviceSupport.app.settings().current(); DeviceSupport.app.settings().update { AppSettings(onboardingDone = true, startFolder = root.path, restoreTabs = false, animations = false) } }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasText(text(R.string.quick_title)))
    }

    @After fun tearDown() {
        scenario.close()
        runBlocking { DeviceSupport.app.settings().update { before } }
        root.deleteRecursively()
    }

    /** The closed navigation drawer stays composed left of the screen and repeats some labels. */
    private val onScreen = SemanticsMatcher("is on screen") { it.positionInRoot.x >= 0 }
    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and onScreen

    private fun waitFor(matcher: SemanticsMatcher) = ui.waitUntil(15_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun openFolders() {
        ui.onNode(hasText(text(R.string.tab_folders)) and tab).performClick()
        waitFor(hasText("Projects"))
    }

    @Test fun homeShowsQuickAccessAboveRecentFiles() {
        for (label in listOf(R.string.cat_images, R.string.cat_downloads, R.string.cat_favorites)) ui.onNode(hasText(text(label)) and onScreen).assertIsDisplayed()
        val quick = ui.onNodeWithText(text(R.string.quick_title)).fetchSemanticsNode().positionInRoot.y
        val recent = ui.onNode(hasText(text(R.string.recent_title)) and onScreen).fetchSemanticsNode().positionInRoot.y
        assertThat(quick).isLessThan(recent)
    }

    @Test fun exactlyTwoTabsAndIndependentState() {
        assertThat(ui.onAllNodes(tab).fetchSemanticsNodes()).hasSize(2)
        openFolders()
        ui.onNodeWithText("Projects").performClick()
        waitFor(hasText("notes.txt"))
        ui.onNode(hasText(text(R.string.tab_home)) and tab).performClick()
        waitFor(hasText(text(R.string.quick_title)))
        ui.onNode(hasText(text(R.string.tab_folders)) and tab).performClick()
        waitFor(hasText("notes.txt"))
    }

    @Test fun backLeavesSelectionThenGoesUp() {
        openFolders()
        ui.onNodeWithText("Projects").performClick()
        waitFor(hasText("notes.txt"))
        ui.onNodeWithText("notes.txt").performTouchInput { longClick() }
        waitFor(hasText(text(R.string.selected_count, "1")))
        Espresso.pressBack()
        ui.waitUntil { ui.onAllNodesWithText(text(R.string.selected_count, "1")).fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("notes.txt").assertIsDisplayed()
        Espresso.pressBack()
        waitFor(hasText("alpha.txt"))
    }

    @Test fun secondLongPressSelectsTheRange() {
        openFolders()
        ui.onNodeWithText("Projects").performTouchInput { longClick() }
        waitFor(hasText(text(R.string.selected_count, "1")))
        ui.onNodeWithText("beta.txt").performTouchInput { longClick() }
        waitFor(hasText(text(R.string.selected_count, "3")))
    }

    @Test fun createAndDeleteAFolder() {
        val started = System.currentTimeMillis()
        openFolders()
        ui.onNodeWithContentDescription(text(R.string.action_create)).performClick()
        ui.onNodeWithText(text(R.string.action_new_folder)).performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Zebra")
        ui.onNode(hasText(text(R.string.action_create)) and hasClickAction()).performClick()
        waitFor(hasText("Zebra"))
        assertThat(File(root, "Zebra").isDirectory).isTrue()
        ui.onNodeWithContentDescription(text(R.string.more_for, "Zebra")).performClick()
        waitFor(hasText(text(R.string.action_trash)))
        ui.onNodeWithText(text(R.string.action_trash)).performScrollTo().performClick()
        waitFor(hasText(text(R.string.trash_title, "Zebra")))
        ui.onAllNodesWithText(text(R.string.action_trash)).onFirst().performClick()
        fun entry() = runBlocking { DeviceSupport.app.trash().entries.first().firstOrNull { it.originalPath == File(root, "Zebra").path && it.deletedAt >= started } }
        ui.waitUntil(10_000) { !File(root, "Zebra").exists() && entry() != null }
        runBlocking { DeviceSupport.app.trash().deleteForever(entry()!!) }
    }

    @Test fun searchFindsRealFiles() {
        openFolders()
        ui.onNodeWithContentDescription(text(R.string.action_search)).performClick()
        waitFor(hasSetTextAction())
        ui.onNode(hasSetTextAction()).performTextInput("notes")
        waitFor(hasText("notes.txt"))
    }

    @Test fun textFileOpensInTheEditor() {
        openFolders()
        ui.onNodeWithText("alpha.txt").performClick()
        waitFor(hasContentDescription(text(R.string.action_save)))
        ui.onNodeWithText("alpha.txt").assertIsDisplayed()
    }

    @Test fun drawerOpensEveryToolWithoutCrashing() {
        val targets = listOf(R.string.analyzer_title, R.string.cleanup_title, R.string.transfers_title, R.string.cat_bin, R.string.vault_title, R.string.automation_title, R.string.tools_title, R.string.settings_title, R.string.help_title, R.string.about_title, R.string.opened_title)
        for (target in targets) {
            ui.onNodeWithContentDescription(text(R.string.action_menu)).performClick()
            waitFor(hasTestTag("drawer") and onScreen)
            ui.waitForIdle()
            ui.onNodeWithTag("drawer").performScrollToNode(hasText(text(target)) and hasClickAction())
            ui.onNode(hasText(text(target)) and hasClickAction() and onScreen).performClick()
            waitFor(hasContentDescription(text(R.string.action_back)))
            ui.onNodeWithContentDescription(text(R.string.action_back)).performClick()
            waitFor(hasContentDescription(text(R.string.action_menu)) and onScreen)
        }
    }

    @Test fun themeChoiceIsStored() {
        ui.onNodeWithContentDescription(text(R.string.action_more)).performClick()
        ui.onNode(hasText(text(R.string.settings_title)) and onScreen).performClick()
        waitFor(hasText(text(R.string.settings_search)))
        ui.onNode(hasText(text(R.string.settings_appearance)) and onScreen).performClick()
        ui.onNodeWithText(text(R.string.set_theme)).performClick()
        ui.onNodeWithText(text(R.string.theme_amoled)).performClick()
        ui.waitUntil(5_000) { DeviceSupport.app.settings().settings.value.theme == ThemeMode.AMOLED }
        scenario.recreate()
        waitFor(hasText(text(R.string.theme_amoled)))
    }
}
