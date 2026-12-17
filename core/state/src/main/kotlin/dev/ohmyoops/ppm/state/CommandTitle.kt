package dev.ohmyoops.ppm.state

/**
 * A title for a shell command the AI sent without a `description` (ppm/188, ported from
 * `src/web/lib/command-title.ts`).
 *
 * What each step's program does when that is plain ("Read a.ts"), else its name ("Run node").
 * It reads only the programs and their first words, never guesses at intent, and the whole
 * command is drawn right under it.
 *
 * A wrong title is worse than none: a step known to write or delete is always in the title.
 * This is no shell parser, so a command it cannot follow (`unsure`) gets no title at all.
 */

private const val MAX_COMMAND = 20_000

/** Steps that only set the scene: never worth naming. */
private val SILENT = setOf(
    "cd", "pushd", "popd", "pwd", "echo", "printf", "export", "unset", "set", "shopt", ":", "true", "false", "test", "[", "[[",
    "for", "select", "done", "fi", "read", "wait", "sleep", "exit", "return", "break", "continue", "local", "declare", "date",
)

private data class FlagRules(val takesValue: Regex, val alone: Regex)

/** Words that come before the real program: the flags that take the next word, and those that stand alone. */
private val NO_FLAGS = FlagRules(Regex("""^$"""), Regex("""^$"""))
private val WRAPPERS: Map<String, FlagRules> = buildMap {
    put("xargs", FlagRules(Regex("""^-[IndPLsaE]$"""), Regex("""^(?:-[0rtx]+|-0?[IndPLsaE].+|--(?:null|no-run-if-empty)|--[a-z-]+=.*)$""")))
    put("sudo", FlagRules(Regex("""^-[ugpCDRTrth]$"""), Regex("""^(?:-[nEHSbkPA]+|--[a-z-]+=.*)$""")))
    put("env", FlagRules(Regex("""^(?:-[uC]|--unset|--chdir)$"""), Regex("""^(?:-|-i|--ignore-environment|--(?:unset|chdir)=.*)$""")))
    put("timeout", FlagRules(Regex("""^(?:-[ks]|--signal|--kill-after)$"""), Regex("""^(?:-v|--foreground|--preserve-status|--(?:signal|kill-after)=.*)$""")))
    put("nice", FlagRules(Regex("""^-n$"""), Regex("""^-n?-?[0-9]+$""")))
    put("stdbuf", FlagRules(Regex("""^-[ioe]$"""), Regex("""^-[ioe].+$""")))
    put("time", FlagRules(Regex("""^$"""), Regex("""^-p$""")))
    for (w in listOf("nohup", "exec", "command", "builtin", "!", "if", "then", "else", "elif", "do", "while", "until", "{", "}")) {
        put(w, NO_FLAGS)
    }
}

/** `npx tool`, `uv run tool`: the same two kinds of flags. */
private val RUNNER_FLAGS = FlagRules(
    Regex("""^(?:-p|--package|--with|--from|--python|--project|--directory)$"""),
    Regex("""^(?:-[yqm]|--(?:yes|quiet|bun|no-install|no-sync|no-project|isolated|frozen|locked|offline)|--[a-z-]+=.*)$"""),
)

/** Programs that, fed by a pipe, only shape the output. Anything else a pipe feeds is a step (`| bash`, `| xargs rm`). */
private val FILTERS = setOf(
    "head", "tail", "grep", "egrep", "fgrep", "rg", "sed", "awk", "cut", "sort", "uniq", "wc", "tr", "jq", "yq", "cat", "less", "more", "column", "nl", "tac", "rev", "fold", "fmt", "paste",
)

