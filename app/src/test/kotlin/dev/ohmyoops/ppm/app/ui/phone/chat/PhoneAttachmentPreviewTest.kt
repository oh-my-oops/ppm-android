package dev.ohmyoops.ppm.app.ui.phone.chat

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.ComposerAttachment
import dev.ohmyoops.ppm.app.ui.openComposerPreview
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.GalleryImage
import dev.ohmyoops.ppm.design.ImageViewer
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** ppm/220: a picture waiting in the phone's message box opens full size when its card is tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp")
class PhoneAttachmentPreviewTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: org.junit.rules.RuleChain = dev.ohmyoops.ppm.app.withComposeActivity(composeRule)

    private fun picture(id: String, name: String = "$id.png") = ComposerAttachment(
        id, name, isImage = true, status = ComposerAttachment.Status.READY,
        file = File.createTempFile("p220-$id", ".png"), mediaType = "image/png",
        thumbnail = FakeBitmap, probed = true,
    )

    @Test
    fun `a tap on a picture card in the tray opens that picture`() {
        val opened = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAttachmentTray(
                    attachments = listOf(PhoneDraftAttachment("i", "pic.png", "1 KB", isImage = true, previewable = true)),
                    onRemove = {},
                    onOpen = { opened += it },
                )
            }
        }
        composeRule.onNode(hasClickAction() and hasText("pic.png")).performClick()
        assertEquals(listOf("i"), opened)
    }

    @Test
    fun `a card that is not a picture this device can show opens nothing`() {
        val opened = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAttachmentTray(
                    attachments = listOf(PhoneDraftAttachment("d", "doc.pdf", "2 KB")),
                    onRemove = {},
                    onOpen = { opened += it },
                )
            }
        }
        composeRule.onNode(hasText("doc.pdf")).performClick()
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `the tray marks a picture with a copy and a thumbnail as previewable, and nothing else`() {
        val noCopy = picture("n").copy(file = null)
        val file = ComposerAttachment("f", "a.txt", isImage = false, status = ComposerAttachment.Status.READY)
        val shown = phoneDraftAttachments(listOf(picture("p"), noCopy, file))
        assertEquals(listOf(true, false, false), shown.map { it.previewable })
    }

    @Test
    fun `opening a picture shows the box's pictures in order, on the one tapped`() {
        val shownImages = mutableListOf<List<GalleryImage>>()
        val shownIndex = mutableListOf<Int>()
        val viewer = ImageViewer { images, index -> shownImages += images; shownIndex += index }
        val doc = ComposerAttachment("d", "d.pdf", isImage = false, status = ComposerAttachment.Status.READY)
        openComposerPreview(viewer, listOf(picture("a"), doc, picture("c")), "c")
        assertEquals(1, shownImages.size)
        assertEquals(listOf("composer:a", "composer:c"), shownImages.single().map { it.key })
        assertEquals(listOf(1), shownIndex)
    }

    @Test
    fun `no viewer, or a file that is not a picture, opens nothing`() {
        var calls = 0
        val viewer = ImageViewer { _, _ -> calls++ }
        val doc = ComposerAttachment("d", "d.pdf", isImage = false, status = ComposerAttachment.Status.READY)
        openComposerPreview(null, listOf(picture("a")), "a")
        openComposerPreview(viewer, listOf(picture("a"), doc), "d")
        openComposerPreview(viewer, listOf(picture("a")), "missing")
        assertEquals(0, calls)
    }
}

/** A picture's thumbnail with no pixels: Robolectric's default graphics cannot make a real bitmap. */
private object FakeBitmap : ImageBitmap {
    override val colorSpace: ColorSpace get() = ColorSpaces.Srgb
    override val config: ImageBitmapConfig get() = ImageBitmapConfig.Argb8888
    override val hasAlpha: Boolean get() = true
    override val height: Int get() = 1
    override val width: Int get() = 1
    override fun prepareToDraw() {}
    override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) {}
}
