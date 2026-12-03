package com.jeffarese.rexmobile.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import com.jeffarese.rexmobile.rex.RemoteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileBrowserTest {
    private val c = syntaxColors(dark = true)

    /** The colour of the text [word] starts in, in [line]. */
    private fun AnnotatedString.colorOf(word: String): Color? {
        val at = text.indexOf(word).also { require(it >= 0) { "$word not in $text" } }
        return spanStyles.lastOrNull { at >= it.start && at < it.end }?.item?.color
    }

    @Test
    fun coloursKotlin() {
        val (code, comment) = highlight("    val s = Foo.bar(\"hi\", 42) @Deprecated\n// done", langOf("A.kt"), c)
        assertTrue("keeps the indent on a wrap", code.text.startsWith("    val"))
        assertEquals(c.keyword, code.colorOf("val"))
        assertEquals(c.type, code.colorOf("Foo"))
        assertEquals(c.function, code.colorOf("bar"))
        assertEquals(c.string, code.colorOf("\"hi\""))
        assertEquals(c.number, code.colorOf("42"))
        assertEquals(c.annotation, code.colorOf("@Deprecated"))
        assertNull(code.colorOf("s ="))
        assertEquals(c.comment, comment.colorOf("// done"))
    }

    @Test
    fun aBlockCommentRunsOverLines() {
        val lines = highlight("a /* one\ntwo */ var", langOf("x.js"), c)
        assertEquals(c.comment, lines[1].colorOf("two"))
        assertEquals(c.comment, lines[0].colorOf("/* one"))
        assertEquals("code after the comment ends", c.keyword, lines[1].colorOf("var"))
    }

    @Test
    fun keysInJsonAndYaml() {
        val (json) = highlight("{\"name\": \"chompy\"}", langOf("package.json"), c)
        assertEquals(c.key, json.colorOf("\"name\""))
        assertEquals(c.string, json.colorOf("\"chompy\""))
        val (yaml) = highlight("runs-on: ubuntu # ci", langOf("ci.yml"), c)
        assertEquals(c.key, yaml.colorOf("runs-on"))
        assertEquals(c.comment, yaml.colorOf("# ci"))
    }

    @Test
    fun keywordsBelongToTheirLanguage() {
        // "map" and "data" are keywords in Go and Kotlin, not in Python.
        val (py) = highlight("data = map(f)", langOf("x.py"), c)
        assertNull(py.colorOf("data"))
        assertEquals(c.function, py.colorOf("map"))
        val (sql) = highlight("SELECT id FROM t", langOf("q.sql"), c)
        assertEquals(c.keyword, sql.colorOf("SELECT"))
    }

    @Test
    fun markdownHeadingsAndCode() {
        val (h, p) = highlight("# Chompy\nRun `gradlew` now", langOf("README.md"), c)
        assertEquals(c.key, h.colorOf("# Chompy"))
        assertEquals(c.string, p.colorOf("`gradlew`"))
        assertNull(p.colorOf("Run"))
    }

    @Test
    fun codeInsideAMarkdownFenceIsntMarkdown() {
        val (_, inside, after) = highlight("```sh\n# install deps\n# Done", langOf("README.md"), c)
        assertEquals(c.comment, inside.colorOf("# install"))
        assertEquals("a heading again after the fence closes", c.key, highlight("```\nx\n```\n# Done", langOf("a.md"), c)[3].colorOf("# Done"))
        assertEquals(c.comment, after.colorOf("# Done"))
    }

    @Test
    fun aLoneApostropheIsntAString() {
        val (yaml) = highlight("about: it's fast", langOf("a.yml"), c)
        assertNull(yaml.colorOf("fast"))
        val (kt) = highlight("val c = 'x' + y", langOf("A.kt"), c)
        assertEquals(c.string, kt.colorOf("'x'"))
    }

    @Test
    fun plainTextStaysPlain() {
        val (t) = highlight("if \"x\" 1", langOf("notes.txt"), c)
        assertTrue(t.spanStyles.isEmpty())
    }

    @Test
    fun aMinifiedLineIsCut() {
        val (line) = highlight("x".repeat(MAX_LINE * 3), langOf("app.min.js"), c)
        assertEquals(MAX_LINE + 2, line.length)
    }

    @Test
    fun crumbsFromHome() {
        assertEquals(
            listOf("~" to "/Users/n", "code" to "/Users/n/code", "app" to "/Users/n/code/app"),
            crumbsOf("/Users/n/code/app", "/Users/n"),
        )
        assertEquals(listOf("/" to "/", "etc" to "/etc"), crumbsOf("/etc", "/Users/n"))
        assertEquals(listOf("/" to "/"), crumbsOf("/", "/Users/n"))
        // A sibling whose name starts like home's isn't under it.
        assertEquals("/", crumbsOf("/Users/nx", "/Users/n").first().first)
    }

    @Test
    fun foldersFirstThenByNameHiddenOnlyWhenAsked() {
        val e = listOf(RemoteEntry("b.kt", file = true), RemoteEntry("src"), RemoteEntry(".git"), RemoteEntry("A.md", file = true), RemoteEntry("app"))
        assertEquals(listOf("app", "src", "A.md", "b.kt"), sortedEntries(e, showHidden = false).map { it.name })
        assertEquals(listOf(".git", "app", "src", "A.md", "b.kt"), sortedEntries(e, showHidden = true).map { it.name })
    }

    @Test
    fun binaryHasANul() {
        assertTrue(looksBinary(byteArrayOf(0x89.toByte(), 0x50, 0, 0x47)))
        assertFalse(looksBinary("plain text, ünïcode".toByteArray()))
    }
}
