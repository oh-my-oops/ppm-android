package dev.ohmyoops.ppm.state.osexplorer

import dev.ohmyoops.ppm.protocol.HostFilesystem
import dev.ohmyoops.ppm.protocol.HostPlace
import org.junit.Assert.assertEquals
import org.junit.Test

/** `place-labels.ts` (ba6407790): same-named places say where they sit; one folder listed twice is one place. */
class HostPlaceLabelsTest {
    @Test
    fun `where a folder sits is short - home, inside home, a drive, or its parent`() {
        assertEquals("~", HostPlaceLabels.locationHint("/home/me/Projects", "/home/me"))
        assertEquals("~/work", HostPlaceLabels.locationHint("/home/me/work/Projects", "/home/me/"))
        assertEquals("/srv", HostPlaceLabels.locationHint("/srv/Projects", "/home/me"))
        assertEquals("D:", HostPlaceLabels.locationHint("D:\\Projects", "C:\\Users\\me"))
        assertEquals("a root names itself", "/", HostPlaceLabels.locationHint("/", "/home/me"))
    }

    @Test
    fun `names compare without case, and a unique name stays bare`() {
        val labels = HostPlaceLabels.label(
            listOf("/srv/projects" to "projects", "/home/me/Projects" to "Projects", "/home/me/Music" to "Music", "/srv/projects" to "again"),
            "/home/me", { it.second }, { it.first },
        ).map { it.second }
        assertEquals(listOf("projects · /srv", "Projects · ~", "Music"), labels)
    }

    @Test
    fun `the places list labels PPM pins and the host's pins as one list`() {
        val host = HostFilesystem("darwin", "/", "/Users/me", "mac", emptyList(), emptyList(), listOf(HostPlace("Code", "/Users/me/Code")), emptyList())
        val sections = hostPlaceSections(listOf(HostPlace("Code", "/Volumes/ext/Code")), host, hostPlacesVocab(windows = false))
        assertEquals(listOf("Code · /Volumes/ext"), sections.first { it.title == "Pinned" }.places.map { it.label })
        assertEquals(listOf("Code · ~"), sections.first { it.title == "Favorites" }.places.map { it.label })
    }
}