/** Arguments with which a program that otherwise only reads writes a file or runs another program. */
private val WRITES: Map<String, Regex> = mapOf(
    "sed" to Regex("""^(?:-[a-zA-Z]*i|--in)"""),
    "yq" to Regex("""^(?:-[a-zA-Z]*i|--in)"""),
    "sort" to Regex("""^(?:-[a-zA-Z]*o|--o|--comp)"""),
    "awk" to Regex("""^-[if]|^--|[>|]|system|getline"""),
    "perl" to Regex("""^-[a-zA-Z]*i"""),
    "ruby" to Regex("""^-[a-zA-Z]*i"""),
    "less" to Regex("""^(?:-[oO]|--log|--LOG|\+)"""),
    "rg" to Regex("""^--pre(?:=|\z)"""),
    "find" to Regex("""^-(?:exec|ok|fls|fprint)"""),
    "fd" to Regex("""^(?:-[a-zA-Z]*[xX]|--exec)"""),
    "tree" to Regex("""^-o"""),
    "git" to Regex("""^(?:--output(?:=|\z)|-O|--open)"""),
)

/** One `sed` command that only prints, deletes or replaces lines of the output: no `w file`, no `e command`. */
private val SED_READS = Regex("""^\s*(?:(?:[0-9]+|\$|/[^/]*/)(?:[,~]\+?(?:[0-9]+|\$|/[^/]*/))?\s*!?[pdq=]|s([/|#,@])(?:(?!\1).)*\1(?:(?!\1).)*\1[gpI0-9]*)?\s*$""")
private val ASSIGNMENT = Regex("""^[A-Za-z_][A-Za-z0-9_]*\+?=""")
private val PLAIN_WORD = Regex("""^[A-Za-z][A-Za-z0-9_:-]*$""")
private val SHELLS = setOf("bash", "sh", "zsh", "dash")
private val INTERPRETERS = setOf("node", "bun", "deno", "python", "python3", "ruby", "perl", "php", "tsx") + SHELLS

/** Tools named with their subcommand: how many words to keep. */
private val SUBCOMMANDS = mapOf(
    "gh" to 2, "npm" to 2, "pnpm" to 2, "yarn" to 2, "bun" to 2, "cargo" to 1, "go" to 1, "docker" to 2,
    "kubectl" to 1, "systemctl" to 1, "uv" to 1, "ppm" to 2, "brew" to 1, "pip" to 1, "make" to 1,
)

private val GIT = mapOf(
    "status" to "Check git status",
    "diff" to "Read the diff",
    "show" to "Read a commit",
    "log" to "Read the commit history",
    "grep" to "Search files",
    "add" to "Stage files",
    "commit" to "Commit changes",
    "push" to "Push commits",
    "fetch" to "Fetch from git",
    "pull" to "Pull from git",
)

/** The flags with which these still do what their title says; `--dry-run`, `--delete`, `--prune` and the rest do not. */
private val GIT_FLAGS: Map<String, Regex> = mapOf(
    "push" to Regex("""^(?:-[ufqv]+|--(?:set-upstream|force|force-with-lease|force-if-includes|tags|follow-tags|no-verify|quiet|verbose|progress)|--force-with-lease=.*)$"""),
    "commit" to Regex("""^(?:-[amqsnFCSv]+|--(?:all|message|amend|no-edit|no-verify|quiet|signoff|allow-empty|file|author|date|fixup|no-gpg-sign)|--(?:message|author|date|file|fixup)=.*)$"""),
    "add" to Regex("""^(?:-[AufvN]+|--(?:all|update|force|verbose|intent-to-add)?)$"""),
    "fetch" to Regex("""^(?:-[qvtf]+|--(?:all|tags|no-tags|quiet|verbose|force|depth|unshallow)|--depth=.*)$"""),
    "pull" to Regex("""^(?:-[qvr]+|--(?:rebase|no-rebase|ff-only|no-ff|autostash|no-edit|quiet|verbose|tags)|--rebase=.*)$"""),
)

private val SIMPLE = mapOf(
    "find" to "Find files", "fd" to "Find files", "tree" to "List files", "cp" to "Copy files", "mv" to "Move files",
    "rm" to "Delete files", "rmdir" to "Delete folders", "unlink" to "Delete files", "mkdir" to "Create folders", "wc" to "Count lines",
    "vitest" to "Run tests", "jest" to "Run tests", "pytest" to "Run tests",
    "get-childitem" to "List files", "gci" to "List files", "dir" to "List files", "select-string" to "Search files", "get-content" to "Read files",
    "remove-item" to "Delete files", "set-content" to "Write files", "add-content" to "Write files", "out-file" to "Write files",
)

