package com.jeffarese.rexmobile.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/** The colours code is shown in: One Dark on a dark theme, One Light on a light one. */
internal class SyntaxColors(
    val plain: Color, val keyword: Color, val string: Color, val number: Color, val comment: Color,
    val function: Color, val type: Color, val annotation: Color, val key: Color, val punctuation: Color,
)

internal fun syntaxColors(dark: Boolean) = if (dark) SyntaxColors(
    plain = Color(0xFFABB2BF), keyword = Color(0xFFC678DD), string = Color(0xFF98C379), number = Color(0xFFD19A66),
    comment = Color(0xFF7F848E), function = Color(0xFF61AFEF), type = Color(0xFFE5C07B), annotation = Color(0xFF56B6C2),
    key = Color(0xFFE06C75), punctuation = Color(0xFF8B929E),
) else SyntaxColors(
    plain = Color(0xFF383A42), keyword = Color(0xFFA626A4), string = Color(0xFF50A14F), number = Color(0xFF986801),
    comment = Color(0xFFA0A1A7), function = Color(0xFF4078F2), type = Color(0xFFC18401), annotation = Color(0xFF0184BC),
    key = Color(0xFFE45649), punctuation = Color(0xFF696C77),
)

/** A language, as far as colouring it goes: its name, keywords, comment styles, and a colour for its badge. */
internal class Lang(
    val name: String,
    val badge: Color,
    keywords: String = "",
    val line: List<String> = emptyList(),
    val block: Pair<String, String>? = null,
    val ignoreCase: Boolean = false,
    val keys: Boolean = false,
    val markdown: Boolean = false,
    val plain: Boolean = false,
) {
    val keywords: Set<String> = keywords.split(' ').filter { it.isNotEmpty() }.map { if (ignoreCase) it.lowercase() else it }.toSet()
}

private val C_LIKE = listOf("//")
private val SLASH_STAR = "/*" to "*/"

private val KOTLIN = Lang("Kotlin", Color(0xFFA97BFF),
    "fun val var class object interface if else when for while do return break continue try catch finally throw import package as is in " +
        "null true false this super override open data sealed suspend private public protected internal companion enum const lateinit by " +
        "init constructor operator inline typealias abstract annotation reified vararg it", C_LIKE, SLASH_STAR)
private val JAVA = Lang("Java", Color(0xFFE76F00),
    "class interface extends implements public private protected static final void int long double float boolean char byte short new " +
        "return if else for while do switch case default break continue try catch finally throw throws import package null true false " +
        "this super abstract synchronized var record enum instanceof", C_LIKE, SLASH_STAR)
private val JS_WORDS = "const let var function return if else for while do switch case default break continue try catch finally throw new " +
    "class extends import export from as async await yield typeof instanceof in of null undefined true false this super"
private val JS = Lang("JavaScript", Color(0xFFF1E05A), JS_WORDS, C_LIKE, SLASH_STAR)
private val TS = Lang("TypeScript", Color(0xFF3178C6),
    "$JS_WORDS interface type enum implements public private protected readonly static void any number string boolean never unknown keyof",
    C_LIKE, SLASH_STAR)
private val PYTHON = Lang("Python", Color(0xFF3572A5),
    "def class return if elif else for while in not and or is None True False import from as with try except finally raise pass break " +
        "continue lambda yield async await global nonlocal self del assert", listOf("#"))
private val GO = Lang("Go", Color(0xFF00ADD8),
    "func package import var const type struct interface map chan go defer select range return if else for switch case default break " +
        "continue fallthrough nil true false", C_LIKE, SLASH_STAR)
private val RUST = Lang("Rust", Color(0xFFDEA584),
    "fn let mut pub struct enum impl trait use mod crate self Self super match if else for while loop return break continue as in ref " +
        "move async await dyn where const static unsafe true false Some None Ok Err", C_LIKE, SLASH_STAR)
private val SWIFT = Lang("Swift", Color(0xFFF05138),
    "func let var class struct enum protocol extension import return if else guard for while in switch case default break continue nil " +
        "true false self Self init deinit public private internal fileprivate static override throws throw try catch async await some any",
    C_LIKE, SLASH_STAR)
private val C = Lang("C / C++", Color(0xFF659AD2),
    "int char void long short float double unsigned signed struct union enum typedef const static extern return if else for while do " +
        "switch case default break continue sizeof include define ifdef ifndef endif class public private protected virtual template " +
        "typename namespace using new delete nullptr true false auto this", C_LIKE, SLASH_STAR)
private val SHELL = Lang("Shell", Color(0xFF89E051),
    "if then else elif fi for while do done case esac in function return export local echo exit source", listOf("#"))
