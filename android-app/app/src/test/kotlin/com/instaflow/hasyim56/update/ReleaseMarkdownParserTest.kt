package com.instaflow.hasyim56.update

import com.instaflow.hasyim56.core.update.InlineSpan
import com.instaflow.hasyim56.core.update.MarkdownBlock
import com.instaflow.hasyim56.core.update.ReleaseMarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseMarkdownParserTest {

    @Test
    fun `returns empty list for null or blank input`() {
        assertTrue(ReleaseMarkdownParser.parseBlocks(null).isEmpty())
        assertTrue(ReleaseMarkdownParser.parseBlocks("").isEmpty())
        assertTrue(ReleaseMarkdownParser.parseBlocks("   \n\t\r\n  ").isEmpty())
        assertTrue(ReleaseMarkdownParser.parseInline("").isEmpty())
    }

    @Test
    fun `parses headings H1 through H6 and strips HTML comments`() {
        val md = """
            <!-- CI metadata -->
            # Title 1
            ## Title 2
            ### Title 3
            #### Title 4
            ##### Title 5
            ###### Title 6 #
        """.trimIndent()

        val blocks = ReleaseMarkdownParser.parseBlocks(md)
        assertEquals(6, blocks.size)
        for (lvl in 1..6) {
            val h = blocks[lvl - 1] as MarkdownBlock.Heading
            assertEquals(lvl, h.level)
            assertEquals("Title $lvl", h.text)
        }
    }

    @Test
    fun `parses paragraphs lists with nesting blockquotes horizontal rules and code blocks`() {
        val md = """
            First line
            second line.

            ---

            > Note line one
            > Note line two

            - Root bullet
              - Nested bullet
            * Star bullet
            1. First step
              2. Nested step

            ```kotlin
            val version = "1.2.2"
            ```
        """.trimIndent()

        val blocks = ReleaseMarkdownParser.parseBlocks(md)
        assertEquals(MarkdownBlock.Paragraph("First line second line."), blocks[0])
        assertEquals(MarkdownBlock.HorizontalRule, blocks[1])
        assertEquals(MarkdownBlock.BlockQuote("Note line one\nNote line two"), blocks[2])
        assertEquals(MarkdownBlock.UnorderedListItem("Root bullet", indentLevel = 0), blocks[3])
        assertEquals(MarkdownBlock.UnorderedListItem("Nested bullet", indentLevel = 1), blocks[4])
        assertEquals(MarkdownBlock.UnorderedListItem("Star bullet", indentLevel = 0), blocks[5])
        assertEquals(MarkdownBlock.OrderedListItem(1, "First step", indentLevel = 0), blocks[6])
        assertEquals(MarkdownBlock.OrderedListItem(2, "Nested step", indentLevel = 1), blocks[7])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val version = \"1.2.2\""), blocks[8])
    }

    @Test
    fun `handles CRLF and unclosed fenced code blocks gracefully`() {
        val md = "## Logs\r\n```bash\r\necho hello\r\necho world"
        val blocks = ReleaseMarkdownParser.parseBlocks(md)
        assertEquals(2, blocks.size)
        assertEquals(MarkdownBlock.Heading(2, "Logs"), blocks[0])
        assertEquals(MarkdownBlock.CodeBlock("bash", "echo hello\necho world"), blocks[1])
    }

    @Test
    fun `parses inline bold italic bold-italic code and safe links`() {
        val spans = ReleaseMarkdownParser.parseInline(
            "Use `v2` for **fast**, *clean*, ***reliable*** updates — see [Release](https://github.com/o/r) or [Docs](http://example.com)."
        )
        assertTrue(spans.contains(InlineSpan.InlineCode("v2")))
        assertTrue(spans.contains(InlineSpan.Bold("fast")))
        assertTrue(spans.contains(InlineSpan.Italic("clean")))
        assertTrue(spans.contains(InlineSpan.BoldItalic("reliable")))
        assertTrue(spans.contains(InlineSpan.Link("Release", "https://github.com/o/r")))
        assertTrue(spans.contains(InlineSpan.Link("Docs", "http://example.com")))
    }

    @Test
    fun `downgrades unsafe URL schemes to plain text`() {
        assertTrue(ReleaseMarkdownParser.isSafeHttpUrl("https://github.com/owner/repo"))
        assertTrue(ReleaseMarkdownParser.isSafeHttpUrl("http://example.com/notes"))
        assertFalse(ReleaseMarkdownParser.isSafeHttpUrl("javascript:alert(1)"))
        assertFalse(ReleaseMarkdownParser.isSafeHttpUrl("file:///etc/passwd"))
        assertFalse(ReleaseMarkdownParser.isSafeHttpUrl("intent://host"))
        assertFalse(ReleaseMarkdownParser.isSafeHttpUrl("https://"))

        val spans = ReleaseMarkdownParser.parseInline(
            "Click [Bad](javascript:alert(1)) or [File](file:///tmp/a)"
        )
        assertFalse(spans.any { it is InlineSpan.Link })
        val joined = spans.filterIsInstance<InlineSpan.Plain>().joinToString("") { it.text }
        assertTrue(joined.contains("Bad"))
        assertTrue(joined.contains("File"))
    }

    @Test
    fun `handles malformed unclosed inline markers and snake_case identifiers safely`() {
        val spans = ReleaseMarkdownParser.parseInline(
            "Unclosed **bold and `code and *italic with my_var_name"
        )
        assertTrue(spans.all { it is InlineSpan.Plain })
        val joined = spans.joinToString("") { (it as InlineSpan.Plain).text }
        assertEquals("Unclosed **bold and `code and *italic with my_var_name", joined)
    }

    @Test
    fun `handles long complex GitHub release notes cleanly`() {
        val bullets = (1..40).joinToString("\n") { "- Fixed issue #$it in `module_$it` (**verified**)" }
        val md = buildString {
            appendLine("# Release v1.3.0")
            appendLine()
            appendLine("Summary paragraph with [full changelog](https://github.com/example/repo/compare/v1.2.0...v1.3.0).")
            appendLine()
            appendLine("---")
            appendLine()
            appendLine("## Changes")
            appendLine(bullets)
            appendLine()
            appendLine("***")
            appendLine()
            append("> Remember to keep backups before updating.")
        }

        val blocks = ReleaseMarkdownParser.parseBlocks(md)
        assertEquals(46, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Release v1.3.0"), blocks[0])
        assertEquals(
            MarkdownBlock.Paragraph("Summary paragraph with [full changelog](https://github.com/example/repo/compare/v1.2.0...v1.3.0)."),
            blocks[1]
        )
        assertEquals(MarkdownBlock.HorizontalRule, blocks[2])
        assertEquals(MarkdownBlock.Heading(2, "Changes"), blocks[3])
        assertEquals(40, blocks.count { it is MarkdownBlock.UnorderedListItem })
        assertEquals(MarkdownBlock.HorizontalRule, blocks[44])
        assertEquals(MarkdownBlock.BlockQuote("Remember to keep backups before updating."), blocks[45])
    }

    @Test
    fun `respects CommonMark 3-space maximum indentation for ATX headings and rules`() {
        val md = "   # Allowed Heading\n    # Indented Paragraph\n   ---\n    ---"
        val blocks = ReleaseMarkdownParser.parseBlocks(md)
        assertEquals(4, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Allowed Heading"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("# Indented Paragraph"), blocks[1])
        assertEquals(MarkdownBlock.HorizontalRule, blocks[2])
        assertEquals(MarkdownBlock.Paragraph("---"), blocks[3])
    }
}
