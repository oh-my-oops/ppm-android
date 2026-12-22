package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One repository under a project. [relative] is `.` when it is the project folder itself. */
data class GitRepo(val path: String, val name: String, val relative: String)

/** The repositories under a project (`GET /git/repos`): a project folder is often a container of checkouts. */
data class GitRepos(val rootIsRepo: Boolean, val repos: List<GitRepo>, val root: String = "") {
    /**
     * The repository to run git in without asking (`resolveRepo`): the project itself, or the only
     * one under it. Null when there is none, or several to choose from.
     */
    val resolved: GitRepo? get() = if (rootIsRepo) repos.firstOrNull() else repos.singleOrNull()
}

/** One file entry from `GET /git/status`. */
data class GitFileChange(
    val path: String,
    val status: String,
    val oldPath: String? = null,
)

/**
 * What `GET /git/status` returns: the branch and how far it is from its upstream, plus the
 * staged, unstaged, and untracked paths used by the sidebar badge and Explorer decorations.
 */
data class GitBranchStatus(
    val branch: String?,
    val ahead: Int,
    val behind: Int,
    val tracking: String?,
    val staged: List<GitFileChange> = emptyList(),
    val unstaged: List<GitFileChange> = emptyList(),
    val untracked: List<String> = emptyList(),
)

/** One hunk summary (`ChangeBlock`) in `GET /git/changes`. */
data class ChangeBlock(
    val id: String,
    val index: Int,
    val oldStart: Int,
    val oldLines: Int,
    val newStart: Int,
    val newLines: Int,
    val added: Int,
    val removed: Int,
) {
    companion object {
        fun from(json: JsonElement?): ChangeBlock? {
            val obj = json.obj ?: return null
            val id = obj["id"].string ?: return null
            val index = obj["index"].int ?: return null
            val oldStart = obj["oldStart"].int ?: return null
            val oldLines = obj["oldLines"].int ?: return null
            val newStart = obj["newStart"].int ?: return null
            val newLines = obj["newLines"].int ?: return null
            val added = obj["added"].int ?: return null
            val removed = obj["removed"].int ?: return null
            return ChangeBlock(
                id = id,
                index = index,
                oldStart = oldStart,
                oldLines = oldLines,
                newStart = newStart,
                newLines = newLines,
                added = added,
                removed = removed,
            )
        }
    }
}

/** One side of a changed file (`staged` or `unstaged`) in `GET /git/changes`. */
data class ChangeSide(
    val added: Int,
    val removed: Int,
    val blocks: List<String>,
    val whole: String? = null,
    val changeBlocks: List<ChangeBlock> = emptyList(),
) {
    companion object {
        fun from(json: JsonElement?): ChangeSide? {
            val obj = json.obj ?: return null
            val added = obj["added"].int ?: return null
            val removed = obj["removed"].int ?: return null
            val parsedBlocks = obj["blocks"].array.orEmpty().mapNotNull(ChangeBlock::from)
            return ChangeSide(
                added = added,
                removed = removed,
                blocks = parsedBlocks.map { it.id },
                whole = obj["whole"].string,
                changeBlocks = parsedBlocks,
            )
        }
    }
}

/** One changed file in `GET /git/changes`. */
data class ChangedFile(
    val path: String,
    val oldPath: String? = null,
    val staged: ChangeSide? = null,
    val unstaged: ChangeSide? = null,
    val conflict: Boolean,
    val x: String,
    val y: String,
    val untracked: Boolean,
) {
    companion object {
        fun from(json: JsonElement?): ChangedFile? {
            val obj = json.obj ?: return null
            val path = obj["path"].string ?: return null
            val conflict = obj["conflict"].bool ?: return null
            val x = obj["x"].string ?: return null
            val y = obj["y"].string ?: return null
            val untracked = obj["untracked"].bool ?: return null
            return ChangedFile(
                path = path,
                oldPath = obj["oldPath"].string,
                staged = ChangeSide.from(obj["staged"]),
                unstaged = ChangeSide.from(obj["unstaged"]),
                conflict = conflict,
                x = x,
                y = y,
                untracked = untracked,
            )
        }
    }
}

/** One line in a [ChangeHunk] (`" "` context, `"+"` addition, `"-"` deletion). */
data class ChangeLine(
    val kind: String,
    val text: String,
    val noNewline: Boolean = false,
) {
    companion object {
        fun from(json: JsonElement?): ChangeLine? {
            val obj = json.obj ?: return null
            val kind = obj["kind"].string ?: obj["type"].string ?: return null
            return ChangeLine(
                kind = kind,
                text = obj["text"].string ?: obj["content"].string ?: "",
                noNewline = obj["noNewline"].bool ?: false,
            )
        }
    }
}

/** One hunk with lines in `GET /git/changes/file`. */
data class ChangeHunk(
    val id: String,
    val index: Int = 0,
    val oldStart: Int = 1,
    val oldLines: Int = 0,
    val newStart: Int = 1,
    val newLines: Int = 0,
    val added: Int = 0,
    val removed: Int = 0,
    val heading: String = "",
    val lines: List<ChangeLine> = emptyList(),
) {
    fun toChangeBlock(): ChangeBlock = ChangeBlock(
        id = id,
        index = index,
        oldStart = oldStart,
        oldLines = oldLines,
        newStart = newStart,
        newLines = newLines,
        added = added,
        removed = removed,
    )

    companion object {
        fun from(json: JsonElement?, fallbackIndex: Int = 0): ChangeHunk? {
            val obj = json.obj ?: return null
            val id = obj["id"].string ?: return null
            return ChangeHunk(
                id = id,
                index = obj["index"].int ?: fallbackIndex,
                oldStart = obj["oldStart"].int ?: 1,
                oldLines = obj["oldLines"].int ?: 0,
                newStart = obj["newStart"].int ?: 1,
                newLines = obj["newLines"].int ?: 0,
                added = obj["added"].int ?: 0,
                removed = obj["removed"].int ?: 0,
                heading = obj["heading"].string ?: "",
                lines = obj["lines"].array.orEmpty().mapNotNull(ChangeLine::from),
            )
        }
    }
}

