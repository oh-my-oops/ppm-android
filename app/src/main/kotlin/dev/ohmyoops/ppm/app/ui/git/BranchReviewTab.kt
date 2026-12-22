package dev.ohmyoops.ppm.app.ui.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.LocalWindowContentVisible
import dev.ohmyoops.ppm.client.BranchDiff
import dev.ohmyoops.ppm.client.BranchDiffFile
import dev.ohmyoops.ppm.client.ChangeSide
import dev.ohmyoops.ppm.client.ChangedFile
import dev.ohmyoops.ppm.client.GitBranch
import dev.ohmyoops.ppm.client.GitRepo
import dev.ohmyoops.ppm.client.gitBranchDiff
import dev.ohmyoops.ppm.client.gitBranches
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FileIcon
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.LucideIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.state.git.BranchReviewState
import dev.ohmyoops.ppm.state.git.GitFileTree
import dev.ohmyoops.ppm.state.git.GitRepoScope
import dev.ohmyoops.ppm.state.git.GitTreeNode
import dev.ohmyoops.ppm.state.workspace.BRANCH_REVIEW_TITLE
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import dev.ohmyoops.ppm.state.workspace.branchReviewMetadata
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Branch Review tab (`branch-review` -> `src/web/components/branch-review/branch-review-tab.tsx`).
 * The comparison it shows (repository, pair, whether the working tree is in it) lives in the tab's
 * metadata alone, so several tabs keep their own and every device sharing the layout reads them.
 */