private val TEST_RUN = Regex("""^(?:(?:npm|pnpm|yarn|bun)(?: run)? test|(?:npx|bunx) (?:vitest|jest)|(?:cargo|go) test|uv run pytest|python3? -m pytest)(?: |\z)""")

/** With these a program only tells about itself, or a test runner about its tests. */
private val ONLY_TELLS = Regex("""^--(?:help|version|no-run|list|collect-only|listTests)$""")

/** Titles that only read: with the output sent to a file, the step is a write instead. */
private val READS = Regex("""^(?:Read|List|Search|Find|Count|Check) """)

/** Titles that must be among the ones named, most telling first, when a command has more than two. */
private val CHANGES = listOf(Regex("""^Delete """), Regex("""^(?:Write|Edit|Move|Copy|Create|Download|Stage|Commit|Push|Pull) """))

/** Output sent here is not a write. */
private val NO_FILE = Regex("""^/dev/(?:null|stdout|stderr|tty|fd/[0-9]+)$""")

/** Runs the shell expands inside double quotes and plain heredocs: steps this reader does not look into. */
private val SUBSTITUTION = Regex("""\$\(|`""")

private val HEREDOC_START = Regex("""<<(-?)[ \t]*('[^'\n]+'|"[^"\n]+"|\\?[A-Za-z0-9_.-]+)""")
private val STREAM_NUM = Regex("""^(?:[0-9]+|-)$""")
private val REDIRECT_OP = Regex("""^(?:[0-9]*|&)[<>]""")
private val REDIRECT_FD_END = Regex("""&[0-9]+\z""")
private val PLAIN_HEREDOC_END = Regex("""^[A-Za-z0-9_.-]""")
private val COMMAND_LOOKUP_FLAG = Regex("""^-[vV]$""")
private val FILE_SAFE = Regex("""^[A-Za-z0-9_./~@+-]*[A-Za-z0-9_]$""")
private val HAS_LETTER = Regex("""[A-Za-z]""")
private val GENERIC_SCRIPT = Regex("""^(?:index|main|cli|run|__main__)\.[A-Za-z0-9_]+$""")
private val FOLDER_SAFE = Regex("""^[A-Za-z0-9_-]+$""")
private val SKIP_FOLDER = Regex("""^(?:src|dist|bin|lib|scripts?|build)$""")
private val SED_SAFE_FLAG = Regex("""^-[nErsuz]+$""")
private val ACTIVATE_SCRIPT = Regex("""(?:^|/)activate\z""")
private val PROGRAM_SAFE = Regex("""^[A-Za-z0-9_][A-Za-z0-9_.+-]*$""")
private val UNSAFE_BUILTIN = Regex("""^(?:case|eval|trap)$""")
private val BY_OPERANDS_EXTRA = Regex("""^(?:tee|sponge|ls|bat|ag)$""")
private val UNIQ_NON_FILE = Regex("""^(?:-|[0-9]+$)""")
private val GIT_VALUE_FLAG = Regex("""^(?:-[Cc]|--git-dir|--work-tree|--namespace)$""")
private val GIT_PUSH_DELETE_REF = Regex("""^\+?:""")
private val SEARCH_TOOL = Regex("""^(?:grep|egrep|fgrep|rg|ag)$""")
private val SEARCH_PATTERN_SAFE = Regex("""^[A-Za-z0-9_.-]{2,40}$""")
private val READ_TOOL = Regex("""^(?:cat|less|bat|head|tail|sed)$""")
private val COUNT_ARG = Regex("""^\+?[0-9]+$""")
private val CURL_OUT = Regex("""^(?:-[fsSLkgiv#]*o|--output=?)(.*)$""")
private val CURL_NAMED = Regex("""^(?:-[fsSLkgiv#]*O[a-zA-Z]*|--remote-name(?:-all)?)$""")
private val WGET_OUT = Regex("""^(?:-[qcnv]*O|--output-document=?)(.*)$""")
private val SHELL_C_FLAG = Regex("""^-[a-z]*c$""")
private val INTERPRETER_INLINE = Regex("""^-(?:e|c|p|-eval|-print)?$""")
private val SCRIPT_FILE = Regex("""^[A-Za-z0-9_./~@+-]+\.[A-Za-z0-9_]+$""")

