package com.jeffarese.rexmobile.terminal

/**
 * A shell/terminal command detected on the visible screen, ready for one-tap copy.
 * [command] is the clean copyable text (without prompt sigils like `$ ` or box borders).
 */
data class DetectedCommand(
    val command: String,
    val source: Source = Source.LINE,
) {
    enum class Source { CODE_BLOCK, INLINE, LINE }
}

/**
 * Finds commands the visible text asks the user to run, newest first, without duplicates.
 * Terminal rows have no author information, so a command alone is never sufficient.
 */
object CommandDetector {
    /** Leading box-drawing / agent quote prefixes stripped when reading indented or boxed commands. */
    private val BOX_PREFIX = Regex("""^[\s│┃┆┇┊┋⎿└├┌╭╰•●⏺◦▸▹►▶]+""")

    /** Shell prompt prefixes: `$ cmd`, `% cmd`, `user@host:~/dir$ cmd`, `❯ cmd`, `➜ cmd`. */
    private val USER_HOST_PROMPT = Regex("""^[\w.\-]+@[\w.\-]+:[^\s$#%]*\s*[$#%]\s+(\S.*)$""")
    private val SIMPLE_PROMPT = Regex("""^\s*([$%❯➜])\s+(\S.*)$""")

    /** Numbered menu option like `1. Yes` or `2) Allow` (must NOT be mistaken for a command after `❯`). */
    private val MENU_OPTION = Regex("""^\d{1,2}[.)]\s""")

    /** Backticked command snippets inside agent text. */
    private val BACKTICK_CMD = Regex("""`([^`\n]{2,240})`""")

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