@Composable
fun BranchReviewBody(
    model: AppModel,
    tab: WorkspaceTab,
    /** One write to the tab: a title (null keeps it) and metadata changes (a null value removes). */
    write: (title: String?, changes: Map<String, JsonElement?>) -> Unit = { title, changes ->
        model.updateTabTitleAndMetadata(tab.id, title, *changes.toList().toTypedArray())
    },
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val scope = rememberCoroutineScope()
    val api = model.api
    val projectName = tab.metaString("projectName")?.takeIf { it.isNotEmpty() } ?: model.selectedProject

    if (projectName == null) {
        Box(
            modifier = Modifier.fillMaxSize().padding(16.dp).testTag("branch-review-no-project"),
            contentAlignment = Alignment.Center,
        ) {
            BasicText("Select a project to review branches", style = PpmFont.sans(13, lineHeight = 18, color = tokens.text3.color))
        }
        return
    }

    LaunchedEffect(projectName, api) {
        model.loadGitRepos(projectName)
    }

    val discovery = model.gitDiscovery[projectName]
    val container = discovery?.rootIsRepo == false
    val savedRepo = BranchReviewState.text(tab.metadata, "repo")
    val noRepo = GitRepoScope.hasNoRepo(discovery)
    // A container tab keeps its own repository: one that is gone asks again, never borrowing
    // Source Control's, which only starts off a tab that has none yet.
    val repo: GitRepo? = when {
        discovery == null -> null
        discovery.rootIsRepo -> discovery.repos.firstOrNull()
        savedRepo != null -> discovery.repos.firstOrNull { it.path == savedRepo }
        else -> GitRepoScope.resolveRepo(discovery, model.gitChosenRepoPath[projectName])
    }
    val needsPick = discovery != null && !noRepo && repo == null
    val relative = if (container) repo?.relative else null
    // The list of repositories may be older than a checkout the tab names.
    LaunchedEffect(savedRepo) {
        if (needsPick && savedRepo != null) model.loadGitRepos(projectName, force = true)
    }

    val visible = LocalWindowContentVisible.current && model.windowVisible
    // Bumped by Reload and by a change to a committed comparison: both reads start over.
    var restart by remember { mutableIntStateOf(0) }
    val aiOpenAt = tab.metadata["aiOpenAt"]

    var error by remember(projectName, repo?.path) { mutableStateOf<String?>(null) }
    // Kept apart from the diff's own error: a diff that loads must not hide that the branch list did not.
    var branchesError by remember(projectName, repo?.path) { mutableStateOf<String?>(null) }
    var branchList by remember(projectName, repo?.path) { mutableStateOf<List<GitBranch>?>(null) }
    var branchesSettled by remember(projectName, repo?.path) { mutableStateOf(false) }
    // Whether the last read answered: an older list cannot say which branch is checked out now.
    var branchesRead by remember(projectName, repo?.path) { mutableStateOf(false) }
    suspend fun readBranches() {
        val client = api ?: return
        if (repo == null) return
        try {
            branchList = client.gitBranches(projectName, repo, fresh = true)
            branchesRead = true
            branchesError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            branchesRead = false
            branchesError = model.describe(e)
        }
        branchesSettled = true
    }
    LaunchedEffect(projectName, repo?.path, api, restart, aiOpenAt) { readBranches() }

    val branches = branchList.orEmpty()
    val current = branches.firstOrNull { it.current }?.name
    val savedBase = BranchReviewState.text(tab.metadata, "base")
    val savedHead = BranchReviewState.text(tab.metadata, "head")
    val head = savedHead ?: current.orEmpty()
    val base = savedBase ?: if (branchList == null) "" else BranchReviewState.defaultBase(branches, current)
    val headIsCurrent = current != null && head == current
    val wantsUncommitted = (tab.metadata["uncommitted"] as? JsonPrimitive)?.booleanOrNull == true

    // What the tab has not settled yet is pinned in one write: its repository, the default pair and
    // the title. Only from a tab on screen, since the layout is shared with every other device.
    LaunchedEffect(visible, repo?.path, base, head, savedRepo, savedBase, savedHead, tab.title) {
        if (!visible || repo == null) return@LaunchedEffect
        val changes = LinkedHashMap<String, JsonElement?>()
        if (container && savedRepo == null) changes["repo"] = JsonPrimitive(repo.path)
        if (savedBase == null && base.isNotEmpty()) changes["base"] = JsonPrimitive(base)
        if (savedHead == null && head.isNotEmpty()) changes["head"] = JsonPrimitive(head)
        val title = if (base.isNotEmpty() && head.isNotEmpty()) {
            BranchReviewState.title(base, head, relative).takeIf { it != tab.title }
        } else {
            null
        }
        if (changes.isNotEmpty() || title != null) write(title, changes)
    }

    // The diff waits for the branches: whether `uncommitted` is asked at all depends on them.
    val request = if (repo != null && branchesSettled && base.isNotEmpty() && head.isNotEmpty()) {
        DiffRequest(repo.path, base, head, if (headIsCurrent) wantsUncommitted else null)
    } else {
        null
    }
    var loaded by remember(projectName) { mutableStateOf<Pair<DiffRequest, BranchDiff>?>(null) }
    var loading by remember(projectName) { mutableStateOf(false) }
    // Whether this server answers `uncommitted` for this pair: without it there is no checkbox.
    var answersUncommitted by remember(projectName, repo?.path, base, head) { mutableStateOf(false) }
    var selectedPath by remember(projectName, repo?.path) { mutableStateOf<String?>(null) }
    val lastLoadMs = remember { longArrayOf(0L) }
    // Edits to a working-tree comparison: one read at a time and at most one more waiting.
    val edits = remember { Channel<Unit>(Channel.CONFLATED) }

    suspend fun loadDiff(asked: DiffRequest) {
        val client = api ?: return
        if (repo == null) return
        val started = TimeSource.Monotonic.markNow()
        loading = true
        try {
            val res = client.gitBranchDiff(projectName, base = asked.base, head = asked.head, repo = repo, uncommitted = asked.uncommitted)
            loaded = asked to res
            error = null
            if (asked.uncommitted != null) answersUncommitted = res.uncommitted != null
            if (res.files.none { it.path == selectedPath }) selectedPath = BranchReviewState.firstReviewable(res.files)?.path
            // Refused what was asked: the branch may have been switched outside PPM.
            if (asked.uncommitted == true && res.uncommitted == false) readBranches()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loaded = null
            error = model.describe(e)
            // Keeps the box that was ticked on screen, so it can be unticked.
            if (asked.uncommitted == true) answersUncommitted = true
        } finally {
            lastLoadMs[0] = started.elapsedNow().inWholeMilliseconds
            loading = false
        }
    }

    LaunchedEffect(request, api, restart, aiOpenAt) {
        val asked = request ?: return@LaunchedEffect
        loadDiff(asked)
        for (edit in edits) {
            delay(maxOf(EDIT_RELOAD_DELAY_MS, lastLoadMs[0]))
            edits.tryReceive()
            readBranches()
            loadDiff(asked)
        }
    }

    val workingTree = request?.uncommitted == true
    val followsEdits by rememberUpdatedState(workingTree)
    val onScreen by rememberUpdatedState(visible)
    LaunchedEffect(projectName, api) {
        model.gitChangedEvents.filter { it == projectName }.collect {
            if (!followsEdits) restart++ else if (onScreen) edits.trySend(Unit)
        }
    }
    // Back on screen, or the socket back up: edits made meanwhile were never announced here.
    LaunchedEffect(visible) {
        if (visible && followsEdits && loaded != null) edits.trySend(Unit)
    }
    LaunchedEffect(projectName, api) {
        model.eventsReadyEvents.collect {
            if (followsEdits && onScreen) edits.trySend(Unit)
        }
    }

    // A list is shown, and ticked, only while it answers what the tab asks for now.
    val currentDiff = loaded?.takeIf { it.first == request }?.second

    var listOpen by remember { mutableStateOf(false) }
    val stateKey = if (repo != null && base.isNotEmpty() && head.isNotEmpty()) {
        BranchReviewState.reviewKey(projectName, base, head, relative)
    } else {
        null
    }
    // Where a repository of a container folder kept its ticks before the key named it.
    val legacyKey = if (stateKey != null && relative != null) BranchReviewState.reviewKey(projectName, base, head) else null
    var reviewed by remember(stateKey) {
        mutableStateOf(stateKey?.let { model.branchReviewStore.loadReviewed(it, legacyKey) }.orEmpty())
    }
    var collapsed by remember(stateKey) { mutableStateOf<Set<String>>(emptySet()) }

    // Not while the head is checked out: a committed list leaves out files whose ticks still stand.
    LaunchedEffect(stateKey, currentDiff, current, branchesRead) {
        val key = stateKey ?: return@LaunchedEffect
        val diff = currentDiff ?: return@LaunchedEffect
        if (!branchesRead || headIsCurrent) return@LaunchedEffect
        reviewed = model.branchReviewStore.update(key, legacyKey) { BranchReviewState.pruneReviewed(it, diff.files) }
    }

    fun setReviewed(rows: List<BranchDiffFile>, value: Boolean) {
        val key = stateKey ?: return
        reviewed = model.branchReviewStore.update(key, legacyKey) { BranchReviewState.setAllReviewed(it, rows, value) }
    }

    // Picking here is this tab's alone: Source Control's choice stays where the user put it.
    val chooseRepo: (GitRepo) -> Unit = { picked ->
        if (picked.path != repo?.path) {
            write(BRANCH_REVIEW_TITLE, mapOf("repo" to JsonPrimitive(picked.path), "base" to null, "head" to null))
        }
    }
    // Both ends go together, so the other one stops following the current branch.
    fun choosePair(newBase: String, newHead: String) {
        val changes = LinkedHashMap<String, JsonElement?>()
        if (newBase.isNotEmpty()) changes["base"] = JsonPrimitive(newBase)
        if (newHead.isNotEmpty()) changes["head"] = JsonPrimitive(newHead)
        val full = newBase.isNotEmpty() && newHead.isNotEmpty()
        write(if (full) BranchReviewState.title(newBase, newHead, relative) else null, changes)
    }

    if (noRepo) {
        GitNoRepo(onRescan = { scope.launch { model.loadGitRepos(projectName, force = true) } })
        return
    }
    if (needsPick) {
        GitRepoChoice(
            repos = discovery.repos,
            onSelect = chooseRepo,
        )
        return
    }

    val files = currentDiff?.files.orEmpty()
    val byPath = remember(files) { files.associateBy { it.path } }
    val doneCount = remember(reviewed, files) { BranchReviewState.reviewedCount(reviewed, files) }
    val tree = remember(files) {
        GitFileTree.buildTree(
            files.map { f ->
                val status = if (f.status == "T") "M" else f.status
                ChangedFile(
                    path = f.path,
                    oldPath = f.oldPath,
                    unstaged = ChangeSide(added = f.additions, removed = f.deletions, blocks = emptyList()),
                    conflict = false,
                    x = ".",
                    y = status,
                    untracked = false,
                )
            },
        )
    }
    val selected = selectedPath?.let { byPath[it] }

    fun goToNextUnreviewed() {
        val next = BranchReviewState.nextUnreviewed(reviewed, files, selectedPath)
        if (next != null) {
            selectedPath = next.path
            listOpen = false
        }
    }

    @Composable
    fun FileTreeContent(modifier: Modifier = Modifier) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
                .testTag("branch-review-tree"),
        ) {
            if (files.isEmpty() && !loading) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = if (error != null || (currentDiff == null && branchesError != null)) "—" else branchReviewEmptyText(head, base, currentDiff?.uncommitted == true),
                        style = PpmFont.sans(12, lineHeight = 16, color = tokens.text3.color).copy(textAlign = TextAlign.Center),
                    )
                }
            }
            for (node in tree) {
                BranchReviewTreeRow(
                    node = node,
                    depth = 0,
                    byPath = byPath,
                    reviewed = reviewed,
                    selectedPath = selectedPath,
                    collapsed = collapsed,
                    onToggleCollapse = { path ->
                        collapsed = if (path in collapsed) collapsed - path else collapsed + path
                    },
                    onSelect = { path ->
                        selectedPath = path
                        listOpen = false
                    },
                    onToggleReviewed = { file ->
                        setReviewed(listOf(file), !BranchReviewState.isReviewed(reviewed, file))
                    },
                )
            }
            val omitted = currentDiff?.omitted ?: 0
            if (omitted > 0) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = "$omitted more ${if (omitted == 1) "file" else "files"} not listed.",
                        style = PpmFont.sans(12, lineHeight = 16, color = tokens.text3.color),
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.bgSolid.color)
            .testTag("branch-review-tab"),
    ) {
        if (repo != null && discovery != null && (discovery.repos.size > 1 || !discovery.rootIsRepo)) {
            GitRepoBar(
                repo = repo,
                repos = discovery.repos,
                onSelect = chooseRepo,
            )
        }

        @Composable
        fun BranchPair(modifier: Modifier, baseModifier: Modifier, headModifier: Modifier) {
            Row(
                modifier = modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BranchSelectButton(
                    value = base,
                    branches = branches,
                    label = "Base branch",
                    testTag = "branch-review-base",
                    onChange = { choosePair(it, head) },
                    modifier = baseModifier,
                )
                PpmIcon(ProductIcon.ArrowRight, size = 14.dp, tint = tokens.text3.color)
                BranchSelectButton(
                    value = head,
                    branches = branches,
                    label = "Branch to review",
                    testTag = "branch-review-head",
                    onChange = { choosePair(base, it) },
                    modifier = headModifier,
                )
            }
        }

        @Composable
        fun HeaderIcon(tag: String, icon: ProductIcon, label: String, enabled: Boolean = true, onClick: () -> Unit) {
            Box(
                modifier = Modifier
                    .size(if (mobile) 36.dp else 28.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .alpha(if (enabled) 1f else 0.4f)
                    .clickable(enabled = enabled, onClickLabel = label, onClick = onClick)
                    .semantics { contentDescription = label }
                    .testTag(tag),
                contentAlignment = Alignment.Center,
            ) {
                PpmIcon(icon, size = 14.dp, tint = tokens.text2.color)
            }
        }

        @Composable
        fun Progress() {
            BasicText(
                text = "$doneCount/${files.size} reviewed",
                style = PpmFont.mono(11, lineHeight = 14, color = tokens.text2.color),
                modifier = Modifier.testTag("branch-review-progress"),
            )
            val allDone = doneCount == files.size && files.isNotEmpty()
            HeaderIcon("branch-review-toggle-all", ProductIcon.ListChecks, "Mark all files", files.isNotEmpty()) {
                setReviewed(files, !allDone)
            }
            HeaderIcon("branch-review-reload", if (loading) ProductIcon.Loader2 else ProductIcon.RefreshCw, "Reload") {
                restart++
                if (discovery == null) scope.launch { model.loadGitRepos(projectName, force = true) }
            }
        }

        @Composable
        fun NewComparison() {
            HeaderIcon("branch-review-new", ProductIcon.Plus, "New comparison", repo != null) {
                val copy = branchReviewMetadata(projectName, repo?.path?.takeIf { container }, base, head, wantsUncommitted)
                val full = base.isNotEmpty() && head.isNotEmpty()
                model.openBranchReviewCopy(tab, if (full) BranchReviewState.title(base, head, relative) else BRANCH_REVIEW_TITLE, copy)
            }
        }

        // Top branch selector bar. Narrow (a phone, a split panel), the pair takes a line of its own.
        BoxWithConstraints(Modifier.fillMaxWidth().edge(Edge.Bottom, tokens.border.color)) {
            val narrow = maxWidth < NARROW_HEADER
            val baseMax = maxWidth * 0.4f
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (narrow) {
                        // The head is usually the long name: it takes whatever the base leaves.
                        BranchPair(Modifier.weight(1f), Modifier.widthIn(max = baseMax), Modifier.weight(1f, fill = false))
                        NewComparison()
                    } else {
                        BranchPair(Modifier, Modifier.widthIn(max = 170.dp), Modifier.widthIn(max = 170.dp))
                        Spacer(Modifier.weight(1f))
                        Progress()
                        NewComparison()
                    }
                }
                val boxShown = headIsCurrent && answersUncommitted
                if (narrow || boxShown) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            if (boxShown) {
                                UncommittedCheckbox(wantsUncommitted) { on ->
                                    write(null, mapOf("uncommitted" to if (on) JsonPrimitive(true) else null))
                                }
                                if (wantsUncommitted && currentDiff?.uncommitted == false) {
                                    BasicText(
                                        text = "Uncommitted changes are not available for this folder.",
                                        style = PpmFont.sans(11, lineHeight = 14, color = tokens.text3.color),
                                        modifier = Modifier.testTag("branch-review-uncommitted-note"),
                                    )
                                }
                            }
                        }
                        if (narrow) Progress()
                    }
                }
            }
        }

        (error ?: branchesError)?.let { err ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.error.opacity(0.1).color)
                    .edge(Edge.Bottom, tokens.error.opacity(0.3).color)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("branch-review-error"),
            ) {
                BasicText(err, style = PpmFont.sans(12, lineHeight = 16, color = tokens.error.color))
            }
        }

        // Main area
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (!mobile) {
                Column(
                    modifier = Modifier
                        .width(288.dp)
                        .fillMaxHeight()
                        .edge(Edge.End, tokens.border.color),
                ) {
                    FileTreeContent(modifier = Modifier.weight(1f))
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (selected != null && currentDiff != null) {
                    val projFile = remember(selected.path, repo) {
                        GitRepoScope.projectRelativePath(selected.path, repo)
                    }
                    // The answer, not the checkbox, says which the new side is.
                    val working = currentDiff.uncommitted == true
                    key(selected.path, currentDiff.mergeBase, if (working) "" else currentDiff.headCommit, working) {
                        GitDiffViewer(
                            model = model,
                            projectName = projectName,
                            filePath = projFile,
                            ref1 = currentDiff.mergeBase,
                            ref2 = if (working) null else currentDiff.headCommit,
                            modifier = Modifier.fillMaxSize(),
                            workingTreeRevision = if (working) selected.blob else null,
                        )
                    }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (loading) {
                            PpmIcon(ProductIcon.Loader2, size = 18.dp, tint = tokens.text3.color)
                        } else {
                            BasicText(
                                text = "Nothing to review.",
                                style = PpmFont.sans(12, lineHeight = 16, color = tokens.text3.color),
                            )
                        }
                    }
                }
            }
        }

        // Bottom bar
        if (mobile) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .edge(Edge.Top, tokens.border.color)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val btnShape = RoundedCornerShape(6.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(btnShape)
                        .background(tokens.panel2.color)
                        .cssBorder(tokens.border.color, btnShape)
                        .clickable { listOpen = true }
                        .padding(horizontal = 12.dp)
                        .testTag("branch-review-files-btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    PpmIcon(ProductIcon.FileText, size = 15.dp, tint = tokens.text.color)
                    BasicText(
                        text = "${files.size} files",
                        style = PpmFont.sans(12, FontWeight.Medium, lineHeight = 16, color = tokens.text.color),
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(btnShape)
                        .background(tokens.panel2.color)
                        .cssBorder(tokens.border.color, btnShape)
                        .clickable { goToNextUnreviewed() }
                        .padding(horizontal = 12.dp)
                        .testTag("branch-review-next"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    BasicText(
                        text = "Next unreviewed",
                        style = PpmFont.sans(12, FontWeight.Medium, lineHeight = 16, color = tokens.text.color),
                    )
                }
            }
        } else if (selected != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .edge(Edge.Top, tokens.border.color)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TruncatedText(
                    text = selected.path,
                    style = PpmFont.mono(11, lineHeight = 15, color = tokens.text2.color),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { goToNextUnreviewed() }
                        .padding(horizontal = 8.dp)
                        .testTag("branch-review-next"),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = "Next unreviewed",
                        style = PpmFont.sans(12, FontWeight.Medium, lineHeight = 16, color = tokens.text2.color),
                    )
                }
            }
        }
    }

    if (mobile && listOpen) {
        Dialog(onDismissRequest = { listOpen = false }) {
            val sheetShape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .clip(sheetShape)
                    .background(tokens.bgSolid.color)
                    .cssBorder(tokens.border.color, sheetShape)
                    .testTag("branch-review-files-sheet"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .edge(Edge.Bottom, tokens.border.color)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = "Changed files (${files.size})",
                        style = PpmFont.sans(13, FontWeight.SemiBold, lineHeight = 18, color = tokens.text.color),
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { listOpen = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        PpmIcon(ProductIcon.X, size = 14.dp, tint = tokens.text2.color)
                    }
                }
                FileTreeContent(modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
}

/** What one `branch-diff` read asked for; [uncommitted] null sends no param at all. */
private data class DiffRequest(val repoPath: String, val base: String, val head: String, val uncommitted: Boolean?)

private const val EDIT_RELOAD_DELAY_MS = 500L

/** Under this a header line cannot hold the pair and the progress without cutting the branch names to nothing. */
private val NARROW_HEADER = 560.dp

@Composable
private fun UncommittedCheckbox(checked: Boolean, onChange: (Boolean) -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Row(
        modifier = Modifier
            .heightIn(min = if (mobile) 44.dp else 28.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .testTag("branch-review-uncommitted"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val shape = RoundedCornerShape(4.dp)
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(shape)
                .background(if (checked) tokens.accent.color else Color.Transparent)
                .cssBorder(if (checked) tokens.accent.color else tokens.border.color, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) PpmIcon(ProductIcon.Check, size = 11.dp, tint = tokens.accentFg.color)
        }
        BasicText(
            text = "Include uncommitted changes",
            style = PpmFont.sans(12, lineHeight = 16, color = tokens.text2.color),
        )
    }
}

@Composable
internal fun BranchReviewTreeRow(
    node: GitTreeNode,
    depth: Int,
    byPath: Map<String, BranchDiffFile>,
    reviewed: Map<String, String>,
    selectedPath: String?,
    collapsed: Set<String>,
    onToggleCollapse: (String) -> Unit,
    onSelect: (String) -> Unit,
    onToggleReviewed: (BranchDiffFile) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val file = if (node.file != null) byPath[node.path] else null
    val indent = (depth * 14).dp

    if (file == null) {
        val isCollapsed = node.path in collapsed
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (mobile) 44.dp else 26.dp)
                .clickable { onToggleCollapse(node.path) }
                .padding(start = indent + 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                .testTag("branch-review-folder-${node.path}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PpmIcon(
                if (isCollapsed) ProductIcon.ChevronRight else ProductIcon.ChevronDown,
                size = 12.dp,
                tint = tokens.text2.color,
            )
            TruncatedText(
                text = node.name,
                style = PpmFont.sans(12, lineHeight = 16, color = tokens.text2.color),
                modifier = Modifier.weight(1f),
            )
        }
        if (!isCollapsed) {
            for (child in node.children) {
                BranchReviewTreeRow(
                    node = child,
                    depth = depth + 1,
                    byPath = byPath,
                    reviewed = reviewed,
                    selectedPath = selectedPath,
                    collapsed = collapsed,
                    onToggleCollapse = onToggleCollapse,
                    onSelect = onSelect,
                    onToggleReviewed = onToggleReviewed,
                )
            }
        }
        return
    }

    val done = BranchReviewState.isReviewed(reviewed, file)
    val isSelected = selectedPath == file.path
    val statusColor = when (file.status) {
        "M" -> tokens.warning.color
        "A" -> tokens.success.color
        "D" -> tokens.error.color
        "R" -> tokens.accent.color
        "C" -> tokens.accent2.color
        else -> tokens.text3.color
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (mobile) 44.dp else 28.dp)
            .background(if (isSelected) tokens.accent.opacity(0.1).color else Color.Transparent)
            .then(
                if (isSelected) {
                    Modifier.cssBorder(tokens.accent.color, width = 2.dp, sides = CssSides.Start)
                } else {
                    Modifier
                },
            )
            .clickable { onSelect(file.path) }
            .padding(start = indent + 6.dp, end = 8.dp)
            .testTag("branch-review-file-${file.path}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 44dp touch target on mobile, 20dp on tablet; 16dp visual box
        val hitSize = if (mobile) 44.dp else 20.dp
        Box(
            modifier = Modifier
                .size(hitSize)
                .clickable(role = Role.Checkbox) { onToggleReviewed(file) }
                .testTag("branch-review-check-${file.path}"),
            contentAlignment = Alignment.Center,
        ) {
            val cbShape = RoundedCornerShape(4.dp)
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(cbShape)
                    .background(if (done) tokens.accent.color else Color.Transparent)
                    .cssBorder(if (done) tokens.accent.color else tokens.border.color, cbShape),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    PpmIcon(ProductIcon.Check, size = 11.dp, tint = tokens.accentFg.color)
                }
            }
        }

        FileIcon(node.name, size = 14.dp)
        TruncatedText(
            text = node.name,
            style = PpmFont.sans(12, lineHeight = 16, color = tokens.text.color),
            modifier = Modifier.weight(1f),
        )
        BasicText(
            text = file.status,
            style = PpmFont.mono(11, FontWeight.Medium, lineHeight = 14, color = statusColor),
        )
        if (file.binary) {
            BasicText(
                text = "bin",
                style = PpmFont.sans(11, lineHeight = 14, color = tokens.text3.color).copy(fontStyle = FontStyle.Italic),
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(
                    text = "+${file.additions}",
                    style = PpmFont.mono(10, lineHeight = 13, color = tokens.success.color),
                )
                BasicText(
                    text = "-${file.deletions}",
                    style = PpmFont.mono(10, lineHeight = 13, color = tokens.error.color),
                )
            }
        }
    }
}