/** Fast control-flow signal: gives up on the whole command so [commandTitle] returns null. */
private class UnsureException : RuntimeException() {
    override fun fillInStackTrace(): Throwable = this
}

private fun unsure(): Nothing = throw UnsureException()

/** A word as the program gets it: quotes and escapes gone. Iterative to avoid regex stack overflow on many escapes. */
private fun dequote(word: String): String {
    val out = StringBuilder(word.length)
    var i = 0
    while (i < word.length) {
        val ch = word[i]
        when {
            ch == '\'' -> {
                val close = word.indexOf('\'', i + 1)
                if (close >= 0) {
                    out.append(word, i + 1, close)
                    i = close + 1
                } else {
                    out.append(ch)
                    i += 1
                }
            }
            ch == '"' -> {
                var j = i + 1
                while (j < word.length && word[j] != '"') {
                    j += if (word[j] == '\\' && j + 1 < word.length) 2 else 1
                }
                if (j < word.length) {
                    var k = i + 1
                    while (k < j) {
                        val c = word[k]
                        if (c == '\\' && k + 1 < j) {
                            val next = word[k + 1]
                            if (next == '\n') {
                                k += 2
                            } else if (next == '"' || next == '\\' || next == '$' || next == '`') {
                                out.append(next)
                                k += 2
                            } else {
                                out.append(c)
                                k += 1
                            }
                        } else {
                            out.append(c)
                            k += 1
                        }
                    }
                    i = j + 1
                } else {
                    out.append(ch)
                    i += 1
                }
            }
            ch == '\\' && i + 1 < word.length -> {
                val next = word[i + 1]
                if (next != '\n') out.append(next)
                i += 2
            }
            else -> {
                out.append(ch)
                i += 1
            }
        }
    }
    return out.toString()
}

private fun basename(path: String): String = path.split('/', '\\').lastOrNull { it.isNotEmpty() } ?: path

private data class Heredoc(val end: String, val tabs: Boolean, val plain: Boolean)

/** The text without comments and heredoc bodies: neither is shell steps, and a quote in them is only a letter. */
private fun codeOf(src: String): String {
    val code = StringBuilder(src.length)
    val heredocs = mutableListOf<Heredoc>()
    var i = 0
    while (i < src.length) {
        val ch = src[i]
        when {
            ch == '\\' -> {
                if (i + 1 < src.length) {
                    code.append(src, i, i + 2)
                    i += 2
                } else {
                    code.append(ch)
                    i += 1
                }
            }
            ch == '\'' -> {
                val close = src.indexOf('\'', i + 1)
                if (close < 0) unsure()
                code.append(src, i, close + 1)
                i = close + 1
            }
            ch == '"' -> {
                var j = i + 1
                while (j < src.length && src[j] != '"') {
                    j += if (src[j] == '\\' && j + 1 < src.length) 2 else 1
                }
                if (j >= src.length) unsure()
                val quoted = src.substring(i, j + 1)
                if (SUBSTITUTION.containsMatchIn(quoted)) unsure()
                code.append(quoted)
                i = j + 1
            }
            ch == '$' && src.getOrNull(i + 1) == '\'' -> unsure()
            ch == '#' -> {
                val last = if (code.isNotEmpty()) code[code.length - 1] else null
                val prev = if (code.length >= 2) code[code.length - 2] else null
                if (last == null || ((last.isWhitespace() || last in ";&|()") && prev != '\\')) {
                    i += 1
                    while (i < src.length && src[i] != '\n') i += 1
                } else {
                    code.append('#')
                    i += 1
                }
            }
            ch == '<' && src.startsWith("<<<", i) -> {
                code.append("<<<")
                i += 3
            }
            ch == '<' && src.startsWith("<<", i) -> {
                val m = HEREDOC_START.matchAt(src, i)
                if (m != null) {
                    val dash = m.groups[1]?.value
                    val end = m.groups[2]?.value!!
                    heredocs += Heredoc(end = dequote(end), tabs = dash == "-", plain = PLAIN_HEREDOC_END.containsMatchIn(end))
                    code.append(m.value)
                    i += m.value.length
                } else {
                    code.append('<')
                    i += 1
                }
            }
            ch == '\n' -> {
                code.append('\n')
                i += 1
                for (doc in heredocs) {
                    var closed = false
                    while (!closed && i < src.length) {
                        val stop = src.indexOf('\n', i)
                        val line = src.substring(i, if (stop < 0) src.length else stop)
                        i = if (stop < 0) src.length else stop + 1
                        closed = (if (doc.tabs) line.trimStart('\t') else line) == doc.end
                        if (!closed && doc.plain && SUBSTITUTION.containsMatchIn(line)) unsure()
                    }
                }
                heredocs.clear()
            }
            else -> {
                code.append(ch)
                i += 1
            }
        }
    }
    return code.toString()
}

