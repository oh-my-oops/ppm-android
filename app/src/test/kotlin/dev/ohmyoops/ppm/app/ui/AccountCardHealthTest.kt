package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.layout.width
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.AccountUsageEntry
import dev.ohmyoops.ppm.protocol.LimitBucket
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * ppm/125 on the tablet's account card (the one Settings → Accounts and the Antigravity panel share): a Claude account
 * whose token is not being renewed says so, and numbers read long ago are marked stale rather than shown as current.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountCardHealthTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val now = Instant.parse("2026-12-12T09:36:00Z").toEpochMilli()

    private fun entry(lastFetchedAt: String, sessionResetsAt: String) = AccountUsageEntry(
        accountId = "a1",
        accountLabel = "vincent",
        accountStatus = "active",
        isOAuth = true,
        usage = AccountUsage(
            lastFetchedAt = lastFetchedAt,
            session = LimitBucket(1.0, sessionResetsAt, 182, null, 5.0),
            weekly = LimitBucket(0.6, "2026-12-17T20:00:00Z", null, 130.4, 168.0),
        ),
    )

    private fun info(expiresAt: Long, refresh: Boolean = true, reauth: Boolean = false) =
        AccountInfo("a1", "vincent", null, "active", expiresAt, refresh, reauth, null)

    private fun show(entry: AccountUsageEntry, info: AccountInfo) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AccountCard(entry = entry, isActive = false, accountInfo = info, layout = AccountCardLayout.Grid, now = now)
                }
            }
        }
    }

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a token lapsed for 16 hours and an 18 hour old reading are named, not shown as current`() {
        show(entry("2026-12-11T15:08:01Z", "2026-12-11T18:09:59Z"), info(expiresAt = 1_797_008_987L))

        composeRule.onNodeWithTag("account-card-cannot-renew-a1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("account-card-last-read-a1-stale", useUnmergedTree = true).assertIsDisplayed()
        // The 5-hour window reset at 18:10 the evening before, so no countdown is shown for it, and no number is known: a dash.
        assertFalse(shown("account-card-last-read-a1-fresh"))
        composeRule.onNodeWithText("—", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `a rejected refresh token still shows the Sign in again chip`() {
        show(entry("2026-12-12T09:35:00Z", "2026-12-12T12:00:00Z"), info(expiresAt = now / 1000 + 3_600, reauth = true))

        composeRule.onNodeWithText("Sign in again").assertIsDisplayed()
    }

    @Test
    fun `in a narrow card with a long name the chips stay on one line and the name is cut`() {
        val long = "developers.operations@nxsys-example.technology"
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.width(220.dp)) {
                    AccountCard(
                        entry = entry("2026-12-12T09:35:00Z", "2026-12-12T12:00:00Z").copy(accountLabel = long),
                        isActive = true,
                        accountInfo = info(expiresAt = now / 1000 - 3_600, refresh = false),
                        layout = AccountCardLayout.Grid,
                        now = now,
                    )
                }
            }
        }
        val lines = mutableListOf<Int>()
        fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            for (l in layouts) {
                val text = l.layoutInput.text.text
                if (text == "Active" || text == "Expired") lines += l.lineCount
                if (text == long) {
                    assertEquals(1, l.lineCount)
                    assertTrue("name lines=${l.lineCount} size=${l.size} constraints=${l.layoutInput.constraints} overflowW=${l.didOverflowWidth}", l.isLineEllipsized(0))
                }
            }
            node.children.forEach(::walk)
        }
        composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode().let(::walk)
        // Both chips ("Active" and, for the lapsed login, "Expired") were laid out, each on a single line.
        assertEquals(listOf(1, 1), lines)
    }

    @Test
    fun `a healthy card read a minute ago has no renew note and a fresh reading`() {
        show(entry("2026-12-12T09:35:00Z", "2026-12-12T12:00:00Z"), info(expiresAt = now / 1000 + 3_000))

        assertFalse(shown("account-card-cannot-renew-a1"))
        composeRule.onNodeWithTag("account-card-last-read-a1-fresh", useUnmergedTree = true).assertIsDisplayed()
        assertFalse(shown("account-card-last-read-a1-stale"))
    }
}
