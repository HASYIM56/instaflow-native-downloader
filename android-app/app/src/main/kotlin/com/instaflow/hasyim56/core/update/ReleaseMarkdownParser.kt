package com.instaflow.hasyim56.core.update

/**
 * Pure Kotlin Markdown AST & parser for GitHub Release notes.
 *
 * Zero Android/Compose/WebView dependencies so every parsing rule can be
 * thoroughly covered by fast JVM unit tests.
 */
sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class UnorderedListItem(val text: String, val indentLevel: Int = 0) : MarkdownBlock
    data class OrderedListItem(val number: Int, val text: String, val indentLevel: Int = 0) : MarkdownBlock
    data class BlockQuote(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

sealed interface InlineSpan {
    data class Plain(val text: String) : InlineSpan
    data class Bold(val text: String) : InlineSpan
    data class Italic(val text: String) : InlineSpan
    data class BoldItalic(val text: String) : InlineSpan
    data class InlineCode(val code: String) : InlineSpan
    data class Link(val label: String, val url: String) : InlineSpan
}

object ReleaseMarkdownParser {
    private val HTML_COMMENT_REGEX = Regex("<!--([\\s\\S]*?)-->")
    private val FENCE_OPEN_REGEX = Regex("^\\s{0,3}(`{3,}|~{3,})\\s*([A-Za-z0-9_+.-]*)\\s*$")
    private val HEADING_REGEX = Regex("^\\s{0,3}(#{1,6})\\s+(.+?)\\s*#*\\s*$")
    private val HORIZONTAL_RULE_REGEX = Regex("^\\s{0,3}(?:([-*_])(?:\\s*\\1){2,})\\s*$")
    private val UNORDERED_LIST_REGEX = Regex("^(\\s*)[-*+]\\s+(.+)$")
    private val ORDERED_LIST_REGEX = Regex("^(\\s*)(\\d+)\\.\\s+(.+)$")
    private val BLOCKQUOTE_REGEX = Regex("^\\s{0,3}>\\s?(.*)$")

    /**
     * Parses raw GitHub release Markdown into structured [MarkdownBlock]s.
     * Gracefully handles null/blank strings, CRLF line endings, HTML comments,
     * unclosed code fences, nested lists, and multi-line paragraphs/blockquotes.
     */
    fun parseBlocks(rawMarkdown: String?): List<MarkdownBlock> {
        if (rawMarkdown.isNullOrBlank()) return emptyList()

        val normalized = rawMarkdown
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(HTML_COMMENT_REGEX, "")

        val lines = normalized.split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]

            if (line.isBlank()) {
                i++
                continue
            }

            // 1. Fenced code block (```lang or ~~~lang)
            val fenceMatch = FENCE_OPEN_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val fenceChars = fenceMatch.groupValues[1]
                val fenceChar = fenceChars.first()
                val fenceLen = fenceChars.length
                val language = fenceMatch.groupValues[2].trim().ifEmpty { null }
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size) {
                    val candidate = lines[i]
                    val trimmed = candidate.trimStart()
                    val isClosingFence = trimmed.length >= fenceLen &&
                        trimmed.takeWhile { it == fenceChar }.length >= fenceLen &&
                        trimmed.dropWhile { it == fenceChar }.isBlank()
                    if (isClosingFence) {
                        i++
                        break
                    }
                    codeLines.add(candidate)
                    i++
                }
                blocks.add(
                    MarkdownBlock.CodeBlock(
                        language = language,
                        code = codeLines.joinToString("\n")
                    )
                )
                continue
            }

            // 2. ATX Heading (# through ######)
            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length.coerceIn(1, 6)
                val text = headingMatch.groupValues[2].trim()
                if (text.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Heading(level = level, text = text))
                }
                i++
                continue
            }

            // 3. Horizontal rule (---, ***, ___)
            if (HORIZONTAL_RULE_REGEX.matches(line)) {
                blocks.add(MarkdownBlock.HorizontalRule)
                i++
                continue
            }

            // 4. Blockquote (> ...)
            val quoteMatch = BLOCKQUOTE_REGEX.matchEntire(line)
            if (quoteMatch != null) {
                val quoteLines = mutableListOf(quoteMatch.groupValues[1].trimEnd())
                i++
                while (i < lines.size) {
                    val nextQuote = BLOCKQUOTE_REGEX.matchEntire(lines[i]) ?: break
                    quoteLines.add(nextQuote.groupValues[1].trimEnd())
                    i++
                }
                val combined = quoteLines.joinToString("\n").trim()
                if (combined.isNotEmpty()) {
                    blocks.add(MarkdownBlock.BlockQuote(text = combined))
                }
                continue
            }

            // 5. Unordered list item (-, *, +)
            val unorderedMatch = UNORDERED_LIST_REGEX.matchEntire(line)
            if (unorderedMatch != null) {
                val indent = computeIndentLevel(unorderedMatch.groupValues[1])
                val text = unorderedMatch.groupValues[2].trim()
                blocks.add(MarkdownBlock.UnorderedListItem(text = text, indentLevel = indent))
                i++
                continue
            }

            // 6. Ordered list item (1., 2., ...)
            val orderedMatch = ORDERED_LIST_REGEX.matchEntire(line)
            if (orderedMatch != null) {
                val indent = computeIndentLevel(orderedMatch.groupValues[1])
                val number = orderedMatch.groupValues[2].toIntOrNull() ?: 1
                val text = orderedMatch.groupValues[3].trim()
                blocks.add(
                    MarkdownBlock.OrderedListItem(
                        number = number,
                        text = text,
                        indentLevel = indent
                    )
                )
                i++
                continue
            }

            // 7. Paragraph (consume consecutive non-block lines)
            val paragraphLines = mutableListOf(line.trim())
            i++
            while (i < lines.size) {
                val next = lines[i]
                if (next.isBlank() || isBlockStart(next)) break
                paragraphLines.add(next.trim())
                i++
            }
            val paragraphText = paragraphLines.joinToString(" ").trim()
            if (paragraphText.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(text = paragraphText))
            }
        }

        return blocks
    }

    /**
     * Parses inline Markdown formatting inside headings, paragraphs, list items,
     * and blockquotes into [InlineSpan] tokens.
     *
     * Supports:
     * - Inline code: `` `code` ``
     * - Safe hyperlinks: `[label](https://...)` or `[label](http://...)`
     *   (unsafe schemes like `javascript:` or `file:` are downgraded to plain label text)
     * - Bold + italic: `***text***` or `___text___`
     * - Bold: `**text**` or `__text__`
     * - Italic: `*text*` or `_text_`
     *
     * Unclosed or malformed delimiters are emitted safely as [InlineSpan.Plain].
     */
    fun parseInline(rawText: String): List<InlineSpan> {
        if (rawText.isEmpty()) return emptyList()

        val spans = mutableListOf<InlineSpan>()
        val plainBuffer = StringBuilder()
        var i = 0
        val len = rawText.length

        fun flushPlain() {
            if (plainBuffer.isNotEmpty()) {
                spans.add(InlineSpan.Plain(plainBuffer.toString()))
                plainBuffer.setLength(0)
            }
        }

        while (i < len) {
            val ch = rawText[i]

            // 1. Inline code: `code` (ignore formatting inside)
            if (ch == '`') {
                val close = rawText.indexOf('`', startIndex = i + 1)
                if (close > i + 1) {
                    flushPlain()
                    spans.add(InlineSpan.InlineCode(rawText.substring(i + 1, close)))
                    i = close + 1
                    continue
                }
                plainBuffer.append(ch)
                i++
                continue
            }

            // 2. Link: [label](url)
            if (ch == '[') {
                val parsedLink = tryParseLink(rawText, i)
                if (parsedLink != null) {
                    flushPlain()
                    val (label, url, nextIndex) = parsedLink
                    if (isSafeHttpUrl(url)) {
                        spans.add(InlineSpan.Link(label = label, url = url))
                    } else {
                        spans.add(InlineSpan.Plain(label))
                    }
                    i = nextIndex
                    continue
                }
                plainBuffer.append(ch)
                i++
                continue
            }

            // 3. Bold + Italic: ***text*** or ___text___
            if (rawText.startsWith("***", i) || rawText.startsWith("___", i)) {
                val marker = rawText.substring(i, i + 3)
                val close = findClosingMarker(rawText, i + 3, marker)
                if (close != -1 && close > i + 3) {
                    flushPlain()
                    spans.add(InlineSpan.BoldItalic(rawText.substring(i + 3, close)))
                    i = close + 3
                    continue
                }
                plainBuffer.append(marker)
                i += 3
                continue
            }

            // 4. Bold: **text** or __text__
            if (rawText.startsWith("**", i) || rawText.startsWith("__", i)) {
                val marker = rawText.substring(i, i + 2)
                if (marker == "__" && !isValidUnderscoreBoundary(rawText, i)) {
                    plainBuffer.append(marker)
                    i += 2
                    continue
                }
                val close = findClosingMarker(rawText, i + 2, marker)
                if (close != -1 && close > i + 2) {
                    flushPlain()
                    spans.add(InlineSpan.Bold(rawText.substring(i + 2, close)))
                    i = close + 2
                    continue
                }
                plainBuffer.append(marker)
                i += 2
                continue
            }

            // 5. Italic: *text* or _text_
            if (ch == '*' || ch == '_') {
                if (ch == '_' && !isValidUnderscoreBoundary(rawText, i)) {
                    plainBuffer.append(ch)
                    i++
                    continue
                }
                val marker = ch.toString()
                val close = findClosingSingleItalic(rawText, i + 1, ch)
                if (close != -1 && close > i + 1) {
                    flushPlain()
                    spans.add(InlineSpan.Italic(rawText.substring(i + 1, close)))
                    i = close + 1
                    continue
                }
                plainBuffer.append(marker)
                i++
                continue
            }

            plainBuffer.append(ch)
            i++
        }

        flushPlain()
        return spans
    }

    /**
     * Allows strictly `https://` and `http://` links with a non-empty host.
     */
    fun isSafeHttpUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        return (lower.startsWith("https://") && trimmed.length > "https://".length) ||
            (lower.startsWith("http://") && trimmed.length > "http://".length)
    }

    private fun computeIndentLevel(leadingWhitespace: String): Int {
        val expanded = leadingWhitespace.replace("\t", "  ")
        return (expanded.length / 2).coerceIn(0, 4)
    }

    private fun isBlockStart(line: String): Boolean {
        return FENCE_OPEN_REGEX.matches(line) ||
            HEADING_REGEX.matches(line) ||
            HORIZONTAL_RULE_REGEX.matches(line) ||
            BLOCKQUOTE_REGEX.matches(line) ||
            UNORDERED_LIST_REGEX.matches(line) ||
            ORDERED_LIST_REGEX.matches(line)
    }

    private fun tryParseLink(text: String, startIndex: Int): Triple<String, String, Int>? {
        val labelEnd = text.indexOf(']', startIndex + 1)
        if (labelEnd == -1 || labelEnd == startIndex + 1) return null
        if (labelEnd + 1 >= text.length || text[labelEnd + 1] != '(') return null

        val urlStart = labelEnd + 2
        val urlEnd = text.indexOf(')', urlStart)
        if (urlEnd == -1 || urlEnd == urlStart) return null

        val label = text.substring(startIndex + 1, labelEnd).trim()
        val url = text.substring(urlStart, urlEnd).trim()
        if (label.isEmpty() || url.isEmpty() || url.any { it.isWhitespace() }) return null
        return Triple(label, url, urlEnd + 1)
    }

    private fun findClosingMarker(text: String, startIndex: Int, marker: String): Int {
        var idx = startIndex
        while (idx <= text.length - marker.length) {
            if (text.startsWith(marker, idx)) {
                // Reject immediate whitespace before closing marker
                if (idx > startIndex && !text[idx - 1].isWhitespace()) {
                    if (marker == "__" && idx + 2 < text.length && text[idx + 2].isLetterOrDigit()) {
                        idx++
                        continue
                    }
                    return idx
                }
            }
            idx++
        }
        return -1
    }

    private fun findClosingSingleItalic(text: String, startIndex: Int, marker: Char): Int {
        if (startIndex >= text.length || text[startIndex].isWhitespace()) return -1
        var idx = startIndex
        while (idx < text.length) {
            if (text[idx] == marker) {
                // Avoid colliding with ** / __ inside text
                val nextIsSame = idx + 1 < text.length && text[idx + 1] == marker
                val prevIsSame = idx > startIndex && text[idx - 1] == marker
                if (!nextIsSame && !prevIsSame && !text[idx - 1].isWhitespace()) {
                    if (marker == '_' && idx + 1 < text.length && text[idx + 1].isLetterOrDigit()) {
                        idx++
                        continue
                    }
                    return idx
                }
            }
            idx++
        }
        return -1
    }

    private fun isValidUnderscoreBoundary(text: String, index: Int): Boolean {
        if (index == 0) return true
        return !text[index - 1].isLetterOrDigit()
    }
}