private data class Step(
    val words: MutableList<String>,
    val piped: Boolean,
    /** The files its output goes to. */
    val outs: MutableList<String>,
)

private data class Frame(
    val step: Step,
    val open: String,
    val glued: Boolean,
    val array: Boolean,
    val before: Int,
)

private fun stepsOf(src: String): List<Step> {
    val steps = mutableListOf<Step>()
    /** The commands a `(`, `$(` or backtick stands inside of; `array` for `A=(…)`, whose words are data. */
    val outer = mutableListOf<Frame>()
    var step = Step(mutableListOf(), piped = false, outs = mutableListOf())
    var sink: MutableList<String> = step.words
    /** The last token was part of a word, so the next one goes on with it (`"a"b`). */
    var glued = false
    var redirect: MutableList<String>? = null
    var inTest = false
    var last = ""
    /** Right after `>&`, where a number is a stream. */
    var toStream = false

    fun start(piped: Boolean) {
        step = Step(mutableListOf(), piped = piped, outs = mutableListOf())
        sink = step.words
        redirect = null
        glued = false
    }

    fun end(piped: Boolean) {
        if (redirect != null) unsure()
        if ((step.words.isNotEmpty() || step.outs.isNotEmpty()) && outer.lastOrNull()?.array != true) {
            steps += step
        }
        start(piped)
    }

    fun word(text: String) {
        if (glued) {
            if (sink.isNotEmpty()) sink[sink.lastIndex] = sink.last() + text
        } else if (redirect != null && toStream && STREAM_NUM.matches(text)) {
            // `>&2`, `>&-`: another stream, not a file.
            sink = mutableListOf(text)
            redirect = null
        } else {
            sink = redirect ?: step.words
            sink += text
            redirect = null
        }
        glued = true
        if (text == "[[" && sink === step.words) inTest = true
        if (text == "]]") inTest = false
    }

    fun open(text: String, array: Boolean) {
        outer += Frame(step, text, glued, array, steps.size)
        start(false)
    }

    for ((text, kind) in ShellTokens.tokenize(src)) {
        val previous = last
        last = text
        if (text == "\\\n") continue
        if (kind == ShellTokens.Kind.SPACE) {
            glued = false
            if (text == "\n" && !inTest) end(false)
        } else if (kind != ShellTokens.Kind.OPERATOR) {
            word(text)
        } else if (text == "(" && (previous == "(" || previous == "$(")) {
            unsure()
        } else if (text == "$(" || (text == "(" && !(inTest && !previous.endsWith("$")))) {
            open(text, glued && previous.endsWith("="))
        } else if (text == "`" && outer.lastOrNull()?.open != "`") {
            open(text, false)
        } else if ((text == ")" && !inTest) || text == "`") {
            val frame = outer.lastOrNull()
            if (frame == null || (frame.open == "`") != (text == "`")) unsure()
            val empty = steps.size == frame.before && step.words.isEmpty()
            end(false)
            outer.removeAt(outer.lastIndex)
            step = frame.step
            sink = step.words
            // `name() { … }` only names what the body does.
            if (empty && frame.open == "(" && frame.glued && step.words.size == 1) {
                start(step.piped)
            } else if (frame.glued || step.words.isNotEmpty() || frame.open != "(") {
                // A subshell of its own leaves nothing; a substitution is a word whose text is unknown.
                glued = frame.glued
                word("$()")
            }
        } else if (inTest) {
            word(text)
        } else if (text == "{" && step.words.firstOrNull() == "function") {
            start(false)
        } else if (text == "{" || text == "}") {
            if (step.words.isNotEmpty() || redirect != null) word(text)
        } else if (REDIRECT_OP.containsMatchIn(text)) {
            glued = false
            toStream = false
            redirect = if (!REDIRECT_FD_END.containsMatchIn(text)) {
                if ('>' in text) step.outs else mutableListOf()
            } else {
                null
            }
        } else if (redirect != null && (text == "&" || text == "|") && previous.endsWith(">")) {
            // `>&2`, `>& file`, `>| file`
            toStream = text == "&"
        } else {
            end(text == "|" || text == "|&")
        }
    }
    if (inTest || outer.isNotEmpty()) unsure()
    end(false)
    return steps
}

