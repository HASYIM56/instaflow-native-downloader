package com.instaflow.hasyim56.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.core.update.InlineSpan
import com.instaflow.hasyim56.core.update.MarkdownBlock
import com.instaflow.hasyim56.core.update.ReleaseMarkdownParser
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.MochiThemeTokens

/**
 * Native Jetpack Compose Markdown renderer for GitHub Release notes.
 *
 * Adapts automatically to all app themes via [AppThemeTokens.current] without
 * WebView or extra third-party dependencies.
 */
@Composable
fun ReleaseNotesMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)? = null
) {
    val tokens = AppThemeTokens.current
    val uriHandler = LocalUriHandler.current
    val blocks = remember(markdown) { ReleaseMarkdownParser.parseBlocks(markdown) }

    if (blocks.isEmpty()) return

    val handleLink: (String) -> Unit = remember(onLinkClick, uriHandler) {
        { rawUrl ->
            if (ReleaseMarkdownParser.isSafeHttpUrl(rawUrl)) {
                if (onLinkClick != null) {
                    onLinkClick(rawUrl)
                } else {
                    runCatching { uriHandler.openUri(rawUrl) }
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> HeadingBlock(
                    block = block,
                    tokens = tokens,
                    onLinkClick = handleLink
                )

                is MarkdownBlock.Paragraph -> {
                    val annotated = remember(block.text, tokens) {
                        buildMarkdownAnnotatedString(block.text, tokens, handleLink)
                    }
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        ),
                        color = tokens.textSecondary
                    )
                }

                is MarkdownBlock.UnorderedListItem -> {
                    val indentDp = (block.indentLevel * 14).dp
                    val annotated = remember(block.text, tokens) {
                        buildMarkdownAnnotatedString(block.text, tokens, handleLink)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = indentDp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (block.indentLevel % 2 == 0) "•" else "◦",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = tokens.accent,
                            modifier = Modifier.width(12.dp)
                        )
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp
                            ),
                            color = tokens.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.OrderedListItem -> {
                    val indentDp = (block.indentLevel * 14).dp
                    val marker = "${block.number}."
                    val annotated = remember(block.text, tokens) {
                        buildMarkdownAnnotatedString(block.text, tokens, handleLink)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = indentDp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = marker,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = tokens.accent,
                            modifier = Modifier.width(if (marker.length >= 3) 26.dp else 20.dp)
                        )
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp
                            ),
                            color = tokens.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.BlockQuote -> {
                    val annotated = remember(block.text, tokens) {
                        buildMarkdownAnnotatedString(block.text, tokens, handleLink)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                            .background(tokens.bgPill.copy(alpha = 0.5f))
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(tokens.accent.copy(alpha = 0.75f))
                        )
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 17.5.sp,
                                fontStyle = FontStyle.Italic
                            ),
                            color = tokens.textSecondary,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                is MarkdownBlock.CodeBlock -> CodeBlockCard(block = block, tokens = tokens)

                is MarkdownBlock.HorizontalRule -> HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    thickness = 1.dp,
                    color = tokens.borderSubtle
                )
            }
        }
    }
}

@Composable
private fun HeadingBlock(
    block: MarkdownBlock.Heading,
    tokens: MochiThemeTokens,
    onLinkClick: (String) -> Unit
) {
    val (fontSize, lineHeight, fontWeight, topPadding) = when (block.level) {
        1 -> HeadingStyle(16.sp, 22.sp, FontWeight.Bold, 4.dp)
        2 -> HeadingStyle(14.5.sp, 20.sp, FontWeight.Bold, 4.dp)
        3 -> HeadingStyle(13.5.sp, 19.sp, FontWeight.SemiBold, 2.dp)
        4 -> HeadingStyle(13.sp, 18.sp, FontWeight.SemiBold, 2.dp)
        5 -> HeadingStyle(12.5.sp, 17.5.sp, FontWeight.SemiBold, 1.dp)
        else -> HeadingStyle(12.sp, 17.sp, FontWeight.Medium, 1.dp)
    }
    val annotated = remember(block.text, tokens) {
        buildMarkdownAnnotatedString(block.text, tokens, onLinkClick)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = annotated,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontWeight = fontWeight
            ),
            color = if (block.level <= 2) tokens.textPrimary else tokens.textPrimary.copy(alpha = 0.92f)
        )
        if (block.level == 1) {
            HorizontalDivider(thickness = 1.dp, color = tokens.borderSubtle)
        }
    }
}

@Composable
private fun CodeBlockCard(
    block: MarkdownBlock.CodeBlock,
    tokens: MochiThemeTokens
) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.bgVoid)
            .border(1.dp, tokens.borderSubtle, shape)
    ) {
        if (!block.language.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.bgPill.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = block.language.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = tokens.textTertiary
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = block.code.ifEmpty { " " },
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace
                ),
                color = tokens.textPrimary
            )
        }
    }
}

private data class HeadingStyle(
    val fontSize: androidx.compose.ui.unit.TextUnit,
    val lineHeight: androidx.compose.ui.unit.TextUnit,
    val fontWeight: FontWeight,
    val topPadding: androidx.compose.ui.unit.Dp
)

private fun buildMarkdownAnnotatedString(
    rawText: String,
    tokens: MochiThemeTokens,
    onLinkClick: (String) -> Unit
): AnnotatedString {
    val spans = ReleaseMarkdownParser.parseInline(rawText)
    return buildAnnotatedString {
        spans.forEach { span ->
            when (span) {
                is InlineSpan.Plain -> append(span.text)

                is InlineSpan.Bold -> {
                    val start = length
                    append(span.text)
                    addStyle(
                        SpanStyle(
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary
                        ),
                        start,
                        length
                    )
                }

                is InlineSpan.Italic -> {
                    val start = length
                    append(span.text)
                    addStyle(
                        SpanStyle(fontStyle = FontStyle.Italic),
                        start,
                        length
                    )
                }

                is InlineSpan.BoldItalic -> {
                    val start = length
                    append(span.text)
                    addStyle(
                        SpanStyle(
                            fontWeight = FontWeight.Bold,
                            fontStyle = FontStyle.Italic,
                            color = tokens.textPrimary
                        ),
                        start,
                        length
                    )
                }

                is InlineSpan.InlineCode -> {
                    val start = length
                    append(span.code)
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            background = tokens.bgPill,
                            color = tokens.textPrimary
                        ),
                        start,
                        length
                    )
                }

                is InlineSpan.Link -> {
                    val start = length
                    append(span.label)
                    addLink(
                        LinkAnnotation.Url(
                            url = span.url,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = tokens.accent,
                                    textDecoration = TextDecoration.Underline,
                                    fontWeight = FontWeight.Medium
                                )
                            ),
                            linkInteractionListener = { onLinkClick(span.url) }
                        ),
                        start,
                        length
                    )
                }
            }
        }
    }
}
