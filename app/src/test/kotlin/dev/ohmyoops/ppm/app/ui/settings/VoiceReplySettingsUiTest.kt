package dev.ohmyoops.ppm.app.ui.settings

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaPlayer
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.ohmyoops.ppm.app.ui.VoiceReplySettings
import dev.ohmyoops.ppm.app.ui.writeVoiceSample
import dev.ohmyoops.ppm.app.ui.assistant.ScriptedAssistantServer
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmLog
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
private const val APACHE = """{"id":"apache-2.0","name":"Apache License 2.0","url":"https://huggingface.co/x","kind":"apache2","notice":"Copyright VieNeu","caveats":["Some training data states no license."],"restrictions":[]}"""
private const val OPEN_RAIL = """{"id":"openrail-m","name":"OpenRAIL-M","url":"https://x","kind":"openRail","notice":"","caveats":[],"restrictions":["Impersonate a real person without consent"]}"""

private fun voiceModel(id: String, name: String, engine: String, voice: String, license: String, installed: Boolean, int8Supported: Boolean = true): String {
    val voices = (0..4).joinToString(",") { """{"sid":$it,"name":"$voice","gender":"female"}""" }
    return """{"id":"$id","name":"$name","engine":"$engine","langs":["vi"],"voices":[$voices],"defaultVoice":4,"sampleRate":44100,
        "license":$license,"installed":$installed,"downloadBytes":250000000,"cpuNote":"Runs on any recent computer.","int8Supported":$int8Supported}"""
}

