package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.ui.copyablePromptContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandDetectorTest {
    @Test
    fun detectsPromptPrefixedCommandsNewestFirst() {
        val lines = listOf(
            "jeff@studio:~/app\$ git status",
            "On branch main",
            "$ npm run build",
            "Built in 2.1s",
            "❯ ./gradlew :chompy:bundlePlay",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80).map { it.command }
        assertEquals(
            listOf("./gradlew :chompy:bundlePlay", "npm run build", "git status"),
            cmds,
        )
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
    fun detectsClaudeBashToolCallAndInlineBacktickCommands() {
        val lines = listOf(
            "● Bash(docker compose up -d)",
            "To inspect logs, run `kubectl logs -f deploy/api` in your shell.",
        )
        val cmds = CommandDetector.findCommands(lines, columns = 80).map { it.command }
        assertEquals(listOf("kubectl logs -f deploy/api", "docker compose up -d"), cmds)
    }

    @Test
    fun detectsStandaloneAndEnvPrefixedCommands() {
        val lines = listOf(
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
    fun marksCommandsThatAlreadyRan() {
        val lines = listOf(
            "$ curl -sS https://example.com/api/health | jq .",
            "{ \"ok\": true }",
            "● Bash(docker compose up -d)",
            "To follow the logs, run `docker compose logs -f api` in your shell.",
            "```bash",
            "npm run migrate",
            "```",
        )
        val byCommand = CommandDetector.findCommands(lines, columns = 80).associate { it.command to it.ran }
        assertEquals(
            mapOf(
                "curl -sS https://example.com/api/health | jq ." to true,
                "docker compose up -d" to true,
                "docker compose logs -f api" to false,
                "npm run migrate" to false,
            ),
            byCommand,
        )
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