/** One side with hunks and lines in `GET /git/changes/file`. */
data class ChangeSideDetail(
    val hunks: List<ChangeHunk> = emptyList(),
    val whole: String? = null,
    val added: Int = 0,
    val removed: Int = 0,
) {
    companion object {
        fun from(json: JsonElement?): ChangeSideDetail? {
            val obj = json.obj ?: return null
            return ChangeSideDetail(
                hunks = obj["hunks"].array.orEmpty().mapIndexedNotNull { idx, el -> ChangeHunk.from(el, idx) },
                whole = obj["whole"].string,
                added = obj["added"].int ?: 0,
                removed = obj["removed"].int ?: 0,
            )
        }
    }
}

/** Full file detail for the Review changes tab (`GET /git/changes/file`). */
data class FileChangeDetail(
    val path: String,
    val oldPath: String? = null,
    val x: String = ".",
    val y: String = ".",
    val untracked: Boolean = false,
    val conflict: Boolean = false,
    val staged: ChangeSideDetail? = null,
    val unstaged: ChangeSideDetail? = null,
) {
    companion object {
        fun from(json: JsonElement?): FileChangeDetail = FileChangeDetail(
            path = json["path"].string ?: "",
            oldPath = json["oldPath"].string,
            x = json["x"].string ?: ".",
            y = json["y"].string ?: ".",
            untracked = json["untracked"].bool ?: false,
            conflict = json["conflict"].bool ?: false,
            staged = ChangeSideDetail.from(json["staged"]),
            unstaged = ChangeSideDetail.from(json["unstaged"]),
        )
    }
}

/** Branch metadata in `GET /git/changes`. */
data class GitBranchState(
    val head: String?,
    val oid: String?,
    val upstream: String?,
    val upstreamGone: Boolean,
    val ahead: Int,
    val behind: Int,
    val hasRemote: Boolean = true,
) {
    companion object {
        fun from(json: JsonElement?): GitBranchState = GitBranchState(
            head = json["head"].string,
            oid = json["oid"].string,
            upstream = json["upstream"].string,
            upstreamGone = json["upstreamGone"].bool ?: false,
            ahead = json["ahead"].int ?: 0,
            behind = json["behind"].int ?: 0,
            hasRemote = json["hasRemote"].bool ?: true,
        )
    }
}

/** In-progress git operation (`merge`, `rebase`, `cherry-pick`, `revert`, `am`). */
data class GitOperation(
    val kind: String,
    val head: String? = null,
    val name: String? = null,
    val step: Int? = null,
    val total: Int? = null,
) {
    companion object {
        fun from(json: JsonElement?): GitOperation? {
            val obj = json.obj ?: return null
            val kind = obj["kind"].string ?: return null
            return GitOperation(
                kind = kind,
                head = obj["head"].string,
                name = obj["name"].string,
                step = obj["step"].int,
                total = obj["total"].int,
            )
        }
    }
}

/** The most recent commit in `GET /git/changes`. */
data class LastCommit(
    val hash: String,
    val shortHash: String,
    val subject: String,
    val date: String,
    val hasParent: Boolean,
    val pushed: Boolean,
) {
    companion object {
        fun from(json: JsonElement?): LastCommit? {
            val obj = json.obj ?: return null
            val hash = obj["hash"].string ?: return null
            return LastCommit(
                hash = hash,
                shortHash = obj["shortHash"].string ?: hash.take(7),
                subject = obj["subject"].string ?: "",
                date = obj["date"].string ?: "",
                hasParent = obj["hasParent"].bool ?: false,
                pushed = obj["pushed"].bool ?: false,
            )
        }
    }
}

/** Full Source Control payload (`GET /git/changes`). */
data class GitChanges(
    val branch: GitBranchState,
    val operation: GitOperation?,
    val lastCommit: LastCommit?,
    val files: List<ChangedFile>,
    val truncated: Boolean,
    val stashes: Int,
) {
    companion object {
        fun from(json: JsonElement?): GitChanges = GitChanges(
            branch = GitBranchState.from(json["branch"]),
            operation = GitOperation.from(json["operation"]),
            lastCommit = LastCommit.from(json["lastCommit"]),
            files = json["files"].array.orEmpty().mapNotNull(ChangedFile::from),
            truncated = json["truncated"].bool ?: false,
            stashes = json["stashes"].int ?: 0,
        )
    }
}

/** Result of `POST /git/discard`. */
data class DiscardRecord(
    val id: String,
    val createdAt: Long,
    val files: List<String>,
    val skipped: List<String>,
) {
    companion object {
        fun from(json: JsonElement?): DiscardRecord? {
            val root = json?.obj ?: return null
            val target = if ("undo" in root) root["undo"].obj ?: return null else root
            val id = target["id"].string?.takeIf { it.isNotEmpty() } ?: return null
            return DiscardRecord(
                id = id,
                createdAt = target["createdAt"].long ?: 0L,
                files = (target["paths"].array ?: target["files"].array).orEmpty().mapNotNull { it.string },
                skipped = (target["skipped"].array ?: root["skipped"].array).orEmpty().mapNotNull { it.string },
            )
        }
    }
}

/** One line in a [DiffHunk] (`" "` context, `"+"` addition, `"-"` deletion). */
data class DiffLine(
    val type: String,
    val content: String,
    val oldNumber: Int? = null,
    val newNumber: Int? = null,
) {
    companion object {
        fun from(json: JsonElement?, fallbackOld: Int? = null, fallbackNew: Int? = null): DiffLine? {
            val obj = json.obj ?: return null
            val type = obj["type"].string ?: obj["kind"].string ?: return null
            return DiffLine(
                type = type,
                content = obj["content"].string ?: obj["text"].string ?: "",
                oldNumber = obj["oldNumber"].int ?: fallbackOld,
                newNumber = obj["newNumber"].int ?: fallbackNew,
            )
        }
    }
}

