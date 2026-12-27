// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.memillo.shared.content.Block
import app.memillo.shared.content.RichText
import app.memillo.shared.content.Style

/** A note's text as it reads. [tick] is called for its checkboxes; without it they can't be changed. */
@Composable
fun Blocks(blocks: List<Block>, modifier: Modifier = Modifier, tick: ((Block.Checkbox) -> Unit)? = null) {
    Column(modifier, Arrangement.spacedBy(10.dp)) { for (block in blocks) Draw(block, tick) }
}

@Composable
private fun Draw(block: Block, tick: ((Block.Checkbox) -> Unit)?) {
    val type = MaterialTheme.typography
    when (block) {
        is Block.Paragraph -> Rich(block.text)
        is Block.Heading -> Rich(
            block.text, Modifier.semantics { heading() },
            when (block.level) {
                1 -> type.headlineMedium
                2 -> type.headlineSmall
                3 -> type.titleLarge
                else -> type.titleMedium
            }.copy(fontWeight = FontWeight.Bold),
        )
        is Block.Code -> Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(8.dp)).padding(10.dp)) {
            if (block.info != "") Text(block.info, style = type.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(block.text, Modifier.horizontalScroll(rememberScrollState()), style = type.bodyMedium, fontFamily = FontFamily.Monospace, softWrap = false)
        }
        Block.Rule -> HorizontalDivider()
        is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            VerticalDivider(Modifier.fillMaxHeight(), 3.dp)
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                Blocks(block.blocks, Modifier.padding(start = 12.dp), tick)
            }
        }
        is Block.Bullets -> Entries(block.items, tick) { "\u2022" }
        is Block.Numbers -> Entries(block.items, tick) { "${block.start + it}." }
        is Block.Table -> Table(block)
    }
}

@Composable
private fun Entries(items: List<Block.Entry>, tick: ((Block.Checkbox) -> Unit)?, mark: (Int) -> String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { i, item ->
            Row(verticalAlignment = Alignment.Top) {
                val box = item.checkbox
                if (box != null) Checkbox(box.checked, tick?.let { { _ -> it(box) } }, Modifier.size(24.dp).padding(end = 2.dp))
                else Text(mark(i), Modifier.widthIn(min = 18.dp), textAlign = TextAlign.End)
                Blocks(item.blocks, Modifier.padding(start = 8.dp), tick)
            }
        }
    }
}

/** Each column as wide as its widest cell, up to a limit; what's wider than the screen scrolls. */
@Composable
private fun Table(table: Block.Table) {
    val columns = maxOf(table.head.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return
    val rows = listOf(table.head) + table.rows
    val line = MaterialTheme.colorScheme.outlineVariant
    Layout({
        rows.forEachIndexed { r, row ->
            for (c in 0 until columns) {
                val align = when (table.align.getOrNull(c)) {
                    Block.Align.Center -> TextAlign.Center
                    Block.Align.End -> TextAlign.End
                    else -> TextAlign.Start
                }
                Rich(
                    row.getOrNull(c) ?: RichText("", emptyList()), Modifier.border(0.5.dp, line).padding(horizontal = 9.dp, vertical = 6.dp),
                    MaterialTheme.typography.bodyMedium.copy(textAlign = align, fontWeight = if (r == 0) FontWeight.Bold else null),
                )
            }
        }
    }, Modifier.horizontalScroll(rememberScrollState())) { cells, _ ->
        val most = 280.dp.roundToPx()
        val widths = List(columns) { c -> rows.indices.maxOf { r -> cells[r * columns + c].maxIntrinsicWidth(Int.MAX_VALUE) }.coerceIn(1, most) }
        val heights = rows.indices.map { r -> (0 until columns).maxOf { c -> cells[r * columns + c].minIntrinsicHeight(widths[c]) } }
        val placed = cells.mapIndexed { i, cell -> cell.measure(androidx.compose.ui.unit.Constraints.fixed(widths[i % columns], heights[i / columns])) }
        layout(widths.sum(), heights.sum()) {
            var y = 0
            for (r in rows.indices) {
                var x = 0
                for (c in 0 until columns) {
                    placed[r * columns + c].place(x, y)
                    x += widths[c]
                }
                y += heights[r]
            }
        }
    }
}

@Composable
fun Rich(text: RichText, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    val link = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(remember(text, link, quiet) { styled(text, link, quiet) }, modifier, style = style)
}

private fun styled(text: RichText, link: Color, quiet: Color): AnnotatedString = buildAnnotatedString {
    append(text.text)
    for (mark in text.marks) {
        val style = when (mark.style) {
            Style.Strong -> SpanStyle(fontWeight = FontWeight.Bold)
            Style.Emphasis -> SpanStyle(fontStyle = FontStyle.Italic)
            Style.Strikethrough -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            Style.Code -> SpanStyle(fontFamily = FontFamily.Monospace, background = quiet.copy(alpha = 0.18f))
            Style.MissingPicture -> SpanStyle(color = quiet)
            Style.Link -> {
                val styles = TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline))
                addLink(LinkAnnotation.Url(mark.link, styles), mark.start, mark.end)
                continue
            }
        }
        addStyle(style, mark.start, mark.end)
    }
}
