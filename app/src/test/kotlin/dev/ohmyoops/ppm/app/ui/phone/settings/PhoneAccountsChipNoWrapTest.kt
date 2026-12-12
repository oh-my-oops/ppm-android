package dev.ohmyoops.ppm.app.ui.phone.settings

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * A long email beside the status chip (Oppo, 360 dp, Settings → Accounts): the name used to take its whole width and
 * the chip was squeezed into "Ac / tiv / e". The chip keeps one line and its own width; the name takes the rest, cut.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneAccountsChipNoWrapTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    private val longName = "developers.operations@nxsys-example.technology"
    private val now get() = Instant.ofEpochMilli(System.currentTimeMillis()).toString()

    @Before
    fun start() {
        // Claude's three cards: the active one, a disabled one and one whose login needs a new sign-in.
        val accounts = """
            {"id":"a-active","label":"x","status":"active","expiresAt":${System.currentTimeMillis() / 1000 + 3600},"hasRefreshToken":true,"reauthRequired":false},
            {"id":"a-off","label":"x","status":"disabled","expiresAt":${System.currentTimeMillis() / 1000 + 3600},"hasRefreshToken":true,"reauthRequired":false},
            {"id":"a-reauth","label":"x","status":"active","expiresAt":${System.currentTimeMillis() / 1000 + 3600},"hasRefreshToken":true,"reauthRequired":true}"""
        fun usage(id: String, status: String) =
            """{"accountId":"$id","accountLabel":"$longName","accountStatus":"$status","isOAuth":true,"usage":{"lastFetchedAt":"$now"}}"""
        val usages = listOf(usage("a-active", "active"), usage("a-off", "disabled"), usage("a-reauth", "active")).joinToString(",")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = when (request.url.encodedPath) {
                    "/api/accounts" -> """{"ok":true,"data":[$accounts]}"""
                    "/api/accounts/usage" -> """{"ok":true,"data":[$usages]}"""
                    "/api/accounts/active" -> """{"ok":true,"data":{"id":"a-active"}}"""
                    else -> """{"ok":true,"data":{}}"""
                }
                return MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "t")
    }

    @After
    fun stop() = server.close()

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a long account name is cut and the status chip stays on one line, whatever it says`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneAccountsPage(model = model, onBack = {}) }
        }
        composeRule.waitUntil(5_000) { shown("phone-account-badge-a-active") && shown("phone-account-badge-a-off") && shown("phone-account-badge-a-reauth") }

        val oneLine = mutableListOf<Float>()
        for (id in listOf("a-active", "a-off", "a-reauth")) {
            val chip = composeRule.onNodeWithTag("phone-account-badge-$id", useUnmergedTree = true).fetchSemanticsNode()
            // The chip's text is on one line: its layout result says so, and the box is one line plus its padding tall.
            val text = chip.children.first()
            val layout = mutableListOf<TextLayoutResult>()
            text.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layout)
            assertEquals("$id chip text lines", 1, layout.single().lineCount)
            assertTrue("$id chip is ${chip.size.height}px tall", chip.size.height < 2 * layout.single().size.height)
            oneLine += chip.size.height.toFloat()
        }
        // The three chips ("Active", "Disabled", "Needs sign-in") are the same height: none was wrapped.
        assertEquals(1, oneLine.distinct().size)

        // The name, not the chip, gave way: it is on one line and ends with "…".
        val name = composeRule.onAllNodesWithTag("phone-account-card-a-active", useUnmergedTree = true).fetchSemanticsNodes().first()
        val layouts = mutableListOf<TextLayoutResult>()
        fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            node.children.forEach(::walk)
        }
        walk(name)
        val nameLayout = layouts.first { it.layoutInput.text.text == longName }
        assertEquals(1, nameLayout.lineCount)
        assertTrue("the long name is cut with an ellipsis", nameLayout.isLineEllipsized(0))
    }
}
