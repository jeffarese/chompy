package com.jeffarese.rexmobile.ui.acp

import com.jeffarese.rexmobile.acp.AcpSession
import com.jeffarese.rexmobile.acp.string
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ChatRenderingTest {
    @Test fun neverOpensHiddenOrNonHttpDestinations() {
        for (invalid in listOf(
            "ftp://example.org", "file:///etc/demo", "javascript:void(0)", "http://user@example.org", "https://demo.com:67777/",
            "https://first.example\\@other.example", "https://a.com/\u202eabc", "data:image/png;base64,abc",
            "https://a.example/space here", "mailto:example@example.org", "intent://example.org",
        )) assertNull(invalid, destination(invalid))
        assertEquals("docs.example.org:8080", destination("https://docs.example.org:8080/test", "Demo")!!.host)
        assertTrue(imagePath("assets/demo.png"))
        assertTrue(imagePath("file:///work/project/hero.WEBP"))
        assertFalse(imagePath("https://example.org/track.png"))
        assertFalse(imagePath("demo.svg"))
    }

    @Test fun proseLinksIgnoreFencedCodeAndKeepTheRealDestinationSeparate() {
        val text = "Visit [Design](https://docs.example.org/v2_(draft)) or https://example.com/abc. " +
            "`https://ignored.example`\n```kotlin\nhttps://ignored.test/1\n```\n" +
            "![Website image](https://example.com/photo.png)\n[Design again](https://docs.example.org/v2_(draft))"
        val links = proseLinks(text)
        assertEquals(listOf("https://docs.example.org/v2_(draft)", "https://example.com/abc", "https://example.com/photo.png"), links.map { it.uri })
        assertEquals("Design", links.first().name)
    }

    @Test fun streamingCodeAndMarkdownStayDistinct() {
        val text = "## Review\n\n- **Ready** for `launch`\n\n```js\nconst a = 1;\n// *do not style*"
        val blocks = markdownBlocks(text)
        assertEquals(listOf("heading", "text", "code"), blocks.map { it.type })
        assertEquals("js", blocks.last().info)
        assertTrue(blocks.last().text.endsWith("*do not style*"))
        val pieces = inlinePieces(blocks[1].text)
        assertEquals(listOf("plain", "strong", "plain", "code"), pieces.map { it.kind })
        assertEquals("launch", pieces.last().label)
        val table = markdownBlocks("| Task | State |\n| --- | --- |\n| Review | Done |")
        assertEquals("table", table.single().type)
    }

    @Test fun tablesKeepShortHeadersAndValuesTogetherAndAllowOverflow() {
        assertEquals(listOf("a|b", "", "c"), tableCells("""| a\|b | | c |"""))
        val table = markdownBlocks("Metric | Previous | Now\n--- | ---: | :---:\nCPU | 165 ms | 125 ms").single()
        assertEquals("table", table.type)
        assertEquals(listOf("---", "---:", ":---:"), tableCells(table.info))
        val ideal = intArrayOf(320, 96, 78)
        val min = intArrayOf(108, 108, 108)
        assertArrayEquals(intArrayOf(186, 96, 78), columnWidths(ideal, min, 360))
        assertArrayEquals(intArrayOf(108, 96, 78), columnWidths(ideal, min, 220))
        assertEquals(600, columnWidths(ideal, min, 600).sum())
    }

    @Test fun workGroupsStopAtEachMessageOrQuestion() {
        val entries = listOf("user", "thought", "tool", "answer", "tool", "assistant").map {
            buildJsonObject { put("type", it) }
        }
        assertEquals(listOf(
            ChatRowGroup(0, 1, false), ChatRowGroup(1, 3, true), ChatRowGroup(3, 4, false),
            ChatRowGroup(4, 5, true), ChatRowGroup(5, 6, false),
        ), groupChat(entries, true))
        assertEquals(6, groupChat(entries, false).size)
    }

    @Test fun sideBySidePairsUnevenInsertionsAndDeletions() {
        val lines = listOf("ctx", "del", "add", "add", "ctx", "del").map {
            buildJsonObject { put("kind", it) }
        }
        val rows = splitLines(lines)
        assertEquals(listOf("ctx", "del", null, "ctx", "del"), rows.map { it.old?.string("kind") })
        assertEquals(listOf("ctx", "add", "add", "ctx", null), rows.map { it.new?.string("kind") })
    }

    @Test fun localCommandsTakePrecedenceAndUseOnlyAdvertisedModelControls() {
        val data = Json.parseToJsonElement("""{"id":"s","revision":2,
          "availableCommands":[{"name":"review","description":"Inspect changes"},{"name":"/SETTINGS"},{"name":"invalid name"}],
          "controls":[{"label":"Mode"}],"items":[]}""").jsonObject
        val chat = AcpSession.snapshot(data, "s")
        assertTrue(commandsFor(chat, "text/").isEmpty())
        assertTrue(commandsFor(chat, "/review ").isEmpty())
        val matches = commandsFor(chat, "/")
        assertEquals(1, matches.count { it.name.equals("settings", true) })
        assertTrue(matches.single { it.name == "settings" }.builtin)
        assertFalse(matches.any { it.name == "model" })
        assertFalse(commandsFor(chat, "/changes").first().builtin)
        assertEquals("mode", commandsFor(chat, "/MO").first().name)
    }
}
