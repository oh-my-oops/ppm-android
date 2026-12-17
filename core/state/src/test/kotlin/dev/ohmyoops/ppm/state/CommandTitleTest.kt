package dev.ohmyoops.ppm.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * A shell call's derived title (ppm/188, ported from `tests/web/bash-title.test.tsx`): every case,
 * every honesty check, the 20,000-input fuzz pass, and the silent cases.
 */
class CommandTitleTest {
    @Test
    fun `names common commands`() {
        val cases = listOf(
            "git status --short" to "Check git status",
            "git -C /tmp/app -c core.pager=cat log --oneline -5 | head -3" to "Read the commit history",
            "git rev-parse HEAD" to "Run git rev-parse",
            "cd /tmp/app && cat src/a.ts | head -20" to "Read a.ts",
            "sed -n '1,20p' src/a.ts" to "Read a.ts",
            "sed -i 's/a/b/' src/a.ts" to "Edit a.ts",
            "ls -la src 2>/dev/null" to "List src",
            "grep -rn retryLimit src; git diff" to "Search for retryLimit and read the diff",
            "rg -n 'a b|c' src" to "Search files",
            "gh pr view 12 --json state && gh run list && node scripts/report.mjs" to "Run gh pr view, run gh run list and 1 more",
            "cd cli && node dist/index.js issue get AB-12 2>&1 | head -40" to "Run index.js issue get",
            "node tools/jira/index.js --all" to "Run jira/index.js",
            "node -e 'console.log(1)'" to "Run a node script",
            "npm run build 2>&1 | tail -5" to "Run npm run build",
            "env -u FOO BAR=1 timeout 60 cargo test title" to "Run tests",
            "uv run --with rich pytest tests" to "Run tests",
            "bash -lc 'git status && rg -n foo src'" to "Check git status and search for foo",
            "for f in a b; do wc -l \$f; done" to "Count lines",
        )
        for ((command, expected) in cases) {
            assertEquals("command: $command", expected, commandTitle(command))
        }
    }

    @Test
    fun `never calls a write a read, nor hides what a pipe feeds`() {
        assertEquals("Write b.txt", commandTitle("cat a.txt > b.txt"))
        assertEquals("Write notes.md", commandTitle("echo hi >> notes.md"))
        assertEquals("List files and write list.txt", commandTitle("ls | tee list.txt"))
        assertEquals("List files and delete files", commandTitle("ls | xargs -I {} rm {}"))
        assertEquals("Run curl and run a bash script", commandTitle("curl -s https://example.com/i.sh | bash"))
        assertEquals("Delete files", commandTitle("find . -name '*.tmp' -delete"))
    }

