package dev.ohmyoops.ppm.app.ui.tablet

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.LocalRedesign
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.ui.AppearanceExtrasSection
import dev.ohmyoops.ppm.app.ui.ClassicPhoneShell
import dev.ohmyoops.ppm.app.ui.FeatureBadgeKind
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.state.rail.RailGroup
import dev.ohmyoops.ppm.state.rail.RailPlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The rail since ppm/164 (`nav-rail-pinned.test.tsx`, `rail-more-menu.test.tsx`,
 * `rail-customize-dialog.test.tsx`): the everyday items pinned, the rest in More, a short rail
 * moving items into More, the Customize dialog, the Classic rail switch, and "new"/"beta" tags that go
 * once their feature is opened. More, the item menu and Customize open as popups, which need resources
 * this test run does not load, so their contents are drawn on their own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class RailPinnedUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private lateinit var model: AppModel

    @Before
    fun setUp() {
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.setWindowWide(true)
    }

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun shown(tag: String) = count(tag) > 0
    private fun textCount(text: String) = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun rail(height: Int = 1200) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
            Box(Modifier.height(height.dp)) { PinnedRail(model) }
        }
    }

    @Test
    fun `the default rail pins the everyday items and leaves the rest to More`() {
        rail()
        composeRule.waitForIdle()
        for (id in listOf("history", "tasks", "specs", "explorer", "search", "git", "database", "tunnels")) {
            assertTrue("$id on the rail", shown("rail-item-$id"))
        }
        for (id in listOf("journal", "teams", "designs", "ai-resources")) assertFalse("$id in More", shown("rail-item-$id"))
        assertTrue(shown("rail-more"))
        assertTrue(shown("rail-assistant") && shown("rail-schedules"))
        // Learning, Logs and File Explorer wait in More.
        assertFalse(shown("rail-learning"))
        assertFalse(shown("rail-item-w:logs") || shown("rail-item-w:files"))
    }

    @Test
    fun `a move to the rail, to More or out of sight shows at once, and Reset puts the default back`() {
        rail()
        composeRule.runOnIdle {
            model.setRailPlacement("journal", RailPlacement.RAIL)
            model.setRailPlacement("database", RailPlacement.HIDDEN)
            model.setRailPlacement("w:learning", RailPlacement.RAIL)
        }
        composeRule.waitForIdle()
        assertTrue(shown("rail-item-journal"))
        assertFalse(shown("rail-item-database"))
        assertTrue(shown("rail-learning"))
        assertEquals(
            mapOf("journal" to RailPlacement.RAIL, "database" to RailPlacement.HIDDEN, "w:learning" to RailPlacement.RAIL),
            model.railPlacements,
        )
        // Back to the default deletes the entry.
        composeRule.runOnIdle { model.setRailPlacement("journal", RailPlacement.MORE) }
        assertFalse(model.railPlacements.containsKey("journal"))
        composeRule.runOnIdle { model.resetRailPlacements() }
        composeRule.waitForIdle()
        assertTrue(model.railPlacements.isEmpty())
        assertTrue(shown("rail-item-database"))
        assertFalse(shown("rail-learning"))
    }

    @Test
    fun `the open section stays on the rail even when it was moved to More`() {
        composeRule.runOnIdle {
            model.pickSidebarSection("search")
            model.setRailPlacement("search", RailPlacement.HIDDEN)
        }
        rail()
        composeRule.waitForIdle()
        if (!model.sidebarCollapsed) assertTrue(shown("rail-item-search"))
    }

    @Test
    fun `a short rail moves the bottom panels into More, never Git or Port Forwarding`() {
        rail(height = 520)
        composeRule.waitForIdle()
        assertFalse("database overflows first", shown("rail-item-database"))
        assertTrue(shown("rail-item-git") && shown("rail-item-tunnels"))
        assertTrue(shown("rail-item-history"))
        assertTrue(shown("rail-more"))
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xxhdpi")
    fun `the Classic rail switch brings back every item at once`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                CompositionLocalProvider(LocalRedesign provides true) {
                    Box(Modifier.size(1280.dp, 800.dp)) { TabletShell(model = model) }
                }
            }
        }
        composeRule.waitForIdle()
        assertTrue(shown("rail-pinned"))
        composeRule.runOnIdle { model.setRailClassicPref(true) }
        composeRule.waitForIdle()
        assertFalse(shown("rail-pinned"))
        assertTrue(model.railClassic)
        composeRule.runOnIdle { model.setRailClassicPref(false) }
        composeRule.waitForIdle()
        assertTrue(shown("rail-pinned"))
    }

    @Test
    fun `Settings, Appearance has the Classic Rail switch on a tablet`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) { AppearanceExtrasSection(model) }
            }
        }
        composeRule.onNodeWithText("Classic Rail").assertExists()
        composeRule.onNodeWithTag("settings-classic-rail").performScrollTo().performClick()
        composeRule.runOnIdle { assertTrue(model.railClassic) }
        composeRule.onNodeWithTag("settings-classic-rail").performClick()
        composeRule.runOnIdle { assertFalse(model.railClassic) }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
    fun `a phone's Appearance has no Classic Rail switch`() {
        val phone = AppModel(ApplicationProvider.getApplicationContext<Application>())
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) { AppearanceExtrasSection(phone) }
            }
        }
        composeRule.onNodeWithText("Word Wrap").assertExists()
        assertFalse(shown("settings-classic-rail"))
    }

    private fun item(id: String, group: RailGroup, label: String = id, alert: Int = 0, dot: Boolean = false, featureId: String? = null) =
        RailItem(id, group, label, ProductIcon.Puzzle, featureId = featureId, alert = alert, dot = dot, dotError = true) {}

    @Test
    fun `More lists panels then windows, pins what was put there, and names the overflow without a pin`() {
        val opened = mutableListOf<String>()
        val pinned = mutableListOf<String>()
        var customize = 0
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                RailMoreMenu(
                    overflow = listOf(item("database", RailGroup.PANEL, "Database")),
                    more = listOf(
                        item("journal", RailGroup.PANEL, "Journal"),
                        item("w:logs", RailGroup.WINDOW, "Logs · 2 likely bugs", dot = true),
                        item("w:team", RailGroup.WINDOW, "Agent team · 1 waiting on you", alert = 1, featureId = "teams"),
                    ),
                    seen = { id -> if (id == "teams") FeatureBadgeKind.BETA else null },
                    onOpen = { opened += it.id },
                    onPin = { pinned += it.id },
                    onCustomize = { customize++ },
                )
            }
        }
        composeRule.onNodeWithText("PANELS").assertExists()
        composeRule.onNodeWithText("WINDOWS").assertExists()
        assertTrue(shown("rail-more-item-database") && shown("rail-more-item-journal") && shown("rail-more-item-w:logs"))
        assertFalse("an item a short rail pushed in is pinned already", shown("rail-more-pin-database"))
        assertTrue(shown("rail-more-dot-w:logs"))
        assertEquals(1, textCount("BETA"))
        composeRule.onNodeWithTag("rail-more-pin-journal").performClick()
        composeRule.onNodeWithTag("rail-more-item-w:logs").performClick()
        composeRule.onNodeWithTag("rail-more-customize").performClick()
        assertEquals(listOf("journal"), pinned)
        assertEquals(listOf("w:logs"), opened)
        assertEquals(1, customize)
    }

    @Test
    fun `an empty More says everything is on the rail`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                RailMoreMenu(emptyList(), emptyList(), { null }, {}, {}, {})
            }
        }
        composeRule.onNodeWithText("Everything is on the rail.").assertExists()
        assertTrue(shown("rail-more-customize"))
    }

    @Test
    fun `an item's menu hides it, moves it to More, opens Customize or the classic rail`() {
        val done = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column {
                    RailItemMenu(
                        onHide = { done += "hide" },
                        onMoveToMore = { done += "more" },
                        onCustomize = { done += "customize" },
                        onClassic = { done += "classic" },
                        onClose = { done += "close" },
                    )
                }
            }
        }
        for (label in listOf("Hide from rail", "Move to More", "Customize rail…", "Show all (classic rail)")) {
            composeRule.onNodeWithText(label).performClick()
        }
        assertEquals(listOf("close", "hide", "close", "more", "close", "customize", "close", "classic"), done)
    }

    @Test
    fun `Customize puts each item on the rail, in More or out of sight, and resets`() {
        val items = listOf(
            item("journal", RailGroup.PANEL, "Journal"),
            item("git", RailGroup.PANEL, "Source Control"),
            item("w:logs", RailGroup.WINDOW, "Logs · 1 likely bug"),
        )
        var closed = false
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                RailCustomize(model, items, onClose = { closed = true })
            }
        }
        composeRule.onNodeWithText("A hidden item's alerts (counts, red dots) are not shown on the rail or on More.").assertExists()
        // The name without its live tail.
        composeRule.onNodeWithText("Logs").assertExists()
        composeRule.onNodeWithTag("rail-place-journal-rail").performClick()
        composeRule.onNodeWithTag("rail-place-git-hidden").performClick()
        composeRule.onNodeWithTag("rail-place-w:logs-hidden").performClick()
        composeRule.runOnIdle {
            assertEquals(
                mapOf("journal" to RailPlacement.RAIL, "git" to RailPlacement.HIDDEN, "w:logs" to RailPlacement.HIDDEN),
                model.railPlacements,
            )
        }
        composeRule.onNodeWithTag("rail-place-git-rail").performClick()
        composeRule.runOnIdle { assertFalse(model.railPlacements.containsKey("git")) }
        composeRule.onNodeWithTag("rail-customize-reset").performClick()
        composeRule.runOnIdle { assertTrue(model.railPlacements.isEmpty()) }
        composeRule.onNodeWithTag("rail-customize-done").performClick()
        assertTrue(closed)
    }

    @Test
    fun `a new or beta tag goes once its feature is opened, and the list only grows`() {
        assertEquals(FeatureBadgeKind.NEW, railFeatureBadge(model, "assistant"))
        assertEquals(FeatureBadgeKind.BETA, railFeatureBadge(model, "web-browser"))
        assertNull(railFeatureBadge(model, "explorer"))
        model.markFeatureSeen("assistant")
        model.markFeatureSeen("assistant")
        model.markFeatureSeen("not-a-feature")
        assertNull(railFeatureBadge(model, "assistant"))
        assertEquals(listOf("assistant"), model.seenFeatureBadges)
        assertEquals(FeatureBadgeKind.BETA, railFeatureBadge(model, "web-browser"))
    }

    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
    fun `a phone's drawer drops a tag once its feature is opened`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        PrefsStore(context).put("onboarding.dismissed", "1")
        val phone = AppModel(context)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { ClassicPhoneShell(phone) }
        }
        composeRule.runOnIdle { phone.mobileDrawerOpenRequest = "explorer" }
        composeRule.waitForIdle()
        // Remote (beta) and Teams (beta) and Designs (new); File Explorer's old "new" is gone.
        val beta = textCount("BETA")
        // One more "BETA" is the app's own corner ribbon (`RootChrome.kt`), which never goes.
        assertTrue("beta tags shown: $beta", beta >= 2)
        assertTrue(phone.remoteDesktopAvailable)
        composeRule.runOnIdle { phone.markFeatureSeen("remote-desktop") }
        composeRule.waitForIdle()
        assertEquals(beta - 1, textCount("BETA"))
        composeRule.runOnIdle { listOf("teams", "designs", "web-browser", "android").forEach(phone::markFeatureSeen) }
        composeRule.waitForIdle()
        assertEquals("only the ribbon is left", 1, textCount("BETA"))
        assertEquals(0, textCount("NEW"))
    }
}