/** The index of the first word at or after `i` that is neither a flag nor a flag's value; -1 past a flag not known. */
private fun skipFlags(words: List<String>, startIndex: Int, rules: FlagRules): Int {
    var i = startIndex
    while (i < words.size && words[i].startsWith("-")) {
        val w = words[i]
        when {
            rules.takesValue.matches(w) -> i += 2
            rules.alone.matches(w) -> i += 1
            else -> return -1
        }
    }
    return i
}

/** A step's words from its program on: assignments and `sudo`, `env -u X`, `timeout 60`… dropped. */
private fun unwrap(words: List<String>): List<String> {
    var i = 0
    while (i < words.size) {
        if (ASSIGNMENT.containsMatchIn(words[i])) {
            i += 1
            continue
        }
        val wrapper = basename(words[i])
        val flags = WRAPPERS[wrapper] ?: break
        // `command -v rm` only looks it up.
        if (wrapper == "command" && COMMAND_LOOKUP_FLAG.matches(words.getOrNull(i + 1) ?: "")) return emptyList()
        i = skipFlags(words, i + 1, flags)
        if (i < 0) unsure()
        if (wrapper == "timeout") i += 1
    }
    return if (i >= words.size) emptyList() else words.subList(i, words.size)
}

/** "Read a.ts" when one file is named, "Read files" otherwise. */
private fun onFile(verb: String, files: List<String>): String {
    val file = files.firstOrNull()
    return if (files.size == 1 && file != null && FILE_SAFE.matches(file) && HAS_LETTER.containsMatchIn(file)) {
        "$verb ${basename(file)}"
    } else {
        "$verb files"
    }
}

/** The first words of `args` that read as a subcommand, at most `max`. */
private fun subcommand(args: List<String>, max: Int): List<String> {
    val end = args.indexOfFirst { !PLAIN_WORD.matches(it) }
    val limit = minOf(max, if (end < 0) args.size else end)
    return args.subList(0, limit)
}

/** A script's file name; an `index.js` gets the folder or the subcommand that tells it from another. */
private fun scriptName(path: String, args: List<String>): String {
    val parts = path.split('/').filter { it.isNotEmpty() && it != "." }.toMutableList()
    val file = if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex) else path
    if (!GENERIC_SCRIPT.matches(file)) return file
    val folder = parts.asReversed().firstOrNull { FOLDER_SAFE.matches(it) && !SKIP_FOLDER.matches(it) }
    return if (folder != null) "$folder/$file" else (listOf(file) + subcommand(args, 2)).joinToString(" ")
}

private data class SedInfo(val edits: Boolean, val reads: Boolean, val files: List<String>)

/** What `sed` does: edits files, only reads them (the names after its script), or something this cannot tell. */
private fun sedOf(args: List<String>): SedInfo {
    val scripts = mutableListOf<String>()
    val operands = mutableListOf<String>()
    var known = true
    var i = 0
    while (i < args.size) {
        val a = args[i]
        when {
            a == "-e" -> {
                i += 1
                scripts += args.getOrNull(i) ?: ""
            }
            !a.startsWith("-") -> operands += a
            !SED_SAFE_FLAG.matches(a) -> known = false
        }
        i += 1
    }
    if (scripts.isEmpty()) {
        scripts += if (operands.isNotEmpty()) operands.removeAt(0) else ""
    }
    val edits = args.any { WRITES.getValue("sed").containsMatchIn(it) }
    val reads = known && scripts.all { s -> s.split(';', '\n').all { SED_READS.matches(it) } }
    return SedInfo(edits, reads, operands)
}