/** One hunk in `GET /git/hunks`. */
data class DiffHunk(
    val index: Int,
    val header: String,
    val oldStart: Int,
    val oldLines: Int,
    val newStart: Int,
    val newLines: Int,
    val lines: List<DiffLine>,
    val id: String,
) {
    companion object {
        fun from(json: JsonElement?, fallbackIndex: Int = 0): DiffHunk? {
            val obj = json.obj ?: return null
            val id = obj["id"].string ?: return null
            val oldStart = obj["oldStart"].int ?: 0
            val oldLines = obj["oldLines"].int ?: 0
            val newStart = obj["newStart"].int ?: 0
            val newLines = obj["newLines"].int ?: 0
            val heading = obj["heading"].string ?: ""
            val header = obj["header"].string
                ?: "@@ -$oldStart,$oldLines +$newStart,$newLines @@${if (heading.isNotEmpty()) " $heading" else ""}"
            var oldCur = oldStart
            var newCur = newStart
            val parsedLines = obj["lines"].array.orEmpty().mapNotNull { lineEl ->
                val kind = lineEl.obj?.get("type")?.string ?: lineEl.obj?.get("kind")?.string
                val (oNum, nNum) = when (kind) {
                    "-" -> oldCur++ to null
                    "+" -> null to newCur++
                    " " -> oldCur++ to newCur++
                    else -> null to null
                }
                DiffLine.from(lineEl, oNum, nNum)
            }
            return DiffHunk(
                index = obj["index"].int ?: fallbackIndex,
                header = header,
                oldStart = oldStart,
                oldLines = oldLines,
                newStart = newStart,
                newLines = newLines,
                lines = parsedLines,
                id = id,
            )
        }
    }
}

/** Result of `GET /git/hunks`. */
data class FileHunks(
    val path: String,
    val binary: Boolean,
    val hunks: List<DiffHunk>,
) {
    companion object {
        fun from(json: JsonElement?): FileHunks = FileHunks(
            path = json["path"].string ?: json["filePath"].string ?: "",
            binary = json["binary"].bool ?: false,
            hunks = json["hunks"].array.orEmpty().mapIndexedNotNull { idx, el -> DiffHunk.from(el, idx) },
        )
    }
}

/** Request item for `POST /git/{stage,unstage,discard}-hunks`. */
data class HunkSelectionItem(
    val hunk: Int,
    val id: String,
    val lines: List<Int>? = null,
) {
    fun toJson() = buildJsonObject {
        put("hunk", hunk)
        put("id", id)
        if (lines != null) put("lines", JsonArray(lines.map(::JsonPrimitive)))
    }
}

/** Shared commit message draft (`GET / PUT /git/commit-draft`). */
data class CommitDraft(
    val message: String,
    val updatedAt: String? = null,
) {
    companion object {
        fun from(json: JsonElement?): CommitDraft = CommitDraft(
            message = json["message"].string ?: "",
            updatedAt = json["updatedAt"].string,
        )
    }
}

/** Result of `POST /git/commit`. */
data class GitCommitResult(val hash: String)

/** Result of `POST /git/pull`. */
data class GitPullResult(
    val files: List<String>,
    val insertions: Int,
    val deletions: Int,
) {
    companion object {
        fun from(json: JsonElement?): GitPullResult = GitPullResult(
            files = json["files"].array.orEmpty().mapNotNull { it.string },
            insertions = json["insertions"].int ?: 0,
            deletions = json["deletions"].int ?: 0,
        )
    }
}

/** Ref entry in `GET /git/refs` (`branch`, `remote`, or `tag`). */
data class GitRef(
    val name: String,
    val kind: String,
    val hash: String,
    val shortHash: String,
    val subject: String,
    val author: String,
    val date: String,
    val current: Boolean = false,
    val upstream: String? = null,
    val upstreamGone: Boolean = false,
    val ahead: Int = 0,
    val behind: Int = 0,
) {
    companion object {
        fun from(json: JsonElement?): GitRef? {
            val obj = json.obj ?: return null
            val name = obj["name"].string ?: return null
            val kind = obj["kind"].string ?: obj["type"].string ?: return null
            val hash = obj["hash"].string ?: ""
            return GitRef(
                name = name,
                kind = kind,
                hash = hash,
                shortHash = obj["shortHash"].string ?: hash.take(7),
                subject = obj["subject"].string ?: "",
                author = obj["author"].string ?: "",
                date = obj["date"].string ?: "",
                current = obj["current"].bool ?: false,
                upstream = obj["upstream"].string,
                upstreamGone = obj["upstreamGone"].bool ?: obj["gone"].bool ?: false,
                ahead = obj["ahead"].int ?: 0,
                behind = obj["behind"].int ?: 0,
            )
        }
    }
}

/** Branch entry in `GET /git/branches` and `GET /git/graph`. */
data class GitBranch(
    val name: String,
    val current: Boolean,
    val commit: String,
    val tracking: String? = null,
    val ahead: Int? = null,
    val behind: Int? = null,
    val remote: Boolean = false,
    val remotes: List<String> = emptyList(),
) {
    companion object {
        fun from(json: JsonElement?): GitBranch? {
            val obj = json.obj ?: return null
            val name = obj["name"].string ?: return null
            return GitBranch(
                name = name,
                current = obj["current"].bool ?: false,
                commit = obj["commit"].string ?: obj["commitHash"].string ?: "",
                tracking = obj["tracking"].string,
                ahead = obj["ahead"].int,
                behind = obj["behind"].int,
                remote = obj["remote"].bool ?: false,
                remotes = obj["remotes"].array.orEmpty().mapNotNull { it.string },
            )
        }
    }
}

/** One changed file in `GET /git/branch-diff`. */
data class BranchDiffFile(
    val path: String,
    val oldPath: String? = null,
    val status: String,
    val additions: Int,
    val deletions: Int,
    val binary: Boolean,
    val blob: String,
) {
    companion object {
        fun from(json: JsonElement?): BranchDiffFile? {
            val obj = json.obj ?: return null
            val path = obj["path"].string ?: return null
            return BranchDiffFile(
                path = path,
                oldPath = obj["oldPath"].string,
                status = obj["status"].string ?: "M",
                additions = obj["additions"].int ?: 0,
                deletions = obj["deletions"].int ?: 0,
                binary = obj["binary"].bool ?: false,
                blob = obj["blob"].string ?: "",
            )
        }
    }
}

/** Result of `GET /git/branch-diff`. */
data class BranchDiff(
    val base: String,
    val head: String,
    val mode: String,
    val mergeBase: String,
    val headCommit: String,
    val omitted: Int,
    val files: List<BranchDiffFile>,
    /** Whether [files] compare with the working tree. Null: the server did not say (no `uncommitted` asked, or an older server). */
    val uncommitted: Boolean? = null,
) {
    companion object {
        fun from(json: JsonElement?): BranchDiff = BranchDiff(
            base = json["base"].string ?: "",
            head = json["head"].string ?: "",
            mode = json["mode"].string ?: "three-dot",
            mergeBase = json["mergeBase"].string ?: "",
            headCommit = json["headCommit"].string ?: "",
            omitted = json["omitted"].int ?: 0,
            files = json["files"].array.orEmpty().mapNotNull(BranchDiffFile::from),
            uncommitted = json["uncommitted"].bool,
        )
    }
}

