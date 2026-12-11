package com.jeffarese.rexmobile.terminal

/**
 * A shell/terminal command detected on the visible screen, ready for one-tap copy.
 * [command] is the clean copyable text (without prompt sigils like `$ ` or box borders).
 */
data class DetectedCommand(
    val command: String,
    val source: Source = Source.LINE,
) {
    enum class Source { PROMPT, CODE_BLOCK, TOOL_CALL, INLINE, LINE }

    /**
     * A command that has already run: typed after a shell prompt, or an agent's tool call. Still worth
     * copying from the list of every command, but not worth a pill that pops up on its own.
     */
    val ran: Boolean get() = source == Source.PROMPT || source == Source.TOOL_CALL
}

/**
 * Finds copyable terminal commands in a terminal's visible lines, newest (bottom-most) first,
 * without duplicates. Designed for high precision so prose, agent status lines, and menu options
 * never trigger false positives.
 */
object CommandDetector {
    /** Leading box-drawing / agent quote prefixes stripped when reading indented or boxed commands. */
    private val BOX_PREFIX = Regex("""^[\s│┃┆┇┊┋⎿└├┌╭╰•●◦▸▹►▶]+""")

    /** Shell prompt prefixes: `$ cmd`, `% cmd`, `user@host:~/dir$ cmd`, `❯ cmd`, `➜ cmd`. */
    private val USER_HOST_PROMPT = Regex("""^[\w.\-]+@[\w.\-]+:[^\s$#%]*\s*[$#%]\s+(\S.*)$""")
    private val SIMPLE_PROMPT = Regex("""^\s*([$%❯➜])\s+(\S.*)$""")
    private val ROOT_PROMPT = Regex("""^\s*#\s+(\S.*)$""")

    /** Agent tool callouts like `Bash(git status)` or `● Bash(npm test)`. */
    private val BASH_CALL = Regex("""(?:^|\s)Bash\((.+)\)\s*$""")

    /** Numbered menu option like `1. Yes` or `2) Allow` (must NOT be mistaken for a command after `❯`). */
    private val MENU_OPTION = Regex("""^\d{1,2}[.)]\s""")

    /** Backticked command snippets inside agent text. */
    private val BACKTICK_CMD = Regex("""`([^`\n]{3,240})`""")

    /** Leading environment variable assignments such as `FOO=bar BAZ="1 2" cmd`. */
    private val ENV_PREFIX = Regex("""^(?:[A-Za-z_][A-Za-z0-9_]*=(?:"[^"]*"|'[^']*'|[^\s]+)\s+)+""")

    /** Executable path like `./gradlew`, `../run.sh`, `~/bin/tool`, `/usr/bin/env`. */
    private val EXEC_PATH = Regex("""^(?:\./|\.\./|~/|/(?:usr|opt|bin|sbin|etc|var|home|Users|Applications|Library)/)[\w./\-+@]+(?:\s|$)""")

    /** Extensions of files a path can run as a program; any other extension (`.png`, `.md`, `.json`) is a file to open, not a command. */
    private val RUNNABLE_EXTENSIONS = setOf(
        "sh", "bash", "zsh", "fish", "command", "tool", "py", "rb", "pl", "js", "mjs", "cjs", "ts", "php", "lua", "kts",
        "exe", "bin", "run", "appimage",
    )

    /** Shell fence opening line. */
    private val FENCE_OPEN = Regex("""^\s*```([A-Za-z0-9_+-]*)\s*$""")
    private val FENCE_CLOSE = Regex("""^\s*```\s*$""")
    private val SHELL_FENCE_LANGS = setOf("", "sh", "bash", "zsh", "shell", "console", "fish", "terminal", "cmd", "ps1", "powershell")

