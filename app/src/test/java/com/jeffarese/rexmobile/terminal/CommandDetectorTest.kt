package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.ui.copyablePromptContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandDetectorTest {
    @Test
    fun ignoresShellHistoryAndUserInput() {
        val lines = listOf(
            "jeff@studio:~/app\$ git status",
            "On branch main",
            "$ npm run build",
            "Built in 2.1s",
            "❯ ./gradlew :chompy:bundlePlay",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80).map { it.command }
        assertTrue(cmds.isEmpty())
    }

    @Test
    fun detectsFencedShellBlocksAndBackslashContinuations() {
        val lines = listOf(
            "Run this on your Mac:",
            "```bash",
            "# install deps",
            "curl -fsSL https://example.com/install.sh \\",
            "  | sh -s -- --yes",
            "```",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80).map { it.command }
        assertEquals(listOf("curl -fsSL https://example.com/install.sh | sh -s -- --yes"), cmds)
    }

    @Test
    fun offersOnlyTheRequestedInlineCommand() {
        val lines = listOf(
            "● Bash(docker compose up -d)",
            "To inspect logs, run `kubectl logs -f deploy/api` in your shell.",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80).map { it.command }
        assertEquals(listOf("kubectl logs -f deploy/api"), cmds)
    }

    @Test
    fun detectsRequestedSequenceNewestFirst() {
        val lines = listOf(
            "Please run these commands:",
            "",
            "  JAVA_HOME=/opt/jdk ./gradlew test",
            "  sudo systemctl restart nginx",
            "  go test ./...",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80).map { it.command }
        assertEquals(
            listOf("go test ./...", "sudo systemctl restart nginx", "JAVA_HOME=/opt/jdk ./gradlew test"),
            cmds,
        )
    }

    @Test
    fun rejectsProseMenusMarkdownHeadingsAndClaudeChrome() {
        val lines = listOf(
            "# Installation guide",
            "Claude is waiting for input.",
            "git is not installed on this machine.",
            "Make sure everything looks right before deploying.",
            "Open the settings screen to configure your host.",
            "❯ 1. Yes",
            "  2. No",
            "────────────────────────────────────────",
            "❯ git status",
            "────────────────────────────────────────",
            "  ? for shortcuts · esc to interrupt · plan mode",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80)
        assertTrue("expected no false positives, got $cmds", cmds.isEmpty())
    }

    @Test
    fun rejectsPathsToFilesAndFolders() {
        val lines = listOf(
            "Run these:",
            "/home/manu/.local/state/rex/uploads/3057237/b6e2ee4a/3861.png min order should be set - but don't see ui, can you fix? 400",
            "  ~/Downloads/IMG_20261211_125950.jpg",
            "  /Users/jeff/code/app/",
            "  /etc/hosts",
            "  ~/.zshrc",
            "Saved the report to `~/reports/weekly-summary.md` for you.",
            "$ ~/Pictures/screenshot.png",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 200)
        assertTrue("expected no commands, got $cmds", cmds.isEmpty())
    }

    @Test
    fun keepsPathsThatRun() {
        val lines = listOf(
            "Run these:",
            "  ~/bin/deploy",
            "  /usr/local/bin/rex-sync",
            "  ./configure",
            "  ~/scripts/setup.sh",
            "  /usr/bin/python3.12 -m venv .venv",
            "  ~/code/app/tools/release --dry-run",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80).map { it.command }
        assertEquals(
            listOf(
                "~/code/app/tools/release --dry-run",
                "/usr/bin/python3.12 -m venv .venv",
                "~/scripts/setup.sh",
                "./configure",
                "/usr/local/bin/rex-sync",
                "~/bin/deploy",
            ),
            cmds,
        )
    }

    @Test
    fun ignoresExamplesReportsToolOutputAndNegatedRequests() {
        val lines = listOf(
            "● Bash(docker compose up -d)",
            "⎿  Run `npm test`",
            "• Ran git status",
            "  npm run build",
            "  ./gradlew test",
            "  sudo systemctl restart nginx",
            "I ran `git diff` and `npm test` passed.",
            "I will run `npm install`.",
            "Do not run `npm run reset`.",
            "Don't run this:",
            "git clean -fd",
            "For example, run `npm ci`.",
            "Run git status and paste the output here.",
            "Example:",
            "```bash",
            "npm run migrate",
            "```",
            "```text",
            "Run `git log`",
            "```",
            "❯ Can you run `npm ci`?",
            "› Please run `git push`",
        )
        assertEquals(emptyList<DetectedCommand>(), CommandDetector.findCommands(lines))
    }

    @Test
    fun scopesEachRequestToItsOwnCommandAndPreservesOrder() {
        val lines = listOf(
            "● Run `git status` to see why `npm test` failed.",
            "Run this on your Mac:",
            "```sh",
            "$ brew install jq",
            "```",
            "npm run build",
            "Could you please run `git status`?",
            "• Now execute:",
            "  ./gradlew test",
            "  git diff",
        )
        assertEquals(listOf("./gradlew test", "git status", "brew install jq"),
            CommandDetector.findCommands(lines).map { it.command })
    }

    @Test
    fun doesNotCarryInstructionsPastProseOrIntoCodeAndOutput() {
        for (body in listOf(
            listOf("Here's why:", "git push"),
            listOf("", "", "git push"),
            listOf("```kotlin", "git push", "```"),
            listOf("```bash", "const x = 1", "git push", "```"),
            listOf("```bash", "git push"),
            listOf("● Bash(git push)"),
            listOf("⎿  git push"),
            listOf("❯ git push"),
            listOf("~/Downloads/screenshot.png"),
            listOf("git push " + '\\'),
        )) {
            assertTrue(body.toString(), CommandDetector.findCommands(listOf("Run:") + body).isEmpty())
        }
    }

    @Test
    fun handlesClaudeResponseMarkersButSkipsItsInputAndToolRows() {
        val lines = listOf(
            "❯ Run `git push`",
            "⏺ Bash(git status)",
            "  ⎿  Run `npm test`",
            "⏺ Run this exact command:",
            "  git diff",
            "⏺ Please run `ls`",
        )
        assertEquals(listOf("ls", "git diff"), CommandDetector.findCommands(lines).map { it.command })
    }

    @Test
    fun keepsBareCommandsAndDotArgumentsIntact() {
        val lines = listOf("Run `pwd`", "Run git add .", "Run `make test` and then `go test`")
        assertEquals(listOf("go test", "make test", "git add .", "pwd"),
            CommandDetector.findCommands(lines).map { it.command })
    }

    @Test
    fun handlesRenderedAndNumberedInstructions() {
        val lines = listOf("1. Run npm ci", "2. Then run: npm test", "Ejecuta `git status`.")
        assertEquals(listOf("git status", "npm test", "npm ci"),
            CommandDetector.findCommands(lines).map { it.command })
    }

    @Test
    fun ignoresInstructionsTypedInMultilineInputBox() {
        val rule = "─".repeat(40)
        val info = ScreenReader.read(listOf(rule, "❯ Look at this", "  Run `git push`", rule, ""), cursorRow = 2)
        assertTrue(info.detectedCommands.isEmpty())
    }

    @Test
    fun fileEditsAndTruncatedCommandsHaveNoCopyAction() {
        assertEquals("", copyablePromptContext(listOf("Create file", "build.sh", "1 npm test")))
        assertEquals("", copyablePromptContext(listOf("Edit file", "app.kt", "10 + val a = 1")))
        assertEquals("", copyablePromptContext(listOf("Bash command", "npm run build", "…")))
        assertEquals("", copyablePromptContext(listOf("Bash command")))
    }

    @Test
    fun screenReaderExposesDetectedCommandsInScreenInfo() {
        val lines = listOf(
            "Everything is ready. Run:",
            "  brew install ffmpeg",
            "",
        )
        val info = ScreenReader.read(lines, cursorRow = 2)
        assertEquals(listOf("brew install ffmpeg"), info.detectedCommands.map { it.command })
    }

    @Test
    fun copyablePromptContextStripsBashCommandHeader() {
        assertEquals(
            "git push origin main",
            copyablePromptContext(listOf("Bash command", "  git push origin main  ")),
        )
        assertEquals(
            "npm test",
            copyablePromptContext(listOf("npm test")),
        )
    }
}
