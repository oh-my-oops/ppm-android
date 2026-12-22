package dev.ohmyoops.ppm.state.workspace

import dev.ohmyoops.ppm.state.git.BranchReviewState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A comparison's title until its tab has read the repositories and names the pair. */
const val BRANCH_REVIEW_TITLE = "Branch Review"

/** The metadata of a new comparison: a [repo] only in a container folder, a pair only when known. */
fun branchReviewMetadata(
    project: String,
    repo: String?,
    base: String,
    head: String,
    uncommitted: Boolean = false,
    reviewId: String = webRandomId(),
): JsonObject = buildJsonObject {
    put("projectName", project)
    put("reviewId", reviewId)
    if (repo != null) put("repo", repo)
    if (base.isNotEmpty()) put("base", base)
    if (head.isNotEmpty()) put("head", head)
    if (uncommitted) put("uncommitted", true)
}

/**
 * "Review branch…": focuses the tab already comparing [base] with [head] in [repo], else opens one.
 * With no full pair to compare (only one branch, a detached head, repositories not read in time) an
 * unfinished tab of the same repository is focused instead, so pressing again does not pile up tabs.
 * Answers the tab's id, or an empty one when there is nowhere to open it.
 */
fun WorkspaceStore.openBranchReview(project: String, repo: String?, base: String, head: String, title: String): String {
    val full = base.isNotEmpty() && head.isNotEmpty()
    val st = state.value
    // A phone draws no floating window: a tab focused in one would show nothing.
    val windows = if (mobile) emptyList() else st.panels.keys.filter(::isWindowPanelId)
    for (panelId in st.gridPanelIds + windows) {
        val found = st.panels[panelId]?.tabs?.firstOrNull { tab ->
            fun m(key: String) = BranchReviewState.text(tab.metadata, key)
            when {
                tab.type != "branch-review" -> false
                full -> BranchReviewState.matches(tab.metadata, project, repo, base, head)
                else -> m("projectName") == project && m("repo") == repo && (m("base") == null || m("head") == null)
            }
        } ?: continue
        setActiveTab(found.id, panelId)
        raiseWindowOf(panelId)
        return found.id
    }
    return openTab(NewTab("branch-review", title, project, branchReviewMetadata(project, repo, base, head)))
}