    /**
     * Unambiguous CLI executables. Intentionally excludes common English verbs (`open`, `make`,
     * `go`, `cat`, `find`, `kill`, `watch`, `head`, `tail`, `sort`, `cut`, `read`, `set`, `run`,
     * `test`, `build`, `start`, `stop`) unless paired with shell syntax (flags `-x`, pipes `|`,
     * paths `/`, `&&`, etc.) so English prose never falsely matches.
     */
    private val STRONG_CLI = setOf(
        "sudo", "su", "doas",
        "git", "gh", "glab", "svn", "hg",
        "docker", "docker-compose", "podman", "kubectl", "k9s", "helm", "minikube", "kind",
        "npm", "npx", "pnpm", "pnpx", "yarn", "bun", "bunx", "deno", "node", "nvm", "fnm", "volta",
        "cargo", "rustc", "rustup", "clippy",
        "python", "python3", "pip", "pip3", "pipx", "uv", "uvx", "pytest", "poetry", "conda", "mamba", "ruff", "mypy",
        "brew", "apt", "apt-get", "dpkg", "dnf", "yum", "pacman", "apk", "snap", "flatpak", "nix", "mise", "asdf",
        "ssh", "scp", "sftp", "rsync", "ssh-keygen", "ssh-copy-id", "ssh-add", "mosh",
        "curl", "wget", "http", "xh", "dig", "nslookup", "ping", "traceroute", "nc", "ncat", "nmap", "lsof", "ss", "netstat",
        "tailscale", "wireguard", "wg",
        "rex", "hc", "herdr", "herdr-core",
        "adb", "fastboot", "emulator", "sdkmanager", "avdmanager", "bundletool", "apksigner", "keytool",
        "gradle", "gradlew", "mvn", "mvnw", "bazel", "buck2", "cmake", "ninja", "meson", "gcc", "g++", "clang", "lldb", "gdb",
        "swift", "xcodebuild", "xcrun", "pod", "fastlane",
        "ruby", "gem", "bundle", "rails", "rake",
        "php", "composer", "artisan",
        "java", "javac", "jar", "kotlin", "kotlinc",
        "dotnet", "elixir", "mix", "iex", "erl", "zig", "odin",
        "terraform", "tofu", "pulumi", "ansible", "ansible-playbook", "vagrant", "packer",
        "gcloud", "gsutil", "aws", "az", "fly", "flyctl", "vercel", "netlify", "wrangler", "railway", "heroku", "doctl", "stripe",
        "psql", "mysql", "mariadb", "sqlite3", "mongosh", "redis-cli", "pg_dump", "pg_restore",
        "systemctl", "journalctl", "launchctl", "service", "crontab", "pm2", "supervisorctl",
        "tmux", "zellij", "screen",
        "claude", "codex", "opencode", "aider", "amp", "gemini", "ollama", "mlx_lm",
        "tar", "unzip", "zip", "gzip", "gunzip", "zstd", "7z", "jq", "yq", "rg", "fd", "fzf", "sed", "awk", "grep", "egrep", "xargs", "tee",
        "chmod", "chown", "ln", "mkdir", "rmdir", "rm", "cp", "mv", "touch", "ls", "ll", "cd", "pwd", "export", "unset", "source", "alias",
        "vim", "nvim", "vi", "nano", "emacs", "hx", "code", "cursor",
        "ffmpeg", "ffprobe", "magick", "convert", "sox", "yt-dlp",
        "killall", "pkill", "pgrep", "ps", "top", "htop", "btop", "df", "du", "free", "uname", "whoami", "id", "env", "printenv", "which", "whereis", "pbcopy", "pbpaste",
        "bash", "zsh", "sh", "fish",
    )

    /** Ambiguous English-word binaries that only count when accompanied by shell flags/paths/operators. */
    private val CONTEXTUAL_CLI = setOf(
        "go", "make", "open", "cat", "find", "kill", "watch", "head", "tail", "sort", "uniq", "wc", "diff", "patch", "echo", "printf", "test", "tree", "file", "stat",
    )

    /** Claude/TUI chrome lines that must never be treated as commands. */
    private val NOISE_PATTERNS = listOf(
        Regex("""esc to interrupt""", RegexOption.IGNORE_CASE),
        Regex("""\? for shortcuts""", RegexOption.IGNORE_CASE),
        Regex("""shift\+tab""", RegexOption.IGNORE_CASE),
        Regex("""bypass permissions""", RegexOption.IGNORE_CASE),
        Regex("""accept edits""", RegexOption.IGNORE_CASE),
        Regex("""plan mode""", RegexOption.IGNORE_CASE),
        Regex("""^[─━═┄┅┈┉]+$"""),
    )

