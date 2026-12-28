package com.abrah.nightmare.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.R

internal sealed interface GuideBlock {
    data class Heading(val level: Int, val text: String) : GuideBlock
    data class Para(val text: String) : GuideBlock
    data class Item(val marker: String, val text: String, val depth: Int) : GuideBlock
    data class Code(val text: String) : GuideBlock
    data class Admonition(val kind: String, val title: String, val body: String) : GuideBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : GuideBlock
    data class Quote(val text: String) : GuideBlock
    data class ImageNote(val alt: String) : GuideBlock
    data object Rule : GuideBlock
}

@Composable
fun GuideMarkdown(
    markdown: String,
    currentPath: String,
    onNavigatePage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(markdown) { parseGuideBlocks(markdown) }
    val uriHandler = LocalUriHandler.current
    val onLink: (String) -> Unit = remember(currentPath, onNavigatePage) {
        { href ->
            val target = GuideCatalog.resolveGuideHref(currentPath, href)
            if (target != null) {
                onNavigatePage(target)
            } else if (href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true)) {
                runCatching { uriHandler.openUri(href) }
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (block in blocks) {
            when (block) {
                is GuideBlock.Heading -> {
                    Spacer(Modifier.height(if (block.level <= 2) 4.dp else 0.dp))
                    Text(
                        text = guideInline(block.text, onLink),
                        style = when (block.level) {
                            1 -> MaterialTheme.typography.headlineSmall
                            2 -> MaterialTheme.typography.titleLarge
                            3 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.labelLarge
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                is GuideBlock.Para -> Text(
                    text = guideInline(block.text, onLink),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                is GuideBlock.Item -> Row(
                    Modifier.padding(start = (block.depth * 14).dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = block.marker,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.studio.accentText,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = guideInline(block.text, onLink),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                is GuideBlock.Code -> GuideCodeBlock(block.text)
                is GuideBlock.Admonition -> GuideAdmonitionCard(block, onLink)
                is GuideBlock.Table -> GuideTableBlock(block, onLink)
                is GuideBlock.Quote -> GuideQuoteBlock(block.text, onLink)
                is GuideBlock.ImageNote -> GuideImageCaption(block.alt)
                GuideBlock.Rule -> HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun GuideCodeBlock(code: String) {
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                HintIconButton(
                    onClick = { clipboard.setText(AnnotatedString(code)) },
                    hint = stringResource(R.string.copy),
                ) {
                    Icon(
                        CopyIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = code,
                style = MeasureTextStyle,
                color = MaterialTheme.colorScheme.onSurface,
                softWrap = false,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun GuideAdmonitionCard(block: GuideBlock.Admonition, onLink: (String) -> Unit) {
    val accent = when (block.kind.lowercase()) {
        "warning", "danger", "caution" -> MaterialTheme.studio.warning
        "tip", "success" -> MaterialTheme.studio.success
        else -> MaterialTheme.studio.accentText
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accent),
            )
            Column(
                Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = block.title.ifEmpty { block.kind.replaceFirstChar { it.uppercase() } },
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                )
                if (block.body.isNotEmpty()) {
                    Text(
                        text = guideInline(block.body, onLink),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideTableBlock(table: GuideBlock.Table, onLink: (String) -> Unit) {
    val cols = maxOf(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (cols == 0) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                for (c in 0 until cols) {
                    val cell = table.headers.getOrElse(c) { "" }
                    Text(
                        text = guideInline(cell, onLink),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .widthIn(min = 110.dp, max = 260.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            table.rows.forEachIndexed { idx, row ->
                val bg = if (idx % 2 == 1) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent
                Row(Modifier.background(bg)) {
                    for (c in 0 until cols) {
                        val cell = row.getOrElse(c) { "" }
                        Text(
                            text = guideInline(cell, onLink),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .widthIn(min = 110.dp, max = 260.dp)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                if (idx < table.rows.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun GuideQuoteBlock(text: String, onLink: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.badge),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.studio.accentText.copy(alpha = 0.65f)),
            )
            Text(
                text = guideInline(text, onLink),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun GuideImageCaption(alt: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                ResultsIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.studio.accentText,
            )
            Text(
                text = alt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun guideInline(text: String, onLink: (String) -> Unit): AnnotatedString {
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val linkColor = MaterialTheme.studio.accentText
    return remember(text, codeBg, linkColor, onLink) {
        buildGuideInline(text, codeBg, linkColor, onLink)
    }
}

private fun buildGuideInline(
    text: String,
    codeBg: Color,
    linkColor: Color,
    onLink: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    val token = Regex(
        """\*\*\*(.+?)\*\*\*|\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|\[([^\]]+)]\(([^)\s]+)\)|(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?![\w*])|(?<!\w)_(?!\s)(.+?)(?<!\s)_(?!\w)""",
    )
    var at = 0
    for (m in token.findAll(text)) {
        append(text.substring(at, m.range.first))
        val all = m.groupValues
        val g = listOf(all[0]) + all.drop(2)
        when {
            all[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontStyle = FontStyle.Italic)) {
                append(buildGuideInline(all[1], codeBg, linkColor, onLink))
            }
            g[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(buildGuideInline(g[1], codeBg, linkColor, onLink))
            }
            g[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(buildGuideInline(g[2], codeBg, linkColor, onLink))
            }
            g[3].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                append(g[3])
            }
            g[4].isNotEmpty() -> {
                val label = g[4]
                val targetUrl = g[5]
                val annotation = LinkAnnotation.Clickable(
                    tag = targetUrl,
                    styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                    linkInteractionListener = { onLink(targetUrl) },
                )
                withLink(annotation) { append(label) }
            }
            g[6].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[6]) }
            g[7].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[7]) }
        }
        at = m.range.last + 1
    }
    append(text.substring(at))
}

internal fun parseGuideBlocks(md: String): List<GuideBlock> {
    val out = mutableListOf<GuideBlock>()
    val para = StringBuilder()
    fun flushPara() {
        if (para.isNotBlank()) out += GuideBlock.Para(para.toString().trim())
        para.clear()
    }

    val lines = md.replace("\r\n", "\n").split('\n')
    var i = 0
    val admonitionRegex = Regex("""^!!!\s+([a-zA-Z0-9_-]+)(?:\s+"([^"]*)")?\s*$""")
    val imgRegex = Regex("""^!\[([^\]]*)]\(([^)]+)\)\s*$""")
    val tableSepRegex = Regex("""^\|?(\s*:?-+:?\s*\|)+\s*:?-+:?\s*\|?$""")

    while (i < lines.size) {
        val raw = lines[i]
        val line = raw.trimEnd()
        val t = line.trimStart()

        when {
            t.startsWith("```") -> {
                flushPara()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    code.append(lines[i]).append('\n')
                    i++
                }
                out += GuideBlock.Code(code.toString().trimEnd('\n'))
            }
            admonitionRegex.matches(t) -> {
                flushPara()
                val m = admonitionRegex.matchEntire(t)!!
                val kind = m.groupValues[1]
                val title = m.groupValues[2]
                val body = StringBuilder()
                i++
                while (i < lines.size) {
                    val next = lines[i]
                    if (next.isBlank()) {
                        if (i + 1 < lines.size && (lines[i + 1].startsWith("    ") || lines[i + 1].startsWith("\t"))) {
                            if (body.isNotEmpty()) body.append('\n')
                            i++
                            continue
                        } else {
                            break
                        }
                    }
                    if (next.startsWith("    ") || next.startsWith("\t")) {
                        val stripped = if (next.startsWith("    ")) next.drop(4) else next.drop(1)
                        if (body.isNotEmpty()) body.append(' ')
                        body.append(stripped.trim())
                        i++
                    } else {
                        break
                    }
                }
                out += GuideBlock.Admonition(kind, title, body.toString().trim())
                continue
            }
            t.startsWith("|") && i + 1 < lines.size && tableSepRegex.matches(lines[i + 1].trim()) -> {
                flushPara()
                val headers = splitTableRow(t)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trimStart().startsWith("|")) {
                    rows += splitTableRow(lines[i].trim())
                    i++
                }
                out += GuideBlock.Table(headers, rows)
                continue
            }
            imgRegex.matches(t) -> {
                flushPara()
                val alt = imgRegex.matchEntire(t)!!.groupValues[1].trim()
                if (alt.isNotEmpty()) out += GuideBlock.ImageNote(alt)
            }
            t == "---" || t == "***" -> {
                flushPara()
                out += GuideBlock.Rule
            }
            Regex("^#{1,6} ").containsMatchIn(t) -> {
                flushPara()
                val level = t.takeWhile { it == '#' }.length
                out += GuideBlock.Heading(level, t.drop(level).trim())
            }
            t.startsWith("> ") -> {
                flushPara()
                val quote = StringBuilder(t.removePrefix("> ").trim())
                while (i + 1 < lines.size && lines[i + 1].trimStart().startsWith("> ")) {
                    i++
                    quote.append(' ').append(lines[i].trimStart().removePrefix("> ").trim())
                }
                out += GuideBlock.Quote(quote.toString())
            }
            Regex("^[-*•] ").containsMatchIn(t) -> {
                flushPara()
                val marker = "•"
                val depth = (line.length - t.length) / 2
                val itemText = StringBuilder(t.drop(2).trim())
                while (i + 1 < lines.size && isListContinuation(lines[i + 1], minIndent = (line.length - t.length) + 2)) {
                    i++
                    itemText.append(' ').append(lines[i].trim())
                }
                out += GuideBlock.Item(marker, itemText.toString(), depth)
            }
            Regex("^\\d{1,3}[.)] ").containsMatchIn(t) -> {
                flushPara()
                val n = t.takeWhile { it.isDigit() }
                val depth = (line.length - t.length) / 2
                val itemText = StringBuilder(t.substringAfter(' ').trim())
                while (i + 1 < lines.size && isListContinuation(lines[i + 1], minIndent = (line.length - t.length) + 2)) {
                    i++
                    itemText.append(' ').append(lines[i].trim())
                }
                out += GuideBlock.Item("$n.", itemText.toString(), depth)
            }
            t.isEmpty() -> flushPara()
            else -> {
                if (para.isNotEmpty()) para.append(' ')
                para.append(t)
            }
        }
        i++
    }
    flushPara()
    return out
}

private fun isListContinuation(rawLine: String, minIndent: Int): Boolean {
    if (rawLine.isBlank()) return false
    val trimmed = rawLine.trimStart()
    val indent = rawLine.length - trimmed.length
    if (indent < minIndent) return false
    return !Regex("^([-*•]|\\d{1,3}[.)]|#{1,6}) ").containsMatchIn(trimmed) && !trimmed.startsWith("```") && !trimmed.startsWith("|")
}

private fun splitTableRow(row: String): List<String> {
    val trimmed = row.trim().removePrefix("|").removeSuffix("|")
    return trimmed.split('|').map { it.trim() }
}
