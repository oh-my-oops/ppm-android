package dev.ohmyoops.ppm.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.state.workspace.LayoutStorage
import dev.ohmyoops.ppm.state.workspace.PanelLayout
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A tapped notification (`/project/<name>?openChat=<provider>/<session>`) opens its chat and asks the phone
 * to show it. The phone's screen follows its own history, so the chat used to open behind whatever tab was
 * on screen and the tap looked like it went nowhere (anh, 2026-12-08).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationLinkVisitTest {

    private fun store() = WorkspaceStore(object : LayoutStorage {
        override fun load(project: String): PanelLayout? = null

        override fun save(project: String, layout: PanelLayout) = Unit
    }, isMobile = { true }).apply { switchProject("ppm") }

    @Test
    fun aNotificationsChat_isOpenedAndShownOnThePhone() {
        val model = AppModel(ApplicationProvider.getApplicationContext<Context>())
        val store = store()

        model.openFromUrl(store, "chat", "claude/4b8e2f6a-1c3d-4e5f-8a9b-0c1d2e3f4a5b", "ppm")

        val chat = store.state.value.panels.values.flatMap { it.tabs }.single { it.type == "chat" }
        assertEquals("4b8e2f6a-1c3d-4e5f-8a9b-0c1d2e3f4a5b", chat.metaString("sessionId"))
        val visit = model.phoneTabVisit
        assertNotNull("the phone is asked to show the chat", visit)
        assertEquals(chat.id, visit!!.tabId)
    }

    @Test
    fun aNotificationForAChatAlreadyOpen_showsThatTab() {
        val model = AppModel(ApplicationProvider.getApplicationContext<Context>())
        val store = store()
        model.openFromUrl(store, "chat", "claude/4b8e2f6a-1c3d-4e5f-8a9b-0c1d2e3f4a5b", "ppm")
        val first = model.phoneTabVisit!!

        // A second tap on the same chat's notification, after the user went elsewhere.
        model.openFromUrl(store, "chat", "claude/4b8e2f6a-1c3d-4e5f-8a9b-0c1d2e3f4a5b", "ppm")

        val second = model.phoneTabVisit!!
        assertEquals(first.tabId, second.tabId)
        assertEquals(first.seq + 1, second.seq)
    }
}
