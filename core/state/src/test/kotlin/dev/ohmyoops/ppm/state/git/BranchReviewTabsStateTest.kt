package dev.ohmyoops.ppm.state.git

import dev.ohmyoops.ppm.client.BranchDiffFile
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.state.workspace.branchReviewMetadata
import dev.ohmyoops.ppm.state.workspace.deriveTabId
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What keeps several comparisons of one project apart: ids, titles, the match rule and the reviewed ticks. */
class BranchReviewTabsStateTest {
    private class MemoryStore : KeyValueStore {
        val values = HashMap<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    private fun file(path: String, blob: String = "b-$path") = BranchDiffFile(path, null, "M", 1, 0, false, blob)

    @Test
    fun `a comparison has an id of its own and an old tab keeps the one it had`() {
        val old = buildJsonObject { put("projectName", "app") }
        assertEquals("branch-review:app", deriveTabId("branch-review", old))
        val new = branchReviewMetadata("app", null, "main", "feat/x", reviewId = "abcd1234")
        assertEquals("branch-review:app:abcd1234", deriveTabId("branch-review", new))
    }

    @Test
    fun `the title names the pair, and the repository only in a container folder`() {
        assertEquals("main ← feat/x", BranchReviewState.title("main", "feat/x"))
        assertEquals("main ← feat/x · services/api", BranchReviewState.title("main", "feat/x", "services/api"))
    }

    @Test
    fun `a tab matches only its own repository and full pair`() {
        val root = branchReviewMetadata("app", null, "main", "feat/x")
        val nested = branchReviewMetadata("app", "/w/api", "main", "feat/x")
        assertTrue(BranchReviewState.matches(root, "app", null, "main", "feat/x"))
        assertTrue(BranchReviewState.matches(nested, "app", "/w/api", "main", "feat/x"))
        assertFalse(BranchReviewState.matches(nested, "app", null, "main", "feat/x"))
        assertFalse(BranchReviewState.matches(root, "app", "/w/api", "main", "feat/x"))
        assertFalse(BranchReviewState.matches(root, "other", null, "main", "feat/x"))
        assertFalse(BranchReviewState.matches(root, "app", null, "feat/x", "main"))
        assertFalse(BranchReviewState.matches(branchReviewMetadata("app", null, "", ""), "app", null, "", ""))
    }

    @Test
    fun `two repositories with the same branch names keep their own ticks, taking over the old key once`() {
        val prefs = MemoryStore()
        val store = BranchReviewStore(prefs)
        val old = BranchReviewState.reviewKey("app", "main", "dev")
        val api = BranchReviewState.reviewKey("app", "main", "dev", "api")
        assertEquals("ppm:branch-review:app:main:dev", old)
        assertEquals("ppm:branch-review:app@api:main:dev", api)
        assertEquals(old, BranchReviewState.reviewKey("app", "main", "dev", "."))
        store.saveReviewed(old, mapOf("a" to "b-a"))

        assertEquals(mapOf("a" to "b-a"), store.loadReviewed(api, old))
        // Cleared under the new key, the old ticks must not come back.
        store.update(api, old) { BranchReviewState.setAllReviewed(it, listOf(file("a")), false) }
        assertEquals(emptyMap<String, String>(), store.loadReviewed(api, old))
        assertEquals(mapOf("a" to "b-a"), store.loadReviewed(old))
        assertTrue("an emptied key stays in the recent list, so it is dropped in its turn", api in BranchReviewState.decodeRecent(prefs.values[BranchReviewState.RECENT_KEY]))
    }

    @Test
    fun `two tabs on one key change only their own rows`() {
        val store = BranchReviewStore(MemoryStore())
        val key = BranchReviewState.reviewKey("app", "main", "dev")
        // One tab lists a committed file, the other also an untracked one.
        store.update(key) { BranchReviewState.setAllReviewed(it, listOf(file("committed")), true) }
        store.update(key) { BranchReviewState.setAllReviewed(it, listOf(file("untracked")), true) }
        assertEquals(setOf("committed", "untracked"), store.loadReviewed(key).keys)
        store.update(key) { BranchReviewState.setAllReviewed(it, listOf(file("committed")), false) }
        assertEquals(setOf("untracked"), store.loadReviewed(key).keys)
    }

    @Test
    fun `an edited working file is unreviewed again`() {
        val ticked = BranchReviewState.setAllReviewed(emptyMap(), listOf(file("a", "one")), true)
        assertTrue(BranchReviewState.isReviewed(ticked, file("a", "one")))
        assertFalse(BranchReviewState.isReviewed(ticked, file("a", "two")))
    }
}