/** The status of a host with more than one voice model, the ones in [installed] on disk, [reads] reading with voice 4. */
private fun modelStatus(installed: Set<String>, reads: String? = null, chosen: String? = null): String {
    val models = listOf(
        voiceModel("supertonic-3", "Supertonic 3", "supertonic", "F5", OPEN_RAIL, "supertonic-3" in installed),
        voiceModel("vieneu-v3-turbo", "VieNeu-TTS v3 Turbo", "vieneu", "Hải Đăng", APACHE, "vieneu-v3-turbo" in installed),
        voiceModel("vieneu-v3-turbo-int8", "VieNeu-TTS v3 Turbo (int8)", "vieneu", "Hải Đăng", APACHE, installed = false, int8Supported = false),
        voiceModel("korva-tts", "KorvaTTS", "supertonic", "Ngọc Lan", APACHE.replace("Some training data", "Part of the Korva data"), "korva-tts" in installed),
    ).joinToString(",")
    val model = chosen?.let { ""","model":"$it"""" }.orEmpty()
    return """{"supported":true,"installed":${reads != null},"modelId":"supertonic-3","downloadBytes":0,"license":$OPEN_RAIL,"job":null,"missingTool":null,
        "voices":[],"restrictions":[],"ffmpeg":true,"models":[$models],"reads":${reads?.let { """{"model":"$it","sid":4}""" } ?: "null"},
        "settings":{"enabled":true,"when":"always","engine":"host","sid":4,"speed":1,"quality":"high"$model}}"""
}

abstract class VoiceReplySettingsUiTest(private val mobile: Boolean) {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun has(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun click(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).performScrollTo().performClick()

    /** Whether Settings → Voice is on screen; false is the user leaving it. */
    private val shown = mutableStateOf(true)

    private fun show(status: String): AppModel {
        server.route("GET /api/speech/tts/status", status)
        server.route("PUT /api/speech/voice-reply-settings") { body -> body.replace("}", ""","when":"voice","engine":"browser","sid":0,"speed":1,"quality":"high"}""") }
        server.route("POST /api/speech/tts/install", NOT_INSTALLED.replace(""""job":null""", """"job":{"phase":"model","receivedBytes":5,"totalBytes":10,"done":false,"error":null}"""))
        server.route("POST /api/speech/tts/uninstall", NOT_INSTALLED)
        val (model, _) = server.model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                if (shown.value) Column(Modifier.verticalScroll(rememberScrollState())) { VoiceReplySettings(model) }
            }
        }
        composeRule.waitUntil(5_000) { has("Read aloud".uppercase()) }
        return model
    }

    /** The players made from here on, as Robolectric sees them; any file plays for two seconds. */
    private fun players(): List<ShadowMediaPlayer> {
        val made = CopyOnWriteArrayList<ShadowMediaPlayer>()
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(2_000, 0) }
        ShadowMediaPlayer.setCreateListener { _, shadow -> made += shadow }
        return made
    }

    private fun samplesOnDisk() =
        ApplicationProvider.getApplicationContext<Application>().cacheDir.listFiles().orEmpty().filter { it.name.startsWith("voice-sample-") }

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

    @Test
    fun installed_everyRowKeepsItsLabelBesideItsControl() {
        show(INSTALLED)
        // A select took the whole row once, leaving its label and the Listen button no width at all.
        for (text in listOf("Speed", "Quality", "Auto-listen after")) {
            val node = composeRule.onNodeWithText(text, useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
            assertTrue("the $text label is drawn (${node.size})", node.size.width > 0)
        }
        // The merged nodes: the voice select and the Listen button beside it.
        val voice = composeRule.onNodeWithText("M1 · male").performScrollTo().fetchSemanticsNode().boundsInRoot
        val listen = composeRule.onNodeWithText("Listen").fetchSemanticsNode().boundsInRoot
        assertTrue("the Listen button is drawn ($listen)", listen.width > 0)
        assertTrue("after the voice", listen.left >= voice.right)
    }

    @Test
    fun aSampleStillDownloadingWhenSettingsCloses_neverPlays() {
        val made = players()
        val gate = CountDownLatch(1)
        server.route("POST /api/speech/tts/preview") { _ ->
            gate.await(10, TimeUnit.SECONDS)
            "\"sample\""
        }
        val model = show(INSTALLED)
        click("Listen")
        composeRule.waitUntil(5_000) { server.asked.any { it.startsWith("POST /api/speech/tts/preview") } }
        // The user leaves Settings on the same server while the sample is on its way.
        composeRule.runOnIdle { shown.value = false }
        composeRule.waitForIdle()
        gate.countDown()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(20)
        }
        composeRule.waitForIdle()
        assertTrue("no player is made for a screen that is gone", made.isEmpty())
        assertTrue("nor any toast", model.toasts.isEmpty())
        assertTrue("nor a file left", samplesOnDisk().isEmpty())
    }

    @After
    fun restoreWrite() {
        writeVoiceSample = { file, bytes -> file.writeBytes(bytes) }
    }

    @Test
    fun aSampleWhoseWriteFailsPartWay_isDeletedAndNeverPlays() {
        val made = players()
        server.route("POST /api/speech/tts/preview", "\"sample\"")
        var written: java.io.File? = null
        // A full disk: the file is made and half written, then the write fails.
        writeVoiceSample = { file, bytes ->
            written = file
            file.writeBytes(bytes.copyOf(bytes.size / 2))
            throw IOException("No space left on device")
        }
        val model = show(INSTALLED)
        click("Listen")
        composeRule.waitUntil(5_000) { model.toasts.isNotEmpty() }
        assertEquals("Could not read the sample", model.toasts.single().message.title)
        assertTrue("the write was reached", written != null)
        assertFalse("the half-written file is deleted", written!!.exists())
        assertTrue(samplesOnDisk().isEmpty())
        assertTrue("nothing plays", made.isEmpty())
    }

    @Test
    fun aSampleWhoseWriteFails_isGoneBeforeTheMessageShows() {
        server.route("POST /api/speech/tts/preview", "\"sample\"")
        writeVoiceSample = { file, bytes ->
            file.writeBytes(bytes.copyOf(bytes.size / 2))
            throw IOException("No space left on device")
        }
        show(INSTALLED)
        // Every toast is logged as it goes up, on the thread that raised it: what is on disk then.
        var onDiskWhenShown: List<String>? = null
        val before = PpmLog.sink
        PpmLog.sink = object : PpmLog.Sink {
            override fun line(priority: Int, tag: String, message: String, error: Throwable?) {
                if (tag == "toast") onDiskWhenShown = samplesOnDisk().map { it.name }
            }

            override fun renderError(where: String, message: String, error: Throwable?) = Unit
        }
        try {
            click("Listen")
            composeRule.waitUntil(5_000) { onDiskWhenShown != null }
            assertEquals(emptyList<String>(), onDiskWhenShown)
        } finally {
            PpmLog.sink = before
        }
    }

    @Test
    fun aSampleThatFinishes_releasesItsPlayer() {
        val made = players()
        server.route("POST /api/speech/tts/preview", "\"sample\"")
        show(INSTALLED)
        click("Listen")
        composeRule.waitUntil(5_000) { made.singleOrNull()?.state == ShadowMediaPlayer.State.STARTED }
        assertTrue("the sample's file goes once the player holds it", samplesOnDisk().isEmpty())
        // Two seconds of sample, then the player is let go.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        composeRule.waitForIdle()
        assertEquals(ShadowMediaPlayer.State.END, made.single().state)
    }

    private fun inCard(model: String, text: String) =
        composeRule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("voice-model-$model")), useUnmergedTree = true)

    private fun clickIn(model: String, text: String) = inCard(model, text).performScrollTo().performClick()

    private fun exact(text: String) = composeRule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun models_eachOneInstallsOnlyAfterItsOwnLicense() {
        show(modelStatus(emptySet()))
        assertTrue(has("Install a voice model below first."))
        inCard("vieneu-v3-turbo-int8", "Install…").assertDoesNotExist()
        assertTrue(has("which this model needs"))
        clickIn("korva-tts", "Install…")
        composeRule.waitUntil(5_000) { has("Part of the Korva data states no license.") }
        clickIn("vieneu-v3-turbo", "Install…")
        composeRule.waitUntil(5_000) { has("Some training data states no license.") }
        assertFalse(has("Part of the Korva data"))
        assertTrue(has("licensed under the Apache License 2.0"))
        assertTrue(has("Copyright VieNeu"))
        clickIn("vieneu-v3-turbo", "Install")
        composeRule.waitForIdle()
        assertEquals(null, server.bodyOf("POST /api/speech/tts/install"))
        clickIn("vieneu-v3-turbo", "I agree to the model's license")
        clickIn("vieneu-v3-turbo", "Install")
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/speech/tts/install") != null }
        assertEquals("""{"model":"vieneu-v3-turbo","acceptLicense":true}""", server.bodyOf("POST /api/speech/tts/install"))
    }

    @Test
    fun models_aReadingVieneuHasItsOwnVoiceAndNoSpeedOrQuality() {
        players()
        server.route("POST /api/speech/tts/preview", "\"sample\"")
        show(modelStatus(setOf("vieneu-v3-turbo"), reads = "vieneu-v3-turbo", chosen = "vieneu-v3-turbo"))
        assertTrue(has("VieNeu-TTS v3 Turbo, read on the PPM host."))
        assertTrue(has("VieNeu-TTS v3 Turbo · Hải Đăng"))
        assertTrue(has("Hải Đăng · female"))
        assertFalse(exact("Quality"))
        assertTrue(has("VieNeu-TTS v3 Turbo reads at its own pace: speed applies to Supertonic 3, KorvaTTS and the phone voice."))
        click("Listen")
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/speech/tts/preview") != null }
        val body = server.bodyOf("POST /api/speech/tts/preview")!!
        assertTrue(body, body.contains("\"model\":\"vieneu-v3-turbo\"") && body.contains("\"sid\":4"))
    }

    @Test
    fun models_korvaKeepsSpeedAndQuality() {
        show(modelStatus(setOf("korva-tts"), reads = "korva-tts", chosen = "korva-tts"))
        assertTrue(has("KorvaTTS · Ngọc Lan"))
        assertTrue(exact("Quality"))
        assertFalse(has("reads at its own pace"))
    }

    @Test
    fun models_removingOneNamesItAndLeavesTheRest() {
        val both = setOf("vieneu-v3-turbo", "korva-tts")
        show(modelStatus(both, reads = "vieneu-v3-turbo", chosen = "vieneu-v3-turbo"))
        clickIn("korva-tts", "Remove")
        composeRule.waitUntil(5_000) { has("Remove KorvaTTS?") }
        assertTrue(has("The model and the files only it uses are deleted from this host."))
        // The card under the dialog has a Remove of its own; the dialog's comes last.
        val removes = composeRule.onAllNodes(hasText("Remove"), useUnmergedTree = true)
        removes[removes.fetchSemanticsNodes().lastIndex].performClick()
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/speech/tts/uninstall") != null }
        assertEquals("""{"model":"korva-tts"}""", server.bodyOf("POST /api/speech/tts/uninstall"))
    }

    @Test
    fun models_asksForOneWhenNothingReadsYet() {
        show(modelStatus(setOf("vieneu-v3-turbo"), chosen = "korva-tts"))
        assertTrue(has("Choose the model replies read with. KorvaTTS is not installed."))
        assertTrue(has("Choose a model…"))
    }

}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class PhoneVoiceReplySettingsUiTest : VoiceReplySettingsUiTest(mobile = true)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class TabletVoiceReplySettingsUiTest : VoiceReplySettingsUiTest(mobile = false)