@Composable
internal fun BranchSelectButton(
    value: String,
    branches: List<GitBranch>,
    label: String,
    testTag: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val items = remember(branches) { BranchReviewState.branchItems(branches) }

    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(shape)
            .background(tokens.panel2.color)
            .cssBorder(tokens.border.color, shape)
            .clickable {
                query = ""
                open = true
            }
            .padding(horizontal = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(ProductIcon.GitBranch, size = 13.dp, tint = tokens.text2.color)
        TruncatedText(
            text = value.ifEmpty { "Select a branch" },
            style = PpmFont.sans(
                12,
                FontWeight.Medium,
                lineHeight = 16,
                color = if (value.isEmpty()) tokens.text3.color else tokens.text.color,
            ),
            modifier = Modifier.weight(1f, fill = false),
        )
        PpmIcon(ProductIcon.ChevronDown, size = 12.dp, tint = tokens.text3.color)
    }

    if (open) {
        val filtered = remember(items, query) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) items else items.filter { it.label.lowercase().contains(q) }
        }
        val grouped = remember(filtered) { filtered.groupBy { it.group } }

        Dialog(onDismissRequest = { open = false }) {
            val dlgShape = RoundedCornerShape(10.dp)
            Column(
                modifier = Modifier
                    .width(320.dp)
                    .heightIn(max = 420.dp)
                    .clip(dlgShape)
                    .background(tokens.bgSolid.color)
                    .cssBorder(tokens.border.color, dlgShape)
                    .testTag("$testTag-dialog"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .edge(Edge.Bottom, tokens.border.color)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PpmIcon(ProductIcon.Search, size = 14.dp, tint = tokens.text3.color)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = PpmFont.sans(12, lineHeight = 16, color = tokens.text.color),
                        cursorBrush = SolidColor(tokens.accent.color),
                        modifier = Modifier.weight(1f).testTag("$testTag-search"),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                BasicText("Search branches ($label)", style = PpmFont.sans(12, lineHeight = 16, color = tokens.text3.color))
                            }
                            inner()
                        },
                    )
                }

                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("No matching branches", style = PpmFont.sans(12, lineHeight = 16, color = tokens.text3.color))
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f, fill = false).padding(vertical = 4.dp)) {
                        grouped.forEach { (groupName, groupItems) ->
                            item(key = "hdr:$groupName") {
                                BasicText(
                                    text = groupName.uppercase(),
                                    style = PpmFont.sans(10, FontWeight.SemiBold, lineHeight = 14, color = tokens.text3.color),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                            }
                            items(groupItems, key = { "${it.group}:${it.value}" }) { item ->
                                val selected = item.value == value
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (selected) tokens.accent.opacity(0.12).color else Color.Transparent)
                                        .clickable {
                                            onChange(item.value)
                                            open = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                        .testTag("$testTag-item-${item.value}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PpmIcon(
                                        if (item.remote) ProductIcon.Cloud else ProductIcon.GitBranch,
                                        size = 13.dp,
                                        tint = if (selected) tokens.accent.color else tokens.text2.color,
                                    )
                                    TruncatedText(
                                        text = item.label,
                                        style = PpmFont.sans(
                                            12,
                                            if (selected) FontWeight.Medium else FontWeight.Normal,
                                            lineHeight = 16,
                                            color = tokens.text.color,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (item.hint != null) {
                                        BasicText(
                                            text = item.hint!!,
                                            style = PpmFont.mono(10, lineHeight = 14, color = tokens.text3.color),
                                        )
                                    }
                                    if (selected) {
                                        PpmIcon(ProductIcon.Check, size = 13.dp, tint = tokens.accent.color)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The empty review's line (`branch-review-tab.tsx`): the head has no commits since it branched from
 * the base, which is not the same as the two trees being identical. [uncommitted] says whether the
 * working tree was part of what came back empty.
 */
internal fun branchReviewEmptyText(head: String, base: String, uncommitted: Boolean = false): String =
    if (uncommitted) {
        "$head has no changes since it branched from $base, including uncommitted ones."
    } else {
        head.ifEmpty { "This branch" } + " has no changes since it branched from " + base.ifEmpty { "the base" } +
            ". Uncommitted changes are not part of a branch review."
    }