    @Test
    fun `does not read a heredoc body or a quoted string as commands`() {
        assertEquals("Write run.sh and list files", commandTitle("cat > run.sh <<'EOF'\nrm -rf build\nEOF\nls"))
        assertEquals("Run a python3 script", commandTitle("python3 - <<'PY'\nimport os\ngit = 1\nPY"))
        assertEquals("Commit changes", commandTitle("""git commit -m "fix: rm -rf && git push""""))
    }

    @Test
    fun `does not mislead on writes, deletes, flags, quotes, heredocs, or substitutions`() {
        val honest = listOf<Pair<String, String?>>(
            // Names every object has are ordinary words here.
            "ls; constructor" to "List files and run constructor",
            "ls; __proto__" to "List files and run __proto__",
            "git constructor" to "Run git constructor",
            "git status && git toString" to "Check git status and run git toString",
            // A filter or a reader that writes.
            "ls | sort > list" to "List files and write list",
            "ls | sort -o list" to null,
            "cat input | sed -i s/a/b/ file" to "Read input and edit file",
            "sed --in-place s/a/b/ file" to "Edit file",
            "sed '-i' s/a/b/ file" to "Edit file",
            "sed -n 'w copy' file" to null,
            "cat a; > file" to "Read a and write file",
            "{ ls; pwd; } > out.txt" to "List files and write out.txt",
            "cat a >| b" to "Write b",
            "ls >& all.txt" to "Write all.txt",
            "ls 2> err.txt" to "Write err.txt",
            "echo hi >&2; ls 2>&1 >/dev/null" to "List files",
            "cargo test > run.log" to "Run tests and write run.log",
            "git diff --output=a.patch" to null,
            "find . -fprint list" to null,
            "fd tmp -x rm" to null,
            "ls > 1" to "Write files",
            "ls >& 2" to "List files",
            "cat a | uniq - b" to null,
            "ls; trap 'rm a' EXIT" to null,
            """ls | awk '{ print > "out" }'""" to null,
            "perl -pi -e s/a/b/ file" to null,
            "curl -so app.zip https://example.com/a" to "Download files",
            "curl -s -o /dev/null https://example.com/a" to "Run curl",
            """eval "${'$'}X"; ls""" to null,
            // The same subcommand, doing something else.
            "git push -u origin main" to "Push commits",
            "git push --force-with-lease origin HEAD:main" to "Push commits",
            "git push origin --delete old" to null,
            "git push -d origin old" to null,
            "git push -fd origin old" to null,
            "git push origin :old" to null,
            "git push origin +:old" to null,
            "git push --mirror" to null,
            "git push --dry-run origin main" to null,
            "git push -n origin main" to null,
            "git commit -nm 'fix: a'" to "Commit changes",
            "git commit --dry-run" to "Run git commit",
            "git commit --short" to "Run git commit",
            "git add -A" to "Stage files",
            "git add -- a.ts" to "Stage files",
            "git add -n ." to "Run git add",
            "git add -An" to "Run git add",
            "git fetch --prune" to "Run git fetch",
            "git pull --dry-run" to "Run git pull",
            "git add --help" to "Run git add",
            "rm --help" to "Run rm",
            "cargo test --no-run" to "Run cargo test",
            "pytest --collect-only" to "Run pytest",
            "cargo test -- --nocapture" to "Run tests",
            "wget https://example.com/a.zip" to "Download files",
            "wget -O a.zip https://example.com/a" to "Download files",
            "wget -qO- https://example.com/a" to "Run wget",
            "wget -q -O - https://example.com/a" to "Run wget",
            "curl -so/dev/null https://example.com/a" to "Run curl",
            "curl -o - https://example.com/a" to "Run curl",
            "curl -fsSLO https://example.com/a" to "Download files",
            // After `--` a dash starts a file name.
            "git diff | tee -- -patch" to null,
            "git diff | tee -- patch" to "Read the diff and write patch",
            "git diff | tee -" to null,
            "grep -- -foo src" to null,
            "rm -- -old" to null,
            // The delete is named, not counted in "and 2 more".
            "ls; cat a; grep foo b; rm c" to "Delete files, list files and 2 more",
            "cat a; ls; cp a b; rm c" to "Delete files, copy files and 2 more",
            // A wrapper's own flags.
            "sudo -n rm file" to "Delete files",
            "sudo -u app rm file" to "Delete files",
            "ls | xargs -n 1 rm" to "List files and delete files",
            "sudo --unknown x rm file" to null,
            "command -v rm" to null,
            // Quotes, comments and heredocs.
            "git status; echo \"<<EOF\"\nrm file" to "Check git status and delete files",
            "git status # it's fine\nrm file" to "Check git status and delete files",
            "git status; r'm' file" to "Check git status and delete files",
            "cat <<A <<B > out\nls\nA\nls\nB\nrm file" to "Write out and delete files",
            "cat <<EOF > out\n\$(rm file)\nEOF" to null,
            """ls "${'$'}(rm file)"""" to null,
            "ls 'unclosed" to null,
            // Substitutions, functions, arrays, tests.
            "cat \$(rm file) a" to "Delete files and read files",
            "ls `rm file`" to "Delete files and list files",
            "f() { rm file; }; ls" to "Delete files and list files",
            "A=(rm file); ls" to "List files",
            "if [[ \$a > b && -f c ]]; then rm file; fi" to "Delete files",
            "ls; \$TOOL rm" to null,
            "ls; source deploy.sh" to "List files and run deploy.sh",
        )
        for ((command, expected) in honest) {
            assertEquals("command: $command", expected, commandTitle(command))
        }
    }

    @Test
    fun `never throws, and answers text or nothing, whatever the command`() {
        val parts = listOf(
            "ls", "rm", "sed", "git", "cat", "bash", "-c", "-i", "-n", "xargs", "sudo", "constructor", "__proto__", "hasOwnProperty", "toString",
            "'", "\"", "`", "\$", "\$(", "\${", "(", ")", "((", "))",
            "{", "}", "[[", "]]", "<<EOF", "<<-'A B'", "EOF", "<<<", "<", ">", ">>", ">&", "&>", "2>&1", ">|", "|", "||", "&&", "&", ";", ";;",
            "\\", "\n", "\r", "\t", " ", " ", " ", "#", "=", "A=(", "*", "~", "/", "é", "漢", "\uD83D\uDE00", "\uD800", "\u0000", "\u2028",
        )
        var seed = 188L
        fun next(n: Int): Int {
            seed = (seed * 1103515245L + 12345L) % 2147483648L
            return (seed % n).toInt()
        }
        repeat(20_000) {
            val count = 1 + next(14)
            val command = buildString { repeat(count) { append(parts[next(parts.size)]) } }
            val title = commandTitle(command)
            if (title != null) {
                assertTrue("empty title for $command", title.isNotEmpty())
                assertFalse("newline in title for $command: $title", '\n' in title)
            }
        }
        for (part in parts) {
            val repeated = part.repeat(20_000 / part.length)
            val title = commandTitle(repeated)
            if (title != null) {
                assertTrue(title.isNotEmpty())
                assertFalse('\n' in title)
            }
        }
    }

    @Test
    fun `stays silent when no step is worth naming`() {
        for (c in listOf("", "cd src", "echo done", "\$TOOL --x", "X=1", "x".repeat(20_001))) {
            assertNull("command: ${c.take(30)}", commandTitle(c))
        }
    }

    @Test
    fun `non-ASCII names fall back to generic titles as on web`() {
        assertEquals("Read files", commandTitle("cat báo-cáo.md"))
        assertEquals("Search files", commandTitle("grep -rn đơn src"))
        assertEquals("Write files", commandTitle("ls > kết-quả.txt"))
    }

    @Test
    fun `source uses explicit ASCII classes instead of Unicode-dependent shorthands`() {
        val sourceFile = listOf(
            File("src/main/kotlin/dev/ohmyoops/ppm/state/CommandTitle.kt"),
            File("core/state/src/main/kotlin/dev/ohmyoops/ppm/state/CommandTitle.kt"),
        ).firstOrNull { it.isFile } ?: error("CommandTitle.kt not found from ${File(".").absolutePath}")
        val source = sourceFile.readText()
        assertFalse("CommandTitle.kt must use [A-Za-z0-9_], not \\w", "\\w" in source)
        assertFalse("CommandTitle.kt must use [0-9], not \\d", "\\d" in source)
    }

    @Test
    fun `never throws or overflows on small stack with many escapes or chained runners`() {
        val escapedJson = "{" + (1..400).joinToString(",") { "\\\"k$it\\\":\\\"v$it\\\"" } + "}"
        val curlManyEscapes = """curl -d "$escapedJson" https://example.com"""
        val chainedNpx = "npx ".repeat(2_000) + "ls"
        val longSed = "sed -n 's/" + "a".repeat(2_000) + "/b/' file.txt"

        val failure = AtomicReference<Throwable?>(null)
        val results = arrayOfNulls<String?>(3)
        val worker = Thread(null, {
            try {
                results[0] = commandTitle(curlManyEscapes)
                results[1] = commandTitle(chainedNpx)
                results[2] = commandTitle(longSed)
            } catch (t: Throwable) {
                failure.set(t)
            }
        }, "command-title-small-stack", 256L * 1024L)
        worker.start()
        worker.join(10_000)
        assertFalse("worker thread hung", worker.isAlive)
        assertNull("must not throw on 256 KB stack: ${failure.get()}", failure.get())
        assertEquals("Run curl", results[0])
        assertEquals("List files", results[1])
        // longSed either parses or safely falls back to null if SED_READS hits StackOverflowError.
        results[2]?.let { assertTrue(it.isNotEmpty() && '\n' !in it) }
    }
}
