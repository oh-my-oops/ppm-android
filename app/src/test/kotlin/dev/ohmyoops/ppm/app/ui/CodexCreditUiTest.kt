package dev.ohmyoops.ppm.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.SwitchAccount
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CodexCreditUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun `an account on credits shows its lines and no empty 5h bar`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SwitchAccountView(
                        accounts = listOf(
                            SwitchAccount(id = "c1", label = "Credits", weekPct = 40, creditLines = listOf("Credits: 1,234")),
                        ),
                        loading = false,
                        currentId = "c1",
                        providerName = "Codex",
                        onBack = {},
                        onPick = { _, _ -> null },
                        onPicked = {},
                        onReauth = {},
                        onAddAccount = {},
                        onManage = {},
                        onOpenResets = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText("Credits: 1,234", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Week", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("5h", useUnmergedTree = true).assertDoesNotExist()
    }
}