    /**
     * Scans visible [lines] (top to bottom) and returns detected commands, newest (bottom-most) first.
     */
    fun findCommands(lines: List<String>, columns: Int = 80, max: Int = 8): List<DetectedCommand> {
        if (lines.isEmpty()) return emptyList()
        val found = LinkedHashMap<String, DetectedCommand>()

        fun record(raw: String, source: DetectedCommand.Source) {
            val cleaned = cleanCommand(raw) ?: return
            // Move to end so bottom-most occurrence is newest.
            found.remove(cleaned)
            found[cleaned] = DetectedCommand(cleaned, source)
        }

        // Track fenced code blocks first so we don't double-parse their lines.
        val consumed = BooleanArray(lines.size)
        var i = 0
        while (i < lines.size) {
            val rawLine = lines[i]
            val stripped = stripBoxPrefix(rawLine)
            val fence = FENCE_OPEN.matchEntire(stripped)
            if (fence != null) {
                val lang = fence.groupValues[1].lowercase()
                val closeIdx = ((i + 1) until lines.size).firstOrNull { FENCE_CLOSE.matches(stripBoxPrefix(lines[it])) }
                if (closeIdx != null) {
                    for (k in i..closeIdx) consumed[k] = true
                    if (lang in SHELL_FENCE_LANGS) {
                        val blockLines = ((i + 1) until closeIdx)
                            .map { stripBoxPrefix(lines[it]).trim() }
                            .filter { it.isNotEmpty() && !it.startsWith('#') }
                        extractBlockCommands(blockLines, explicitShell = lang.isNotEmpty()).forEach { cmd ->
                            record(cmd, DetectedCommand.Source.CODE_BLOCK)
                        }
                    }
                    i = closeIdx + 1
                    continue
                }
            }
            i++
        }

        // Scan remaining lines top-to-bottom.
        var row = 0
        while (row < lines.size) {
            if (consumed[row]) {
                row++
                continue
            }
            val raw = lines[row]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || isNoise(trimmed)) {
                row++
                continue
            }

            // 1. Agent Bash(...) tool callout
            val bashMatch = BASH_CALL.find(raw)
            if (bashMatch != null) {
                val cmd = bashMatch.groupValues[1].trim()
                if (looksLikeCommand(cmd, strict = false)) {
                    record(cmd, DetectedCommand.Source.TOOL_CALL)
                }
                row++
                continue
            }

            // 2. Shell prompt lines (`user@host:~$ cmd`, `$ cmd`, `% cmd`, `❯ cmd`, `➜ cmd`)
            val (promptCmd, nextRowAfterPrompt) = matchPromptLine(lines, row, columns)
            if (promptCmd != null) {
                record(promptCmd, DetectedCommand.Source.PROMPT)
                row = nextRowAfterPrompt
                continue
            }

            // 3. Standalone / boxed CLI command line (with backslash continuation or soft wrap)
            val stripped = stripBoxPrefix(raw).trim()
            if (stripped.isNotEmpty() && !isNoise(stripped)) {
                val (joined, endRow) = joinContinuations(lines, row, stripped, columns, consumed)
                if (looksLikeCommand(joined, strict = true)) {
                    record(joined, DetectedCommand.Source.LINE)
                    row = endRow + 1
                    continue
                }
            }

            // 4. Inline backticked commands on prose/instruction lines
            for (m in BACKTICK_CMD.findAll(raw)) {
                val candidate = m.groupValues[1].trim()
                if (looksLikeCommand(candidate, strict = true) && hasCommandArgumentsOrPath(candidate)) {
                    record(candidate, DetectedCommand.Source.INLINE)
                }
            }

            row++
        }

