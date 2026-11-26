package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The settings the Assistant changed (`assistant-settings-changes.ts`, `assistant-settings-changes-view.ts`). */
class AssistantSettingsChangesTest {
    private val list = SettingChangesList.from(
        WireJson.parse(
            """{"enabled":true,"changes":[
              {"id":3,"at":1763700000000,"sessionId":"s","origin":"telegram","approval":"user","kind":"setting","key":"voice.cleanup_enabled",
               "label":"Voice Input → Haiku clean-up","before":true,"after":false,"beforeText":"Off","afterText":"On","note":null,"undoes":1,
               "undoneAt":null,"undoneBy":null,"undo":null,"future":"x"},
              {"id":2,"at":1763600000000,"sessionId":null,"origin":"ppm","approval":"card","kind":"install","key":"install:whisper",
               "label":"Whisper","before":null,"after":null,"beforeText":null,"afterText":"Installed base","note":null,"undoes":null,
               "undoneAt":null,"undoneBy":null,"undo":{"reason":"not_undoable","detail":"An install is removed in its pane."}},
              {"id":1,"at":1763500000000,"sessionId":"s","origin":"ppm","approval":"full","kind":"setting","key":"voice.cleanup_enabled",
               "label":"Voice Input → Haiku clean-up","beforeText":"On","afterText":"Off","note":null,"undoes":null,
               "undoneAt":1763700000000,"undoneBy":3,"undo":{"reason":"undone"}},
              {"noId":true}
            ]}""",
        ),
    )

    @Test
    fun `the list is read field by field and a row without an id is left out`() {
        assertEquals(true, list.enabled)
        assertEquals(listOf(3L, 2L, 1L), list.changes.map { it.id })
        val first = list.changes[0]
        assertEquals("telegram", first.origin)
        assertEquals("Off", first.beforeText)
        assertEquals(1L, first.undoes)
        assertNull(first.undo)
        assertEquals(SettingUndoBlock.Undone, list.changes[2].undo)
        assertEquals(SettingChangesList(false, emptyList()), SettingChangesList.from(null))
    }

    @Test
    fun `an undo block the app does not know offers no Undo`() {
        val row = SettingChange.from(WireJson.parse("""{"id":9,"undo":{"reason":"new_reason"}}"""))
        assertEquals(SettingUndoBlock.NotUndoable(""), row?.undo)
        assertEquals(SettingUndoBlock.Moved("High"), SettingChange.from(WireJson.parse("""{"id":9,"undo":{"reason":"moved","current":"High"}}"""))?.undo)
    }

    @Test
    fun `filters keep settings, installs, or what was undone or undoes`() {
        assertEquals(listOf(3L, 2L, 1L), filterSettingChanges(list.changes, SettingChangesFilter.ALL).map { it.id })
        assertEquals(listOf(3L, 1L), filterSettingChanges(list.changes, SettingChangesFilter.SETTINGS).map { it.id })
        assertEquals(listOf(2L), filterSettingChanges(list.changes, SettingChangesFilter.INSTALLS).map { it.id })
        assertEquals(listOf(3L, 1L), filterSettingChanges(list.changes, SettingChangesFilter.UNDONE).map { it.id })
    }

    @Test
    fun `badges say where and how, and what a row undoes`() {
        assertEquals(
            listOf(SettingChangeBadge("Telegram", "plain"), SettingChangeBadge("Undoes #1", "plain"), SettingChangeBadge("Your undo", "plain")),
            settingChangeBadges(list.changes[0]),
        )
        assertEquals(listOf(SettingChangeBadge("PPM", "plain"), SettingChangeBadge("Allowed on card", "card")), settingChangeBadges(list.changes[1]))
        assertEquals(listOf(SettingChangeBadge("PPM", "plain"), SettingChangeBadge("Full · no card", "full")), settingChangeBadges(list.changes[2]))
    }

    @Test
    fun `the note says why there is no Undo`() {
        assertNull(settingUndoNote(list.changes[0]) { "t" })
        // An install's reason is not shown: its pane removes it.
        assertNull(settingUndoNote(list.changes[1]) { "t" })
        assertEquals("Undone Nov 21.", settingUndoNote(list.changes[2]) { "Nov 21" })
        val moved = list.changes[0].copy(undo = SettingUndoBlock.Moved("High"))
        assertEquals("Changed again since (now High) — can't undo.", settingUndoNote(moved) { "t" })
        val fixed = list.changes[0].copy(undo = SettingUndoBlock.NotUndoable("Set in the pane."))
        assertEquals("Set in the pane.", settingUndoNote(fixed) { "t" })
    }

    @Test
    fun `a tool's answer is read, and anything else is none`() {
        val result = SettingsToolResult.from(
            WireJson.parse(
                """{"outcome":"changed","approval":"full","changes":[{"changeId":4,"key":"theme","label":"Theme","before":"Dark","after":"Light"},""" +
                    """{"changeId":"5","key":"x","label":"X"}],"note":"ok"}""",
            ),
        )
        assertEquals("changed", result?.outcome)
        assertEquals("full", result?.approval)
        assertEquals(listOf(SettingsToolChange(4, "theme", "Theme", "Dark", "Light", null)), result?.changes)
        val installing = SettingsToolResult.from(WireJson.parse("""{"outcome":"installing","approval":"sneaky","changes":[],"install":{"component":"whisper","option":"base"}}"""))
        assertNull(installing?.approval)
        assertEquals("whisper", installing?.installComponent)
        assertEquals("base", installing?.installOption)
        assertNull(SettingsToolResult.from(WireJson.parse("""{"outcome":"declined"}""")))
        assertNull(SettingsToolResult.from(WireJson.parse("""[1]""")))
    }
}
