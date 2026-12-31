package com.novelreader.app

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* What the book page's chapter list and the reader's chapter sheet have in common. */

const val PER_PAGE = 100

/** "101 – 200", using the book's own chapter numbers where it has them. */
fun pageRange(titles: List<String>, order: List<Int>, page: Int): String {
    val first = page * PER_PAGE
    val last = minOf(first + PER_PAGE, order.size) - 1
    if (last < first) return ""
    val from = chapterNumber(titles[order[first]]) ?: (order[first] + 1)
    val to = chapterNumber(titles[order[last]]) ?: (order[last] + 1)
    return "$from – $to"
}

@Composable
fun Pager(
    titles: List<String>, order: List<Int>, page: Int, pages: Int,
    onTurn: (Int) -> Unit, onJump: () -> Unit, fill: Color = Bar,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PagerKey(Glyph.LEFT, "Earlier page", page > 0, fill) { onTurn(page - 1) }
        Box(
            Modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(fill).clickable(onClick = onJump).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Chapters ${pageRange(titles, order, page)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Icon(Glyph.DOWN, Modifier.padding(start = 6.dp), size = 14.dp)
            }
        }
        PagerKey(Glyph.RIGHT, "Later page", page < pages - 1, fill) { onTurn(page + 1) }
    }
}

@Composable
private fun PagerKey(glyph: Glyph, says: String, enabled: Boolean, fill: Color, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.shrinkOnPress(press).size(44.dp).clip(RoundedCornerShape(12.dp)).background(fill)
            .clickable(press, LocalIndication.current, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, size = 20.dp, color = if (enabled) Ink else Line, says = says) }
}

/** A small labelled button above a chapter list. */
@Composable
fun ListTool(glyph: Glyph, text: String, fill: Color = Bar, onClick: () -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(12.dp)).background(fill).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(glyph, size = 16.dp)
    Text(text, fontSize = 13.sp, modifier = Modifier.padding(start = 7.dp))
}

/** Asks for a chapter number and hands [onFound] its index, or null if the book has no such chapter. */
@Composable
fun GoToChapter(titles: List<String>, onDismiss: () -> Unit, onFound: (Int?, String) -> Unit) {
    var text by remember { mutableStateOf("") }
    fun go() {
        val number = text.toIntOrNull()
        val index = titles.indexOfFirst { chapterNumber(it) == number }.takeIf { it >= 0 }
            ?: number?.minus(1)?.takeIf { it in titles.indices }
        onFound(index, text)
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to chapter") },
        text = {
            OutlinedTextField(
                text, { text = it.filter(Char::isDigit).take(6) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
            )
        },
        confirmButton = { TextButton(onClick = ::go) { Text("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** In a merged series, names the file above the first of its chapters as listed. */
@Composable
fun PartHeading(sizes: List<Int>, titles: List<String>, newest: Boolean, index: Int) {
    var start = 0
    sizes.forEachIndexed { i, size ->
        if (index == if (newest) start + size - 1 else start) {
            val range = chapterRange(titles.subList(start.coerceAtMost(titles.size), (start + size).coerceAtMost(titles.size)))
            Text(
                "FILE ${i + 1}" + (range?.let { " · CHAPTERS ${it.first}–${it.last}" } ?: ""),
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted,
                modifier = Modifier.padding(start = 22.dp, top = 6.dp, bottom = 8.dp),
            )
        }
        start += size
    }
}