        return found.values.toList().asReversed().take(max)
    }

    private fun extractBlockCommands(blockLines: List<String>, explicitShell: Boolean): List<String> {
        if (blockLines.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var idx = 0
        while (idx < blockLines.size) {
            var line = blockLines[idx]
            // Strip leading `$ ` or `% ` inside shell code blocks.
            val prompt = SIMPLE_PROMPT.matchEntire(line)
            if (prompt != null) line = prompt.groupValues[2].trim()
            val sb = StringBuilder(line)
            while (sb.toString().trimEnd().endsWith('\\') && idx + 1 < blockLines.size) {
                val base = sb.toString().trimEnd().dropLast(1).trimEnd()
                sb.setLength(0)
                sb.append(base).append(' ').append(blockLines[++idx].trim())
            }
            val cmd = sb.toString().trim()
            if (cmd.isNotEmpty() && (explicitShell || looksLikeCommand(cmd, strict = false))) {
                out += cmd
            }
            idx++
        }
        // If an explicit shell block has 2..4 short lines that form a compound snippet, also keep them individually (newest last).
        return out
    }

    private fun matchPromptLine(lines: List<String>, row: Int, columns: Int): Pair<String?, Int> {
        val line = lines[row]
        // Do not match inside a Claude Code input box (bordered immediately above/below by a horizontal rule).
        if (isInsideInputBox(lines, row)) return null to row + 1

        val uh = USER_HOST_PROMPT.matchEntire(line.trim())
        if (uh != null) {
            val rest = uh.groupValues[1].trim()
            val (joined, endRow) = joinContinuations(lines, row, rest, columns, null)
            if (looksLikeCommand(joined, strict = false)) return joined to (endRow + 1)
        }

        val sp = SIMPLE_PROMPT.matchEntire(line)
        if (sp != null) {
            val sigil = sp.groupValues[1]
            val rest = sp.groupValues[2].trim()
            if (MENU_OPTION.containsMatchIn(rest)) return null to (row + 1)
            val (joined, endRow) = joinContinuations(lines, row, rest, columns, null)
            // `$` and `%` are strong shell prompts; `❯` and `➜` are used by Claude too, so require real CLI command syntax.
            val strict = sigil == "❯" || sigil == "➜"
            if (looksLikeCommand(joined, strict = strict)) return joined to (endRow + 1)
        }

        val rp = ROOT_PROMPT.matchEntire(line)
        if (rp != null) {
            val rest = rp.groupValues[1].trim()
            // Avoid markdown headings like `# Overview` or `# Setup guide`.
            if (looksLikeCommand(rest, strict = true) && hasCommandArgumentsOrPath(rest)) {
                val (joined, endRow) = joinContinuations(lines, row, rest, columns, null)
                return joined to (endRow + 1)
            }
        }

        return null to (row + 1)
    }

    private fun isInsideInputBox(lines: List<String>, row: Int): Boolean {
        val above = lines.getOrNull(row - 1)?.trim().orEmpty()
        val below = lines.getOrNull(row + 1)?.trim().orEmpty()
        val ruleAbove = above.length >= 10 && above.all { it == '─' || it == '━' }
        val ruleBelow = below.length >= 10 && below.all { it == '─' || it == '━' }
        return ruleAbove && ruleBelow
    }

    private fun joinContinuations(
        lines: List<String>,
        startRow: Int,
        initial: String,
        columns: Int,
        consumed: BooleanArray?,
    ): Pair<String, Int> {
        val sb = StringBuilder(initial)
        var row = startRow
        var steps = 0
        while (row + 1 < lines.size && steps < 6) {
            if (consumed != null && consumed[row + 1]) break
            val curStr = sb.toString().trimEnd()
            val nextRaw = lines[row + 1]
            val nextStripped = stripBoxPrefix(nextRaw).trim()
            if (nextStripped.isEmpty() || isNoise(nextStripped)) break

            if (curStr.endsWith('\\')) {
                val base = curStr.dropLast(1).trimEnd()
                sb.setLength(0)
                sb.append(base).append(' ').append(nextStripped)
                row++
                steps++
                continue
            }
            // Join soft-wrapped continuation when the raw line reached the terminal right edge.
            val curRawLen = lines[row].trimEnd().length
            if (columns >= 30 && curRawLen >= columns - 2 && !looksLikeNewEntry(nextRaw)) {
                val needsSpace = !curStr.endsWith('/') && !curStr.endsWith('-') && !curStr.endsWith('=') && !nextStripped.startsWith('/')
                if (needsSpace) sb.append(' ')
                sb.append(nextStripped)
                row++
                steps++
                continue
            }
            break
        }
        return sb.toString().trim() to row
    }

    private fun looksLikeNewEntry(rawLine: String): Boolean {
        val trimmed = rawLine.trim()
        return SIMPLE_PROMPT.matches(rawLine) || USER_HOST_PROMPT.matches(trimmed) || FENCE_OPEN.matches(trimmed)
    }

    private fun stripBoxPrefix(line: String): String = line.replace(BOX_PREFIX, "")

    private fun isNoise(text: String): Boolean = NOISE_PATTERNS.any { it.containsMatchIn(text) }

    /**
     * Decides if [candidate] looks like an executable terminal command rather than prose.
     * In [strict] mode (standalone unprompted lines), requires a recognized CLI binary or executable
     * path and rejects plain English sentences.
     */
    internal fun looksLikeCommand(candidate: String, strict: Boolean): Boolean {
        val s = candidate.trim()
        if (s.length < 2 || s.length > 600) return false
        if (s.startsWith("http://") || s.startsWith("https://")) return false
        if (MENU_OPTION.containsMatchIn(s)) return false
        if (isNoise(s)) return false

        // Strip leading env var assignments like `GOOS=linux go build`
        val withoutEnv = ENV_PREFIX.replaceFirst(s, "").trim()
        if (withoutEnv.isEmpty()) return false

        val tokens = withoutEnv.split(Regex("""\s+"""))

        if (EXEC_PATH.containsMatchIn(withoutEnv)) {
            return isRunnablePath(tokens.first(), hasArguments = tokens.size > 1, strict = strict) && !looksLikeProse(withoutEnv)
        }

        val head = tokens.firstOrNull()?.lowercase() ?: return false
        // Reject capitalized words (prose sentences) in strict mode unless preceded by ENV=.
        val rawFirst = withoutEnv.substringBefore(' ')
        if (strict && rawFirst.firstOrNull()?.isUpperCase() == true && withoutEnv == s) return false

        // Strip leading `sudo` / `time` / `nohup` / `env` wrapper to validate the real command.
        val effectiveHead = if (head in setOf("sudo", "doas", "time", "nohup", "command", "exec") && tokens.size >= 2) {
            tokens.drop(1).firstOrNull { !it.startsWith('-') }?.lowercase() ?: head
        } else {
            head
        }

        if (head in STRONG_CLI || effectiveHead in STRONG_CLI) {
            // Single bare word like `git` or `python` on a prose/table line isn't worth a copy button in strict mode.
            if (strict && tokens.size == 1 && !EXEC_PATH.containsMatchIn(withoutEnv)) return false
            // Reject prose that merely starts with a tool name, e.g., "Claude is waiting for input."
            if (looksLikeProse(withoutEnv)) return false
            return true
        }

        if (head in CONTEXTUAL_CLI) {
            return hasShellSyntax(withoutEnv) && !looksLikeProse(withoutEnv)
        }

        if (!strict) {
            // Under an explicit `$ ` prompt or shell code block, allow valid lower-case executable names.
            val validBin = Regex("""^[a-z0-9][a-z0-9._+-]{1,31}$""").matches(rawFirst)
            return validBin && !looksLikeProse(withoutEnv)
        }

        return false
    }

    /**
     * Whether [path], the first word of a candidate, names something that runs rather than a file or
     * folder: a picture the user attached (`~/.local/state/rex/uploads/…/3861.png`) is no command.
     * On a line of its own ([strict]), a bare absolute or home path with no arguments must sit in a
     * `bin` folder or be a script, since a lone path is far more often a file being talked about.
     */
    private fun isRunnablePath(path: String, hasArguments: Boolean, strict: Boolean): Boolean {
        if (path.endsWith('/')) return false
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        val extension = if (dot > 0) name.substring(dot + 1).lowercase() else ""
        // `python3.12` and `node-20.1` carry a version, not a file type.
        val script = extension.isNotEmpty() && extension in RUNNABLE_EXTENSIONS
        if (extension.isNotEmpty() && !script && !extension.all { it.isDigit() }) return false
        if (!strict || hasArguments || path.startsWith("./") || path.startsWith("../")) return true
        return script || Regex("""/s?bin/""").containsMatchIn(path)
    }

    private fun hasShellSyntax(s: String): Boolean =
        Regex("""(\s--?[A-Za-z0-9]|&&|\|\||\| |>>?|<|\$\(|~\/|\./|\s/[A-Za-z0-9_.\-]+)""").containsMatchIn(s)

    private fun hasCommandArgumentsOrPath(s: String): Boolean {
        val trimmed = ENV_PREFIX.replaceFirst(s.trim(), "").trim()
        return ' ' in trimmed || EXEC_PATH.containsMatchIn(trimmed)
    }

    private fun looksLikeProse(s: String): Boolean {
        // Sentence-ending punctuation without quotes/flags strongly indicates English prose.
        if (s.endsWith('.') && !Regex("""(\.\./|\./|\s\.\s*$|\.[a-z0-9]{1,5}$|\.\.\.$)""").containsMatchIn(s)) {
            if (!hasShellSyntax(s) && s.count { it == ' ' } >= 3) return true
        }
        // Common English verb phrases right after a binary name (e.g. "git is not installed", "claude will now...")
        val secondWord = s.split(Regex("""\s+""")).getOrNull(1)?.lowercase()
        if (secondWord in setOf("is", "was", "are", "were", "will", "would", "can", "could", "should", "has", "have", "had", "does", "doesn't", "didn't", "failed", "exited", "finished", "returned", "says", "said", "needs", "wants")) {
            return true
        }
        return false
    }

    private fun cleanCommand(raw: String): String? {
        val s = raw.trim().trim('`').trim()
        if (s.length < 2) return null
        return s
    }
}