/** Whether `curl` or `wget` saves what it gets; `out` and `named` are its flags for a given file and for the URL's own name. */
private fun savesFile(args: List<String>, out: Regex, named: Regex?): Boolean =
    args.indices.any { i ->
        val a = args[i]
        val given = out.matchEntire(a)
        val file = if (given != null) {
            given.groupValues[1].ifEmpty { args.getOrNull(i + 1)?.ifEmpty { null } ?: "-" }
        } else {
            null
        }
        if (file != null) file != "-" && !NO_FILE.matches(file) else named?.matches(a) == true
    }

/** What the step's program does; nothing when that is not worth naming. */
private fun titlesOfProgram(initialStep: Step, depth: Int): List<String> {
    var step = initialStep
    while (true) {
        val words = unwrap(step.words.map(::dequote))
        if (words.isEmpty()) return emptyList()
        val program = basename(words[0])
        val args = words.subList(1, words.size)
        val operands = args.filter { !it.startsWith("-") }
        if (program in SILENT) return emptyList()
        if (program == "source" || program == ".") {
            val target = args.firstOrNull()
            return if (ACTIVATE_SCRIPT.containsMatchIn(target ?: "")) emptyList() else listOf("Run ${basename(target ?: "a script")}")
        }
        if (!PROGRAM_SAFE.matches(program) || UNSAFE_BUILTIN.matches(program)) unsure()
        val tells = args.any { ONLY_TELLS.matches(it) }
        // After `--` a word with a dash is a file or a pattern; the programs read by their operands below would take it for a flag.
        val byOperands = program in FILTERS || program in SIMPLE || BY_OPERANDS_EXTRA.matches(program)
        val dashDash = args.indexOf("--")
        if (byOperands && dashDash >= 0 && args.subList(dashDash + 1, args.size).any { it.startsWith("-") }) unsure()
        if (program == "tee" || program == "sponge") {
            if ("-" in args) unsure()
            val files = operands.filter { !NO_FILE.matches(it) }
            return if (files.isNotEmpty()) listOf(onFile("Write", files)) else emptyList()
        }
        val sed = if (program == "sed") sedOf(args) else null
        if (sed?.edits == true) return listOf(onFile("Edit", sed.files))
        // It writes or runs something in a way this does not read: not "Read", and not a bare "Run sort" either.
        val writes = if (sed != null) {
            !sed.reads
        } else {
            val writePattern = WRITES[program]
            (writePattern != null && args.any { writePattern.containsMatchIn(it) }) ||
                (program == "uniq" && args.count { it == "-" || !UNIQ_NON_FILE.containsMatchIn(it) } > 1)
        }
        if (writes) unsure()
        // `| grep` only filters; `| xargs grep` searches.
        if (step.piped && words.size == step.words.size && program in FILTERS) return emptyList()
        if (byOperands && tells) return listOf("Run $program")
        if (!tells && TEST_RUN.containsMatchIn((listOf(program) + args).joinToString(" "))) return listOf("Run tests")

        if (program == "git") {
            var i = 0
            while (i < args.size && args[i].startsWith("-")) {
                i += if (GIT_VALUE_FLAG.matches(args[i])) 2 else 1
            }
            val sub = args.getOrNull(i)
            if (sub == null || !PLAIN_WORD.matches(sub)) return listOf("Run git")
            val rest = args.subList(i + 1, args.size)
            val known = GIT_FLAGS[sub]
            val plain = "--help" !in rest && (known == null || rest.all { !it.startsWith("-") || known.matches(it) })
            // `git push origin :old` deletes too.
            if (sub == "push" && (!plain || rest.any { GIT_PUSH_DELETE_REF.containsMatchIn(it) })) unsure()
            return listOf((if (plain) GIT[sub] else null) ?: "Run git $sub")
        }
        if (SEARCH_TOOL.matches(program)) {
            val pattern = operands.firstOrNull() ?: ""
            return listOf(if (SEARCH_PATTERN_SAFE.matches(pattern)) "Search for $pattern" else "Search files")
        }
        if (READ_TOOL.matches(program)) {
            val files = sed?.files ?: if (program == "head" || program == "tail") operands.filter { !COUNT_ARG.matches(it) } else operands
            return if (files.isNotEmpty()) listOf(onFile("Read", files)) else emptyList()
        }
        if (program == "ls") return listOf(if (operands.isEmpty()) "List files" else onFile("List", operands))
        if (program == "find" && "-delete" in args) return listOf("Delete files")
        if (program == "curl" && savesFile(args, CURL_OUT, CURL_NAMED)) return listOf("Download files")
        if (program == "wget" && !tells && "--spider" !in args) {
            if (args.none { WGET_OUT.matches(it) } || savesFile(args, WGET_OUT, null)) return listOf("Download files")
        }
        val simple = SIMPLE[program.lowercase()]
        if (simple != null) return listOf(simple)
        if ((program == "uv" && args.firstOrNull() == "run") || program == "npx" || program == "bunx") {
            val at = skipFlags(args, if (program == "uv") 1 else 0, RUNNER_FLAGS)
            if (at >= 0 && at < args.size) {
                step = Step(args.subList(at, args.size).toMutableList(), piped = false, outs = mutableListOf())
                continue
            }
        }
        if (program in SHELLS) {
            // `bash -lc "…"` is how Codex sends every command: name what is inside.
            val c = args.indexOfFirst { SHELL_C_FLAG.matches(it) }
            if (c >= 0 && depth > 0) unsure()
            val inner = args.getOrNull(c + 1)
            if (c >= 0 && !inner.isNullOrEmpty() && (0 until c).all { idx -> args[idx].startsWith("-") || args.getOrNull(idx - 1) == "-o" }) {
                return titlesOf(inner, depth + 1)
            }
        }
        if (program in INTERPRETERS) {
            val at = args.indexOfFirst { !it.startsWith("-") }
            val script = if (at >= 0) args[at] else ""
            val inline = args.isEmpty() || INTERPRETER_INLINE.matches(args[0])
            if (!inline && SCRIPT_FILE.matches(script)) {
                return listOf("Run ${scriptName(script, args.subList(at + 1, args.size))}")
            }
            if (inline) return listOf("Run a $program script")
        }
        return listOf((listOf("Run", program) + subcommand(args, SUBCOMMANDS[program] ?: 0)).joinToString(" "))
    }
}

