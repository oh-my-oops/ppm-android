package dev.ohmyoops.ppm.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.ohmyoops.ppm.app.ui.VoiceReplySettings
import dev.ohmyoops.ppm.app.ui.assistant.ScriptedAssistantServer
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val NOT_INSTALLED = """{"supported":true,"installed":false,"modelId":"supertonic-3","downloadBytes":412000000,
    "license":{"id":"openrail-m","name":"OpenRAIL-M","url":"https://huggingface.co/x"},"licenseAccepted":null,"job":null,
    "missingTool":null,"voices":[],"restrictions":["Impersonate a real person without consent"],"ffmpeg":false,
    "settings":{"when":"voice","engine":"browser","sid":0,"speed":1,"quality":"high"}}"""

private const val INSTALLED = """{"supported":true,"installed":true,"modelId":"supertonic-3","downloadBytes":0,
    "license":{"id":"openrail-m","name":"OpenRAIL-M","url":"https://x"},"licenseAccepted":null,"job":null,"missingTool":null,
    "voices":[{"sid":0,"name":"F1","gender":"female"},{"sid":1,"name":"M1","gender":"male"}],"restrictions":[],"ffmpeg":true,
    "settings":{"enabled":true,"when":"always","engine":"host","sid":1,"speed":1.1,"quality":"fast"}}"""

/** Settings → Voice, Read aloud and the PPM voice (`voice-reply-settings.tsx`, ppm/156), on a phone and a tablet. */
abstract class VoiceReplySettingsUiTest(private val mobile: Boolean) {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun has(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun click(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).performScrollTo().performClick()

    private fun show(status: String) {
        server.route("GET /api/speech/tts/status", status)
        server.route("PUT /api/speech/voice-reply-settings") { body -> body.replace("}", ""","when":"voice","engine":"browser","sid":0,"speed":1,"quality":"high"}""") }
        server.route("POST /api/speech/tts/install", NOT_INSTALLED.replace(""""job":null""", """"job":{"phase":"model","receivedBytes":5,"totalBytes":10,"done":false,"error":null}"""))
        server.route("POST /api/speech/tts/uninstall", NOT_INSTALLED)
        val (model, _) = server.model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { VoiceReplySettings(model) }
            }
        }
        composeRule.waitUntil(5_000) { has("Read aloud".uppercase()) }
    }

    @Test
    fun notInstalled_autoListenAndTheLicenseBeforeInstall() {
        show(NOT_INSTALLED)
        assertTrue(has("Every answer has a Listen button"))
        assertTrue(has("Install it below first."))
        assertTrue(has("Without it, the answer arrives as text only."))
        click("Auto-listen")
        composeRule.waitUntil(5_000) { server.bodyOf("PUT /api/speech/voice-reply-settings") != null }
        assertEquals("""{"enabled":true}""", server.bodyOf("PUT /api/speech/voice-reply-settings"))
        composeRule.waitUntil(5_000) { has("Auto-listen after") }
        click("Install…")
        composeRule.waitUntil(5_000) { has("Impersonate a real person without consent") }
        assertTrue(has("licensed under the OpenRAIL-M license"))
        click("I agree to the model's license")
        click("Install")
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/speech/tts/install") != null }
        assertEquals("""{"acceptLicense":true}""", server.bodyOf("POST /api/speech/tts/install"))
        composeRule.waitUntil(5_000) { has("Downloading the model… 50%") }
    }

    @Test
    fun installed_voiceQualityAndRemove() {
        show(INSTALLED)
        assertTrue(has("The same voice on every device."))
        assertTrue(has("M1 · male"))
        assertTrue(has("Fast"))
        assertTrue(has("come back as voice notes in the PPM voice"))
        click("Remove")
        composeRule.waitUntil(5_000) { has("Remove the voice engine?") }
        composeRule.onAllNodes(hasText("Remove"), useUnmergedTree = true).fetchSemanticsNodes().size.let { assertTrue(it >= 2) }
        composeRule.onAllNodes(hasText("Remove"), useUnmergedTree = true)[1].performClick()
        composeRule.waitUntil(5_000) { server.asked.any { it.startsWith("POST /api/speech/tts/uninstall") } }
        composeRule.waitUntil(5_000) { has("Install…") }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class PhoneVoiceReplySettingsUiTest : VoiceReplySettingsUiTest(mobile = true)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class TabletVoiceReplySettingsUiTest : VoiceReplySettingsUiTest(mobile = false)