/** Commit entry in `GET /git/graph`. */
data class GitCommit(
    val hash: String,
    val abbreviatedHash: String,
    val subject: String,
    val body: String = "",
    val authorName: String,
    val authorEmail: String = "",
    val authorDate: String,
    val parents: List<String> = emptyList(),
    val refs: List<String> = emptyList(),
) {
    companion object {
        fun from(json: JsonElement?): GitCommit? {
            val obj = json.obj ?: return null
            val hash = obj["hash"].string ?: return null
            return GitCommit(
                hash = hash,
                abbreviatedHash = obj["abbreviatedHash"].string ?: hash.take(7),
                subject = obj["subject"].string ?: "",
                body = obj["body"].string ?: "",
                authorName = obj["authorName"].string ?: "",
                authorEmail = obj["authorEmail"].string ?: "",
                authorDate = obj["authorDate"].string ?: "",
                parents = obj["parents"].array.orEmpty().mapNotNull { it.string },
                refs = obj["refs"].array.orEmpty().mapNotNull { it.string },
            )
        }
    }
}

/** Result of `GET /git/graph`. */
data class GitGraphData(
    val commits: List<GitCommit>,
    val branches: List<GitBranch>,
    val head: String,
) {
    companion object {
        fun from(json: JsonElement?): GitGraphData = GitGraphData(
            commits = json["commits"].array.orEmpty().mapNotNull(GitCommit::from),
            branches = json["branches"].array.orEmpty().mapNotNull(GitBranch::from),
            head = json["head"].string ?: "",
        )
    }
}

/** Both sides of a single-file diff (`GET /git/file-full-diff`). */
data class FileFullDiff(
    val original: String,
    val modified: String,
    val binary: Boolean,
    val originalSize: Long?,
    val modifiedSize: Long?,
) {
    companion object {
        fun from(json: JsonElement?): FileFullDiff = FileFullDiff(
            original = json["original"].string ?: "",
            modified = json["modified"].string ?: "",
            binary = json["binary"].bool ?: false,
            originalSize = json["originalSize"].long,
            modifiedSize = json["modifiedSize"].long,
        )
    }
}

/** Stash entry in `GET /git/stashes` and `POST /git/stash`. */
data class StashEntry(
    val index: Int,
    val hash: String,
    val message: String,
    val date: String,
) {
    companion object {
        fun from(json: JsonElement?): StashEntry? {
            val root = json?.obj ?: return null
            val obj = if ("stash" in root) root["stash"].obj ?: return null else root
            val index = obj["index"].int ?: return null
            val hash = obj["hash"].string ?: return null
            return StashEntry(
                index = index,
                hash = hash,
                message = obj["message"].string ?: "stash@{$index}",
                date = obj["date"].string ?: "",
            )
        }
    }
}

/** Result of `POST /git/stash/{apply,pop,drop}`. */
data class StashApplyResult(val indexRestored: Boolean)

/** Worktree entry in `GET /git/worktrees` and `POST /git/worktree/add`. */
data class GitWorktree(
    val path: String,
    val head: String,
    val branch: String?,
    val isMain: Boolean,
    val isLocked: Boolean,
    val lockReason: String? = null,
    val prunable: Boolean,
) {
    companion object {
        fun from(json: JsonElement?): GitWorktree? {
            val obj = json.obj ?: return null
            val path = obj["path"].string ?: return null
            return GitWorktree(
                path = path,
                head = obj["head"].string ?: "",
                branch = obj["branch"].string?.takeIf { it.isNotEmpty() },
                isMain = obj["isMain"].bool ?: false,
                isLocked = obj["isLocked"].bool ?: obj["locked"].bool ?: false,
                lockReason = obj["lockReason"].string,
                prunable = obj["prunable"].bool ?: false,
            )
        }
    }
}

internal fun gitRepoScope(repo: GitRepo?): List<Pair<String, String>> =
    if (repo == null || repo.relative == ".") emptyList() else listOf("repo" to repo.path)

private fun gitFileChange(json: JsonElement): GitFileChange? {
    val path = json["path"].string ?: return null
    val status = json["status"].string ?: return null
    return GitFileChange(path, status, json["oldPath"].string)
}

suspend fun ApiClient.gitRepos(project: String): GitRepos {
    val data = call("GET", "/api/project/${ApiClient.escape(project)}/git/repos")
    return GitRepos(
        rootIsRepo = data["rootIsRepo"].bool ?: false,
        repos = data["repos"].array.orEmpty().mapNotNull { repo ->
            val path = repo["path"].string ?: return@mapNotNull null
            GitRepo(path, repo["name"].string ?: path, repo["relative"].string ?: ".")
        },
        root = data["root"].string ?: "",
    )
}

/** [repo] is scoped with `repo=` only when it is not the project folder, so an ordinary project's address stays as the web's. */
suspend fun ApiClient.gitStatus(project: String, repo: GitRepo?): GitBranchStatus {
    val data = call("GET", "/api/project/${ApiClient.escape(project)}/git/status", gitRepoScope(repo))
    return GitBranchStatus(
        branch = data["current"].string,
        ahead = data["ahead"].int ?: 0,
        behind = data["behind"].int ?: 0,
        tracking = data["tracking"].string,
        staged = data["staged"].array.orEmpty().mapNotNull(::gitFileChange),
        unstaged = data["unstaged"].array.orEmpty().mapNotNull(::gitFileChange),
        untracked = data["untracked"].array.orEmpty().mapNotNull { it.string },
    )
}

suspend fun ApiClient.gitChanges(project: String, repo: GitRepo? = null): GitChanges =
    GitChanges.from(call("GET", "/api/project/${ApiClient.escape(project)}/git/changes", gitRepoScope(repo)))

suspend fun ApiClient.gitCommitDraft(project: String, repo: GitRepo? = null): CommitDraft =
    CommitDraft.from(call("GET", "/api/project/${ApiClient.escape(project)}/git/commit-draft", gitRepoScope(repo)))

