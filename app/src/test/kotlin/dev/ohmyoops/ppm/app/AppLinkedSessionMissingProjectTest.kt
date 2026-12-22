package dev.ohmyoops.ppm.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.protocol.ProjectInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A chat link or chip into a project this PPM does not have says so instead of doing nothing (ppm/224). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLinkedSessionMissingProjectTest {
    @Test
    fun `opening a chat of a project PPM does not have names it`() {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.projects = listOf(ProjectInfo("p", "/repo/p"))
        model.selectedProject = "p"
        model.toasts.clear()

        model.openLinkedSession("ghost", "s1", "claude", "Night plan")

        val said = "Project \"ghost\" is not in this PPM"
        assertEquals(listOf(said), model.toasts.map { it.message.title })
        assertEquals("the screen stays where it was", "p", model.selectedProject)

        model.toasts.clear()
        model.openTurnRef("ghost", "claude", "s1", "t1", "Night plan")

        assertEquals("a chip with a turn says the same, once", listOf(said), model.toasts.map { it.message.title })
    }
}