private val RUBY = Lang("Ruby", Color(0xFFCC342D),
    "def end class module if elsif else unless while until do return yield nil true false self require puts begin rescue ensure",
    listOf("#"))
private val SQL = Lang("SQL", Color(0xFFE38C00),
    "select from where insert into update delete create table alter drop join left right inner outer on as and or not null is in group " +
        "by order having limit values set primary key index distinct union", listOf("--"), SLASH_STAR, ignoreCase = true)
private val LUA = Lang("Lua", Color(0xFF6C78E0),
    "local function end if then else elseif for while do repeat until return nil true false and or not in break", listOf("--"))
private val JSON = Lang("JSON", Color(0xFFCBCB41), "true false null", keys = true)
private val YAML = Lang("YAML", Color(0xFFCB171E), "true false null yes no", listOf("#"), keys = true)
private val TOML = Lang("TOML", Color(0xFF9C4221), "true false", listOf("#"), keys = true)
private val XML = Lang("XML", Color(0xFFE34C26), block = "<!--" to "-->")
private val HTML = Lang("HTML", Color(0xFFE34C26), block = "<!--" to "-->")
private val CSS = Lang("CSS", Color(0xFF7E57C2), "important", block = SLASH_STAR)
private val MARKDOWN = Lang("Markdown", Color(0xFF519ABA), markdown = true)
private val TEXT = Lang("Text", Color(0xFF8B929E), plain = true)

/** The language a file is written in, by its name. */
internal fun langOf(name: String): Lang {
    val lower = name.lowercase()
    return when (lower.substringAfterLast('.', "")) {
        "kt", "kts", "gradle" -> KOTLIN
        "java" -> JAVA
        "js", "jsx", "mjs", "cjs" -> JS
        "ts", "tsx" -> TS
        "py" -> PYTHON
        "go" -> GO
        "rs" -> RUST
        "swift" -> SWIFT
        "c", "h", "cc", "cpp", "hpp", "m", "mm" -> C
        "sh", "zsh", "bash", "fish" -> SHELL
        "rb" -> RUBY
        "sql" -> SQL
        "lua" -> LUA
        "json", "jsonc" -> JSON
        "yaml", "yml" -> YAML
        "toml", "properties", "ini", "conf", "cfg", "env" -> TOML
        "xml", "svg", "plist" -> XML
        "html", "htm" -> HTML
        "css", "scss" -> CSS
        "md", "markdown" -> MARKDOWN
        else -> when (lower) {
            "dockerfile", "makefile", ".gitignore", ".env", ".zshrc", ".bashrc" -> SHELL
            else -> TEXT
        }
    }
}

private const val NBSP = ' '
internal const val MAX_LINE = 2000

/**
 * Colours [text] line by line for [lang]: comments, strings, numbers, keywords, types (a capitalised name),
 * function calls (a name before a parenthesis), annotations, and keys in JSON, YAML and TOML. Not a parser,
 * just enough to read code comfortably; a block comment carries over from line to line.
 */