    // Match an instruction at a clause boundary. A mention such as "I ran", "don't run",
    // "the script will run", or "npm run" never supplies the required verb.
    private val INSTRUCTION = Regex(
        """(?:^|[.!?,;]\s+)(?:(?:then|now|first|next|finally)\s+)?""" +
            """(?:(?:can|could|would) you |you (?:can|should|need to|must) |you'll need to |puedes )?""" +
            """(?:please )?(?:run|execute|try(?: running)?|paste|copy and paste|ejecuta|prueba|pega)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val INTRO = Regex(
        """(?:(?:this|these|the following|the next|este|estos|lo siguiente)(?: (?:exact )?(?:shell )?(?:commands?|comandos?|lines?|steps?|snippet|script))?)?""" +
            """(?:\s*(?:on|in|from|into|inside|en) [^:`]{1,60})?\s*[:：]?""",
        RegexOption.IGNORE_CASE,
    )
    private val EXAMPLE = Regex("""\b(?:example\b|e\.g\.|por ejemplo\b)""", RegexOption.IGNORE_CASE)
    private val MULTIPLE = Regex("""\b(?:these|commands|lines|steps|estos|comandos)\b""", RegexOption.IGNORE_CASE)
    private val STEP = Regex("""^(?:[-*]|\d{1,2}[.)])\s+""")
    private val MORE_INLINE = Regex("""^\s*(?:,|and then|and|then|y)\s*""", RegexOption.IGNORE_CASE)

    /** Only the command attached to an instruction is eligible. Never search ahead through output. */
    fun findCommands(lines: List<String>, columns: Int = 80, max: Int = 8): List<DetectedCommand> {
        val found = LinkedHashMap<String, DetectedCommand>()
        fun record(raw: String, source: DetectedCommand.Source): Boolean {
            val text = raw.trim()
            val command = SIMPLE_PROMPT.matchEntire(text)?.groupValues?.get(2) ?: text
            if (command.endsWith('\\') || !looksLikeCommand(command)) return false
            found.remove(command)
            found[command] = DetectedCommand(command, source)
            return true
        }

        var row = 0
        while (row < lines.size) {
            val raw = lines[row]
            val line = STEP.replaceFirst(stripBoxPrefix(raw).trim().replace('\u00a0', ' '), "")
            val start = row++
            // An example can itself contain text such as "Run this:". Skip its entire body.
            if (FENCE_OPEN.matches(line)) {
                row = fenceEnd(lines, row) + 1
                continue
            }
            if (raw.trimStart().startsWith("⎿") || line.startsWith('❯') || line.startsWith('›') ||
                SIMPLE_PROMPT.matches(line) || USER_HOST_PROMPT.matches(line) || isNoise(line)) continue
            val request = INSTRUCTION.find(line) ?: continue
            if (EXAMPLE.containsMatchIn(line.substring(0, request.range.first))) continue
            val tail = line.substring(request.range.last + 1).trim()
            val intro = tail.substringBefore('`').trim()
            if (!INTRO.matches(intro)) {
                // Markdown is often rendered without backticks by the terminal.
                val (command, end) = joinContinuations(lines, start, tail.removePrefix(":").trim(), columns)
                val plain = if (command.endsWith(" .") || command.endsWith("..")) command else command.removeSuffix(".")
                if (record(plain, DetectedCommand.Source.LINE)) row = end + 1
                continue
            }

            if ('`' in tail) {
                var rest = tail.substring(tail.indexOf('`'))
                while (true) {
                    val match = BACKTICK_CMD.matchAt(rest, 0) ?: break
                    if (!record(match.groupValues[1], DetectedCommand.Source.INLINE)) break
                    rest = rest.substring(match.range.last + 1)
                    val separator = MORE_INLINE.find(rest) ?: break
                    rest = rest.substring(separator.range.last + 1)
                }
                continue
            }

            // Allow one paragraph break before an adjacent block or rendered command.
            if (lines.getOrNull(row)?.isBlank() == true) row++
            if (row >= lines.size) break
            val next = stripBoxPrefix(lines[row]).trim()
            val fence = FENCE_OPEN.matchEntire(next)
            if (fence != null) {
                val end = fenceEnd(lines, row + 1)
                if (end < lines.size && fence.groupValues[1].lowercase() in SHELL_FENCE_LANGS) {
                    var i = row + 1
                    while (i < end) {
                        val part = stripBoxPrefix(lines[i]).trim()
                        if (part.isBlank() || part.startsWith('#')) {
                            i++
                            continue
                        }
                        val (command, last) = joinContinuations(lines, i, part, columns)
                        if (!record(command, DetectedCommand.Source.CODE_BLOCK)) break
                        i = last + 1
                    }
                }
                row = end + 1
            } else {
                val multiple = MULTIPLE.containsMatchIn(intro)
                do {
                    val part = STEP.replaceFirst(stripBoxPrefix(lines[row]).trim(), "")
                    if (part.startsWith('❯') || lines[row].trimStart().startsWith("⎿")) break
                    val (command, last) = joinContinuations(lines, row, part, columns)
                    val quoted = BACKTICK_CMD.matchEntire(command)?.groupValues?.get(1)
                    if (!record(quoted ?: command, DetectedCommand.Source.LINE)) break
                    row = last + 1
                } while (multiple && row < lines.size)
            }
        }
        return found.values.toList().asReversed().take(max)
    }

    private fun fenceEnd(lines: List<String>, start: Int): Int =
        (start until lines.size).firstOrNull { FENCE_CLOSE.matches(stripBoxPrefix(lines[it])) } ?: lines.size

    private fun joinContinuations(
        lines: List<String>,
        startRow: Int,
        initial: String,
        columns: Int,
    ): Pair<String, Int> {
        val sb = StringBuilder(initial)
        var row = startRow
        var steps = 0
        while (row + 1 < lines.size && steps < 6) {
            val curStr = sb.toString().trimEnd()
            val nextRaw = lines[row + 1]
            val nextStripped = stripBoxPrefix(nextRaw).trim()
            if (nextStripped.isEmpty() || isNoise(nextStripped) || looksLikeNewEntry(nextStripped) ||
                nextRaw.trimStart().startsWith("⎿")) break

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
            if (columns >= 30 && curRawLen >= columns - 1 &&
                !looksLikeCommand(nextStripped) &&
                (nextStripped.startsWith('-') || nextStripped.startsWith('|') ||
                    curStr.endsWith('/') || curStr.endsWith('=') || curStr.endsWith('-'))) {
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

    /** An instruction still needs a recognizable command. A shell fence can contain output or code. */
    internal fun looksLikeCommand(candidate: String): Boolean {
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
            return isRunnablePath(tokens.first(), hasArguments = tokens.size > 1) && !looksLikeProse(withoutEnv)
        }

        val head = tokens.firstOrNull()?.lowercase() ?: return false
        // Reject capitalized words (prose sentences) unless preceded by ENV=.
        val rawFirst = withoutEnv.substringBefore(' ')
        if (rawFirst.firstOrNull()?.isUpperCase() == true && withoutEnv == s) return false

        // Strip leading `sudo` / `time` / `nohup` / `env` wrapper to validate the real command.
        val effectiveHead = if (head in setOf("sudo", "doas", "time", "nohup", "command", "exec") && tokens.size >= 2) {
            tokens.drop(1).firstOrNull { !it.startsWith('-') }?.lowercase() ?: head
        } else {
            head
        }

        if (head in STRONG_CLI || effectiveHead in STRONG_CLI) {
            return !looksLikeProse(withoutEnv)
        }

        return head in CONTEXTUAL_CLI && (hasShellSyntax(withoutEnv) ||
            head == "make" || head == "go" && tokens.getOrNull(1) in setOf("test", "build", "run")) &&
            !looksLikeProse(withoutEnv)
    }

    /**
     * Whether [path], the first word of a candidate, names something that runs rather than a file or
     * folder: a picture the user attached (`~/.local/state/rex/uploads/…/3861.png`) is no command.
     * A bare absolute or home path with no arguments must sit in a
     * `bin` folder or be a script, since a lone path is far more often a file being talked about.
     */
    private fun isRunnablePath(path: String, hasArguments: Boolean): Boolean {
        if (path.endsWith('/')) return false
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        val extension = if (dot > 0) name.substring(dot + 1).lowercase() else ""
        // `python3.12` and `node-20.1` carry a version, not a file type.
        val script = extension.isNotEmpty() && extension in RUNNABLE_EXTENSIONS
        if (extension.isNotEmpty() && !script && !extension.all { it.isDigit() }) return false
        if (hasArguments || path.startsWith("./") || path.startsWith("../")) return true
        return script || Regex("""/s?bin/""").containsMatchIn(path)
    }

    private fun hasShellSyntax(s: String): Boolean =
        Regex("""(\s--?[A-Za-z0-9]|&&|\|\||\| |>>?|<|\$\(|~\/|\./|\s/[A-Za-z0-9_.\-]+)""").containsMatchIn(s)

    private val PROSE_TAIL = Regex("""\s(?:and then|and paste|and send|to see|to check|in your|on your|which will|then run)\s""", RegexOption.IGNORE_CASE)

    private fun looksLikeProse(s: String): Boolean {
        // Avoid appending explanations when a terminal renders inline commands without backticks.
        if (s.none { it == '\'' || it == '"' } && PROSE_TAIL.containsMatchIn(s)) return true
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
}