suspend fun ApiClient.putGitCommitDraft(
    project: String,
    message: String,
    clientId: String? = null,
    repo: GitRepo? = null,
): CommitDraft {
    val body = buildJsonObject {
        put("message", message)
        if (!clientId.isNullOrEmpty()) put("clientId", clientId)
    }
    return CommitDraft.from(call("PUT", "/api/project/${ApiClient.escape(project)}/git/commit-draft", gitRepoScope(repo), body))
}

/** Friendly reason shown when `POST /git/commit-message` answers HTTP 409 or nothing is staged (`design.md` Error Handling, Requirement 10.4). */
const val WRITE_WITH_AI_NOTHING_STAGED_MESSAGE: String = "Stage changes first"

/** Thrown when the connected PPM server predates `POST /git/commit-message` (HTTP 404). */
class CommitMessageUnsupported(
    override val message: String = "This server does not support Write with AI.",
    cause: Throwable? = null,
) : Exception(message, cause)

/** Thrown when `POST /git/commit-message` answers HTTP 409 because nothing is staged. */
class CommitMessageNothingStaged(
    override val message: String = WRITE_WITH_AI_NOTHING_STAGED_MESSAGE,
    val rawServerMessage: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Whether [this] failure indicates the server does not have `POST /git/commit-message` (HTTP 404). */
fun Throwable.isCommitMessageUnsupported(): Boolean = when (this) {
    is CommitMessageUnsupported -> true
    is PpmError.OutdatedServer -> true
    is PpmError.Server -> status == 404
    is PpmError.BadResponse -> reason.contains("404")
    else -> cause?.isCommitMessageUnsupported() == true
}

/**
 * The server's own words for an empty index. Its other 409 — a default provider that cannot draft
 * ("Gemini cannot draft a commit message. Make Claude or Codex the default provider in Settings.")
 * — is passed on as it is: it names what to change, which "Stage changes first" would not.
 */
private const val SERVER_NOTHING_STAGED = "Nothing is staged"

private fun PpmError.Server.meansNothingStaged(): Boolean =
    status == 409 && (serverMessage == SERVER_NOTHING_STAGED || serverMessage == WRITE_WITH_AI_NOTHING_STAGED_MESSAGE)

/** Whether [this] failure indicates nothing is staged (HTTP 409 "Nothing is staged"). */
fun Throwable.isCommitMessageNothingStaged(): Boolean = when (this) {
    is CommitMessageNothingStaged -> true
    is PpmError.Server -> meansNothingStaged()
    else -> cause?.isCommitMessageNothingStaged() == true
}

/** Structured result of `POST /git/commit-message` (`design.md` Section 2, Requirement 10). */
sealed interface CommitMessageResult {
    data class Generated(val message: String) : CommitMessageResult
    data class NothingStaged(
        val message: String = WRITE_WITH_AI_NOTHING_STAGED_MESSAGE,
        val rawServerMessage: String? = null,
    ) : CommitMessageResult
    data class Unsupported(
        val message: String = "This server does not support Write with AI.",
    ) : CommitMessageResult
    data class Failed(val message: String, val status: Int? = null) : CommitMessageResult
}

/**
 * Generate a commit message from the staged diff via `POST /api/project/:name/git/commit-message`
 * (`?repo=` when [repo] is a sub-repository). Never commits.
 */
suspend fun ApiClient.gitCommitMessage(project: String, repo: GitRepo? = null): String {
    val data = try {
        call(
            "POST",
            "/api/project/${ApiClient.escape(project)}/git/commit-message",
            gitRepoScope(repo),
            buildJsonObject {},
        )
    } catch (error: PpmError.OutdatedServer) {
        throw CommitMessageUnsupported(error.message ?: "This server does not support Write with AI.", error)
    } catch (error: PpmError.Server) {
        when (error.status) {
            404 -> throw CommitMessageUnsupported(error.serverMessage, error)
            409 -> if (!error.meansNothingStaged()) throw error else throw PpmError.Server(
                status = 409,
                serverMessage = WRITE_WITH_AI_NOTHING_STAGED_MESSAGE,
                code = error.code,
                hint = error.hint ?: error.serverMessage,
                data = error.data,
            )
            else -> throw error
        }
    } catch (error: PpmError.BadResponse) {
        if (error.reason.contains("404")) {
            throw CommitMessageUnsupported(error.reason, error)
        }
        throw error
    }
    return data["message"].string?.trim() ?: ""
}

/**
 * `Result<String>` wrapper for `POST /api/project/:name/git/commit-message` (`design.md` Section 2).
 */
suspend fun ApiClient.commitMessage(project: String, repo: GitRepo? = null): Result<String> =
    try {
        val msg = gitCommitMessage(project, repo)
        if (msg.isEmpty()) {
            Result.failure(PpmError.Server(502, "The AI returned an empty commit message"))
        } else {
            Result.success(msg)
        }
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

/**
 * Structured outcome of `POST /api/project/:name/git/commit-message` distinguishing 200, 404, 409, and 502/network failures.
 */
suspend fun ApiClient.gitCommitMessageResult(
    project: String,
    repo: GitRepo? = null,
): CommitMessageResult =
    try {
        val msg = gitCommitMessage(project, repo)
        if (msg.isEmpty()) {
            CommitMessageResult.Failed(message = "The AI returned an empty commit message", status = 502)
        } else {
            CommitMessageResult.Generated(msg)
        }
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (error: Throwable) {
        when {
            error.isCommitMessageUnsupported() -> CommitMessageResult.Unsupported(
                message = error.message ?: "This server does not support Write with AI.",
            )
            error.isCommitMessageNothingStaged() -> CommitMessageResult.NothingStaged(
                message = WRITE_WITH_AI_NOTHING_STAGED_MESSAGE,
                rawServerMessage = (error as? PpmError.Server)?.hint ?: error.message,
            )
            error is PpmError.Server -> CommitMessageResult.Failed(
                message = error.serverMessage,
                status = error.status,
            )
            else -> CommitMessageResult.Failed(
                message = error.message ?: "Failed to generate commit message",
            )
        }
    }

/**
 * Helper wrapper around [ApiClient] for git commit-message generation (`design.md`: `ApiClientGit.commitMessage(project, repo): Result<String>`).
 */
class ApiClientGit(private val api: ApiClient) {
    suspend fun commitMessage(project: String, repo: GitRepo? = null): Result<String> =
        api.commitMessage(project = project, repo = repo)

    suspend fun commitMessageResult(project: String, repo: GitRepo? = null): CommitMessageResult =
        api.gitCommitMessageResult(project = project, repo = repo)

    companion object {
        suspend fun commitMessage(api: ApiClient, project: String, repo: GitRepo? = null): Result<String> =
            api.commitMessage(project = project, repo = repo)
    }
}

suspend fun ApiClient.gitStage(project: String, files: List<String>, repo: GitRepo? = null) {
    val body = buildJsonObject { put("files", JsonArray(files.map(::JsonPrimitive))) }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/stage", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitUnstage(project: String, files: List<String>, repo: GitRepo? = null) {
    val body = buildJsonObject { put("files", JsonArray(files.map(::JsonPrimitive))) }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/unstage", gitRepoScope(repo), body)
}

/** Friendly message shown when `POST /git/discard/undo` answers HTTP 409 (`design.md` Section 2, Requirement 9.4). */
const val DISCARD_UNDO_CONFLICT_MESSAGE: String = "The file changed since, so Undo would overwrite it"

/** Structured result of `POST /git/discard/undo` for callers that inspect 200 vs 409 without catching exceptions. */
sealed interface DiscardUndoResult {
    data class Restored(val paths: List<String> = emptyList()) : DiscardUndoResult
    data class Conflict(
        val message: String = DISCARD_UNDO_CONFLICT_MESSAGE,
        val rawServerMessage: String? = null,
    ) : DiscardUndoResult
    data class Error(val message: String, val status: Int? = null) : DiscardUndoResult
}

suspend fun ApiClient.gitDiscard(project: String, files: List<String>, repo: GitRepo? = null): DiscardRecord? {
    val body = buildJsonObject { put("files", JsonArray(files.map(::JsonPrimitive))) }
    return DiscardRecord.from(call("POST", "/api/project/${ApiClient.escape(project)}/git/discard", gitRepoScope(repo), body))
}

suspend fun ApiClient.gitDiscards(project: String, repo: GitRepo? = null): List<DiscardRecord> {
    val data = call("GET", "/api/project/${ApiClient.escape(project)}/git/discards", gitRepoScope(repo))
    val arr = data["records"].array ?: data.array
    return arr.orEmpty().mapNotNull(DiscardRecord::from)
}

suspend fun ApiClient.gitDiscardUndo(project: String, id: String, repo: GitRepo? = null) {
    val body = buildJsonObject { put("id", id) }
    try {
        call("POST", "/api/project/${ApiClient.escape(project)}/git/discard/undo", gitRepoScope(repo), body)
    } catch (error: PpmError.Server) {
        if (error.status == 409) {
            throw PpmError.Server(
                status = 409,
                serverMessage = DISCARD_UNDO_CONFLICT_MESSAGE,
                code = error.code,
                hint = error.hint ?: error.serverMessage,
                data = error.data,
            )
        }
        throw error
    }
}

suspend fun ApiClient.gitDiscardUndoResult(
    project: String,
    id: String,
    repo: GitRepo? = null,
): DiscardUndoResult {
    val body = buildJsonObject { put("id", id) }
    return try {
        val data = call("POST", "/api/project/${ApiClient.escape(project)}/git/discard/undo", gitRepoScope(repo), body)
        val restored = (data["restored"].array ?: data["paths"].array).orEmpty().mapNotNull { it.string }
        DiscardUndoResult.Restored(restored)
    } catch (error: PpmError.Server) {
        if (error.status == 409) {
            DiscardUndoResult.Conflict(
                message = DISCARD_UNDO_CONFLICT_MESSAGE,
                rawServerMessage = error.serverMessage,
            )
        } else {
            DiscardUndoResult.Error(message = error.serverMessage, status = error.status)
        }
    } catch (error: PpmError) {
        DiscardUndoResult.Error(message = error.message ?: "Undo failed")
    }
}

suspend fun ApiClient.gitHunks(
    project: String,
    path: String,
    scope: String = "worktree",
    repo: GitRepo? = null,
): FileHunks {
    val query = listOf("path" to path, "scope" to scope) + gitRepoScope(repo)
    return FileHunks.from(call("GET", "/api/project/${ApiClient.escape(project)}/git/hunks", query))
}

suspend fun ApiClient.gitStageHunks(
    project: String,
    path: String,
    hunks: List<HunkSelectionItem>,
    repo: GitRepo? = null,
) {
    val body = buildJsonObject {
        put("path", path)
        put("hunks", JsonArray(hunks.map { it.toJson() }))
    }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/stage-hunks", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitUnstageHunks(
    project: String,
    path: String,
    hunks: List<HunkSelectionItem>,
    repo: GitRepo? = null,
) {
    val body = buildJsonObject {
        put("path", path)
        put("hunks", JsonArray(hunks.map { it.toJson() }))
    }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/unstage-hunks", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitDiscardHunks(
    project: String,
    path: String,
    hunks: List<HunkSelectionItem>,
    repo: GitRepo? = null,
): DiscardRecord? {
    val body = buildJsonObject {
        put("path", path)
        put("hunks", JsonArray(hunks.map { it.toJson() }))
    }
    return DiscardRecord.from(call("POST", "/api/project/${ApiClient.escape(project)}/git/discard-hunks", gitRepoScope(repo), body))
}

suspend fun ApiClient.gitFileChanges(
    project: String,
    path: String,
    oldPath: String? = null,
    repo: GitRepo? = null,
): FileChangeDetail {
    val query = buildList {
        add("path" to path)
        if (!oldPath.isNullOrEmpty()) add("oldPath" to oldPath)
        addAll(gitRepoScope(repo))
    }
    return FileChangeDetail.from(call("GET", "/api/project/${ApiClient.escape(project)}/git/changes/file", query))
}

suspend fun ApiClient.gitBranchDiff(
    project: String,
    base: String,
    head: String,
    mode: String = "three-dot",
    repo: GitRepo? = null,
    uncommitted: Boolean? = null,
): BranchDiff {
    val query = buildList {
        add("base" to base)
        add("head" to head)
        if (mode != "three-dot") add("mode" to mode)
        addAll(gitRepoScope(repo))
        if (uncommitted != null) add("uncommitted" to if (uncommitted) "1" else "0")
    }
    val path = "/api/project/${ApiClient.escape(project)}/git/branch-diff"
    // Refs and the working tree move under an unchanged URL: never join a request sent before they did.
    val client = if (uncommitted == true) worktreeDiffClient else PpmHttp.getClient
    return BranchDiff.from(send(client, request("GET", path, query)))
}

/** The server gives git 30 s and then says why it failed: wait longer than that to hear it. */
private val worktreeDiffClient: OkHttpClient by lazy { PpmHttp.client.newBuilder().readTimeout(45, TimeUnit.SECONDS).build() }

suspend fun ApiClient.gitGraph(
    project: String,
    max: Int = 100,
    skip: Int = 0,
    repo: GitRepo? = null,
): GitGraphData {
    val query = listOf("max" to "$max", "skip" to "$skip") + gitRepoScope(repo)
    return GitGraphData.from(call("GET", "/api/project/${ApiClient.escape(project)}/git/graph", query))
}

suspend fun ApiClient.gitFileFullDiff(
    project: String,
    file: String,
    ref: String = "HEAD",
    ref2: String? = null,
    text: Boolean = false,
    repo: GitRepo? = null,
    /** A side is the working file: ask again rather than join a request made before it changed. */
    fresh: Boolean = false,
): FileFullDiff {
    val query = buildList {
        add("file" to file)
        if (ref.isNotEmpty()) add("ref" to ref)
        if (!ref2.isNullOrEmpty()) add("ref2" to ref2)
        if (text) add("text" to "1")
        addAll(gitRepoScope(repo))
    }
    val path = "/api/project/${ApiClient.escape(project)}/git/file-full-diff"
    val json = if (fresh) send(PpmHttp.getClient, request("GET", path, query)) else call("GET", path, query)
    return FileFullDiff.from(json)
}

suspend fun ApiClient.gitDiff(
    project: String,
    ref1: String? = null,
    ref2: String? = null,
    repo: GitRepo? = null,
): String {
    val query = buildList {
        if (!ref1.isNullOrEmpty()) add("ref1" to ref1)
        if (!ref2.isNullOrEmpty()) add("ref2" to ref2)
        addAll(gitRepoScope(repo))
    }
    return call("GET", "/api/project/${ApiClient.escape(project)}/git/diff", query)["diff"].string ?: ""
}

suspend fun ApiClient.filesCompare(project: String, file1: String, file2: String): Pair<String, String> {
    val data = call("GET", "/api/project/${ApiClient.escape(project)}/files/compare", listOf("file1" to file1, "file2" to file2))
    return (data["original"].string ?: "") to (data["modified"].string ?: "")
}

suspend fun ApiClient.gitFileBlob(
    project: String,
    file: String,
    ref: String = "HEAD",
    repo: GitRepo? = null,
): RawFile {
    val query = listOf("file" to file, "ref" to ref) + gitRepoScope(repo)
    val request = request("GET", "/api/project/${ApiClient.escape(project)}/git/file-blob", query)
    val response = try {
        PpmHttp.getClient.newCall(request).await()
    } catch (error: IOException) {
        throw PpmError.Unreachable(describe(error))
    }
    return withContext(Dispatchers.IO) {
        response.use {
            try {
                if (!it.isSuccessful) {
                    try {
                        ApiClient.unwrap(it.code, it.header("Content-Type"), it.body.string())
                    } catch (_: PpmError.BadResponse) {
                    }
                    throw PpmError.Server(it.code, "The server answered HTTP ${it.code}.")
                }
                RawFile(it.body.bytes(), it.header("Content-Type"))
            } catch (error: IOException) {
                throw PpmError.Unreachable(describe(error))
            }
        }
    }
}

suspend fun ApiClient.gitCommit(
    project: String,
    message: String,
    amend: Boolean = false,
    signoff: Boolean = false,
    repo: GitRepo? = null,
): GitCommitResult {
    val body = buildJsonObject {
        put("message", message)
        if (amend) put("amend", true)
        if (signoff) put("signoff", true)
    }
    val data = call("POST", "/api/project/${ApiClient.escape(project)}/git/commit", gitRepoScope(repo), body)
    return GitCommitResult(data["hash"].string ?: "")
}

suspend fun ApiClient.gitUndoCommit(project: String, hash: String, repo: GitRepo? = null) {
    val body = buildJsonObject { put("hash", hash) }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/commit/undo", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitPush(
    project: String,
    remote: String? = null,
    branch: String? = null,
    repo: GitRepo? = null,
) {
    val body = buildJsonObject {
        if (!remote.isNullOrEmpty()) put("remote", remote)
        if (!branch.isNullOrEmpty()) put("branch", branch)
    }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/push", gitRepoScope(repo), body)
}

data class GitPublishResult(
    val remote: String,
    val branch: String,
)

suspend fun ApiClient.gitPublish(project: String, repo: GitRepo? = null): GitPublishResult {
    val data = call("POST", "/api/project/${ApiClient.escape(project)}/git/publish", gitRepoScope(repo), buildJsonObject {})
    val remote = data["remote"].string ?: throw PpmError.BadResponse("Missing remote in gitPublish response")
    val branch = data["branch"].string ?: throw PpmError.BadResponse("Missing branch in gitPublish response")
    return GitPublishResult(remote = remote, branch = branch)
}

suspend fun ApiClient.gitPull(
    project: String,
    rebase: Boolean = false,
    repo: GitRepo? = null,
): GitPullResult {
    val body = buildJsonObject {
        if (rebase) put("rebase", true)
    }
    return GitPullResult.from(call("POST", "/api/project/${ApiClient.escape(project)}/git/pull", gitRepoScope(repo), body))
}

suspend fun ApiClient.gitFetch(
    project: String,
    remote: String? = null,
    prune: Boolean = false,
    repo: GitRepo? = null,
) {
    val body = buildJsonObject {
        if (!remote.isNullOrEmpty()) put("remote", remote)
        if (prune) put("prune", true)
    }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/fetch", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitRefs(project: String, repo: GitRepo? = null): List<GitRef> =
    call("GET", "/api/project/${ApiClient.escape(project)}/git/refs", gitRepoScope(repo))
        .array.orEmpty().mapNotNull(GitRef::from)

suspend fun ApiClient.gitBranches(
    project: String,
    repo: GitRepo? = null,
    /** Which branch is checked out matters now: never join a request sent before it could have changed. */
    fresh: Boolean = false,
): List<GitBranch> {
    val path = "/api/project/${ApiClient.escape(project)}/git/branches"
    val query = gitRepoScope(repo)
    val json = if (fresh) send(PpmHttp.getClient, request("GET", path, query)) else call("GET", path, query)
    return json.array.orEmpty().mapNotNull(GitBranch::from)
}

suspend fun ApiClient.gitCheckout(
    project: String,
    ref: String,
    mode: String? = null,
    repo: GitRepo? = null,
) {
    val body = buildJsonObject {
        put("ref", ref)
        if (!mode.isNullOrEmpty()) put("mode", mode)
    }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/checkout", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitCreateBranch(
    project: String,
    name: String,
    from: String? = null,
    repo: GitRepo? = null,
) {
    val body = buildJsonObject {
        put("name", name)
        if (!from.isNullOrEmpty()) put("from", from)
    }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/branch/create", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitOperation(project: String, action: String, repo: GitRepo? = null) {
    call("POST", "/api/project/${ApiClient.escape(project)}/git/operation/${ApiClient.escape(action)}", gitRepoScope(repo), buildJsonObject {})
}

suspend fun ApiClient.gitStashes(project: String, repo: GitRepo? = null): List<StashEntry> =
    call("GET", "/api/project/${ApiClient.escape(project)}/git/stashes", gitRepoScope(repo))
        .array.orEmpty().mapNotNull(StashEntry::from)

suspend fun ApiClient.gitStash(
    project: String,
    message: String? = null,
    includeUntracked: Boolean = true,
    repo: GitRepo? = null,
): StashEntry? {
    val body = buildJsonObject {
        if (!message.isNullOrEmpty()) put("message", message)
        put("includeUntracked", includeUntracked)
    }
    val data = call("POST", "/api/project/${ApiClient.escape(project)}/git/stash", gitRepoScope(repo), body)
    if (data["stashed"].bool == false) return null
    return StashEntry.from(data)
}

suspend fun ApiClient.gitStashAction(
    project: String,
    action: String,
    index: Int,
    hash: String,
    repo: GitRepo? = null,
): StashApplyResult {
    val body = buildJsonObject {
        put("index", index)
        put("hash", hash)
    }
    val data = call("POST", "/api/project/${ApiClient.escape(project)}/git/stash/${ApiClient.escape(action)}", gitRepoScope(repo), body)
    val indexRestored = if (action == "drop") {
        true
    } else {
        data["indexRestored"].bool ?: throw PpmError.BadResponse("Missing indexRestored in gitStashAction response")
    }
    return StashApplyResult(indexRestored = indexRestored)
}

suspend fun ApiClient.gitWorktrees(project: String, repo: GitRepo? = null): List<GitWorktree> =
    call("GET", "/api/project/${ApiClient.escape(project)}/git/worktrees", gitRepoScope(repo))
        .array.orEmpty().mapNotNull(GitWorktree::from)

suspend fun ApiClient.gitWorktreeAdd(
    project: String,
    path: String,
    branch: String? = null,
    newBranch: String? = null,
    repo: GitRepo? = null,
): GitWorktree {
    val body = buildJsonObject {
        put("path", path)
        if (!branch.isNullOrEmpty()) put("branch", branch)
        if (!newBranch.isNullOrEmpty()) put("newBranch", newBranch)
    }
    val data = call("POST", "/api/project/${ApiClient.escape(project)}/git/worktree/add", gitRepoScope(repo), body)
    return GitWorktree.from(data) ?: GitWorktree(path = path, head = "", branch = newBranch ?: branch, isMain = false, isLocked = false, prunable = false)
}

suspend fun ApiClient.gitWorktreeRemove(
    project: String,
    path: String,
    force: Boolean = false,
    repo: GitRepo? = null,
) {
    val body = buildJsonObject {
        put("path", path)
        if (force) put("force", true)
    }
    call("POST", "/api/project/${ApiClient.escape(project)}/git/worktree/remove", gitRepoScope(repo), body)
}

suspend fun ApiClient.gitWorktreePrune(project: String, repo: GitRepo? = null) {
    call("POST", "/api/project/${ApiClient.escape(project)}/git/worktree/prune", gitRepoScope(repo), buildJsonObject {})
}

suspend fun ApiClient.gitBlame(
    project: String,
    path: String,
    rev: String? = null,
    repo: GitRepo? = null,
): JsonElement {
    val query = mutableListOf("path" to path)
    if (!rev.isNullOrEmpty()) query += "rev" to rev
    query += gitRepoScope(repo)
    return call("GET", "/api/project/${ApiClient.escape(project)}/git/blame", query)
}

suspend fun ApiClient.gitCommitLine(
    project: String,
    hash: String,
    path: String,
    line: Int,
    repo: GitRepo? = null,
): JsonElement {
    val query = mutableListOf("hash" to hash, "path" to path, "line" to "$line")
    query += gitRepoScope(repo)
    return call("GET", "/api/project/${ApiClient.escape(project)}/git/commit-line", query)
}


/**
 * The file as git's index holds it, which the editor's change bars compare the buffer with
 * (`src/shared/git-index-base.ts`). [Same] means the index still names the blob the caller
 * already holds; [None] that there is nothing to compare with.
 */
sealed interface IndexBase {
    data class Ok(val oid: String, val content: String) : IndexBase
    data class Same(val oid: String) : IndexBase

    /** [reason]: `untracked`, `conflict`, `not-a-file`, `binary` or `too-large`; the last two carry the blob id. */
    data class None(val reason: String, val oid: String? = null) : IndexBase

    companion object {
        fun from(json: JsonElement?): IndexBase = when (json["state"].string) {
            "ok" -> Ok(json["oid"].string ?: "", json["content"].string ?: "")
            "same" -> Same(json["oid"].string ?: "")
            "none" -> None(json["reason"].string ?: "untracked", json["oid"].string)
            else -> throw PpmError.BadResponse("The server answered an index base this app does not know.")
        }
    }
}

/** `GET /git/index-base?path=&known=`: [known] is the blob id already held, answered [IndexBase.Same] while still current. */
suspend fun ApiClient.gitIndexBase(project: String, path: String, known: String? = null, repo: GitRepo? = null): IndexBase {
    val query = buildList {
        add("path" to path)
        if (!known.isNullOrEmpty()) add("known" to known)
        addAll(gitRepoScope(repo))
    }
    return IndexBase.from(call("GET", "/api/project/${ApiClient.escape(project)}/git/index-base", query))
}