internal fun highlight(text: String, lang: Lang, c: SyntaxColors): List<AnnotatedString> {
    var inBlock = false
    var inFence = false
    return text.split('\n').map { raw ->
        // shortcut: a line past MAX_LINE (minified code) is cut, since laying out one huge Text freezes the phone.
        val expanded = raw.trimEnd('\r').replace("\t", "    ").let { if (it.length > MAX_LINE) it.take(MAX_LINE) + " …" else it }
        // The indent as no-break spaces, so a wrapped line keeps it instead of breaking after it.
        val indent = expanded.length - expanded.trimStart(' ').length
        val line = NBSP.toString().repeat(indent) + expanded.substring(indent)
        if (lang.plain) return@map AnnotatedString(line)
        buildAnnotatedString {
            fun span(color: Color, from: Int, to: Int, italic: Boolean = false, bold: Boolean = false) {
                pushStyle(SpanStyle(color = color, fontStyle = if (italic) FontStyle.Italic else null, fontWeight = if (bold) FontWeight.SemiBold else null))
                append(line, from, to)
                pop()
            }
            if (lang.markdown) {
                // A ``` fence and the example code between fences are code, not Markdown.
                val fence = line.trimStart(NBSP).startsWith("```")
                if (fence) inFence = !inFence
                if (fence || inFence) span(c.comment, 0, line.length) else markdownLine(line, indent, c, ::span)
                return@buildAnnotatedString
            }
            var i = 0
            while (i < line.length) {
                val block = lang.block
                if (inBlock && block != null) {
                    val end = line.indexOf(block.second, i)
                    val stop = if (end < 0) line.length else end + block.second.length
                    span(c.comment, i, stop, italic = true)
                    if (end >= 0) inBlock = false
                    i = stop
                    continue
                }
                val ch = line[i]
                when {
                    lang.line.any { line.startsWith(it, i) } && (ch != '#' || i == 0 || !line[i - 1].isLetterOrDigit()) -> {
                        span(c.comment, i, line.length, italic = true); i = line.length
                    }
                    block != null && line.startsWith(block.first, i) -> inBlock = true
                    // A lone ' (it's, a Rust lifetime) doesn't start a string that runs to the end of the line.
                    ch == '"' || ch == '`' || ch == '\'' && line.indexOf('\'', i + 1) > 0 -> {
                        var j = i + 1
                        while (j < line.length && line[j] != ch) j += if (line[j] == '\\') 2 else 1
                        val stop = minOf(j + 1, line.length)
                        // In JSON, a string before a colon is a key.
                        val isKey = lang.keys && line.substring(stop).trimStart(' ', NBSP).startsWith(":")
                        span(if (isKey) c.key else c.string, i, stop); i = stop
                    }
                    ch == '@' && i + 1 < line.length && line[i + 1].isLetter() -> {
                        var j = i + 1
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_' || line[j] == '.')) j++
                        span(c.annotation, i, j); i = j
                    }
                    ch == '$' && i + 1 < line.length && (line[i + 1].isLetter() || line[i + 1] == '{' || line[i + 1] == '_') -> {
                        var j = i + 1
                        if (line[j] == '{') { j = line.indexOf('}', j).let { if (it < 0) line.length else it + 1 } }
                        else while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                        span(c.type, i, j); i = j
                    }
                    ch.isDigit() && (i == 0 || !line[i - 1].isLetterOrDigit() && line[i - 1] != '_') -> {
                        var j = i
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '.' || line[j] == '_')) j++
                        span(c.number, i, j); i = j
                    }
                    ch.isLetter() || ch == '_' -> {
                        var j = i
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_' || (lang.keys && line[j] == '-'))) j++
                        val word = line.substring(i, j)
                        val next = line.substring(j).trimStart(' ', NBSP)
                        val color = when {
                            (if (lang.ignoreCase) word.lowercase() else word) in lang.keywords -> c.keyword
                            // A bare key in YAML or TOML: the first word of the line, before a colon or equals sign.
                            lang.keys && line.substring(0, i).isBlank() && (next.startsWith(":") || next.startsWith("=")) -> c.key
                            word.length > 1 && word.all { it.isUpperCase() || it.isDigit() || it == '_' } -> c.number
                            // A capitalised name is a type, called or not: Foo(...) makes a Foo.
                            word[0].isUpperCase() -> c.type
                            next.startsWith("(") -> c.function
                            else -> null
                        }
                        if (color == null) append(word) else span(color, i, j, bold = color == c.keyword)
                        i = j
                    }
                    ch in "{}[]();,.:<>=+-*/%!&|?" -> { span(c.punctuation, i, i + 1); i++ }
                    else -> { append(ch); i++ }
                }
            }
        }
    }
}

/** A Markdown line: headings bold, `code` and links coloured, list markers and quotes dimmed. */
private fun AnnotatedString.Builder.markdownLine(
    line: String, indent: Int, c: SyntaxColors, span: (Color, Int, Int, Boolean, Boolean) -> Unit,
) {
    val body = line.substring(indent)
    if (indent > 0) append(line, 0, indent)
    when {
        body.startsWith("#") -> { span(c.key, indent, line.length, false, true); return }
        body.startsWith(">") -> { span(c.comment, indent, line.length, true, false); return }
    }
    var i = indent
    if (body.startsWith("- ") || body.startsWith("* ") || body.startsWith("+ ")) { span(c.keyword, i, i + 1, false, true); i++ }
    while (i < line.length) {
        val ch = line[i]
        when {
            ch == '`' -> {
                val end = line.indexOf('`', i + 1).let { if (it < 0) line.length else it + 1 }
                span(c.string, i, end, false, false); i = end
            }
            ch == '[' && line.indexOf("](", i) > 0 -> {
                val close = line.indexOf(')', line.indexOf("](", i)).let { if (it < 0) line.length else it + 1 }
                span(c.function, i, close, false, false); i = close
            }
            line.startsWith("**", i) -> {
                val end = line.indexOf("**", i + 2).let { if (it < 0) line.length else it + 2 }
                span(c.plain, i, end, false, true); i = end
            }
            else -> { append(ch); i++ }
        }
    }
}