private fun titlesOf(command: String, depth: Int): List<String> =
    stepsOf(codeOf(command)).flatMap { step ->
        val titles = titlesOfProgram(step, depth)
        val outs = step.outs.map(::dequote).filter { !NO_FILE.matches(it) }
        if (outs.isNotEmpty()) titles.filter { !READS.containsMatchIn(it) } + onFile("Write", outs) else titles
    }

private fun lowerFirst(s: String): String =
    if (s.isEmpty()) s else s[0].lowercaseChar() + s.substring(1)

/** What to call [command] when the AI gave it no description; null when no step is worth naming (`cd src`). */
fun commandTitle(command: String): String? {
    if (command.length > MAX_COMMAND) return null
    val titles = try {
        titlesOf(command, 0).distinct().toMutableList()
    } catch (_: Exception) {
        // `unsure`, or text this reader trips over: the card is drawn without a title either way.
        return null
    } catch (_: StackOverflowError) {
        return null
    }
    if (titles.size > 2) {
        // "… and 2 more" must not be where the delete is.
        fun rank(t: String): Int {
            val at = CHANGES.indexOfFirst { it.containsMatchIn(t) }
            return if (at < 0) CHANGES.size else at
        }
        titles.sortBy(::rank)
    }
    val first = titles.getOrNull(0) ?: return null
    val second = titles.getOrNull(1) ?: return first
    return if (titles.size == 2) {
        "$first and ${lowerFirst(second)}"
    } else {
        "$first, ${lowerFirst(second)} and ${titles.size - 2} more"
    }
}
