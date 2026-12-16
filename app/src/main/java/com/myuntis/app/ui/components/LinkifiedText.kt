package com.myuntis.app.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow

data class ExtractedLink(
    val start: Int,
    val end: Int,
    val displayUrl: String,
    val normalizedUrl: String
)

private val URL_REGEX = Regex("""(?:https?://|www\.)[^\s<>"]+""", RegexOption.IGNORE_CASE)

fun extractLinkRanges(text: String): List<ExtractedLink> {
    if (text.isBlank()) return emptyList()
    return URL_REGEX.findAll(text).mapNotNull { match ->
        var raw = match.value.trimEnd('.', ',', ';', ':', '!', '?')
        while (raw.endsWith(')') && raw.count { it == ')' } > raw.count { it == '(' }) {
            raw = raw.dropLast(1)
        }
        while (raw.endsWith(']') && raw.count { it == ']' } > raw.count { it == '[' }) {
            raw = raw.dropLast(1)
        }
        raw = raw.trimEnd('.', ',', ';', ':', '!', '?')
        if (raw.isBlank()) return@mapNotNull null
        val start = match.range.first
        val end = start + raw.length
        val normalized = if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        ) {
            raw
        } else {
            "https://$raw"
        }
        ExtractedLink(
            start = start,
            end = end,
            displayUrl = raw,
            normalizedUrl = normalized
        )
    }.toList()
}

@Composable
fun LinkifiedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onOpenUrl: ((String) -> Unit)? = null
) {
    val uriHandler = LocalUriHandler.current
    val links = remember(text) { extractLinkRanges(text) }

    val annotated = remember(text, links, linkColor) {
        buildAnnotatedString {
            append(text)
            links.forEach { link ->
                addLink(
                    url = LinkAnnotation.Url(
                        url = link.normalizedUrl,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        ),
                        linkInteractionListener = {
                            if (onOpenUrl != null) {
                                onOpenUrl(link.normalizedUrl)
                            } else {
                                runCatching { uriHandler.openUri(link.normalizedUrl) }
                            }
                        }
                    ),
                    start = link.start,
                    end = link.end
                )
            }
        }
    }

    androidx.compose.material3.Text(
        text = annotated,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier
    )
}
