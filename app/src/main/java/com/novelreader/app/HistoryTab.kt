package com.novelreader.app

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun HistoryTab(
    books: List<Book>,
    history: List<Session>,
    cover: @Composable (Book, Modifier) -> Unit,
    onRead: (Book, Int) -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    var clearing by remember { mutableStateOf(false) }
    // Worked out once for each change, not every time the screen is redrawn.
    val byId = remember(books) { books.associateBy { it.id } }
    val zone = remember { ZoneId.systemDefault() }
    val today = dayOf(System.currentTimeMillis(), zone)
    val totals = remember(history, today) { stats(history, System.currentTimeMillis(), zone) }
    val days = remember(history, byId) { history.asReversed().filter { it.book in byId }.groupBy { dayOf(it.start, zone) }.toList() }
    val byBook = remember(totals, byId) { totals.books.filter { it.first in byId } }
    val clock = remember { DateFormat.getTimeFormat(context) }

    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("History", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (history.isNotEmpty()) TextButton(onClick = { clearing = true }) { Text("Clear", color = Muted) }
    }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(duration(totals.today) to "Today", duration(totals.week) to "Last 7 days", "${totals.chapters}" to "Chapters").forEach { (value, name) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(CardFill).padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Accent)
                        Text(name, fontSize = 12.sp, color = Muted)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val most = totals.days.max().coerceAtLeast(1)
                totals.days.forEachIndexed { i, seconds ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.height(70.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                            Box(
                                Modifier.fillMaxWidth().fillMaxHeight((seconds.toFloat() / most).coerceAtLeast(0.03f))
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(if (seconds > 0) Accent else Track)
                            )
                        }
                        val day = LocalDate.ofEpochDay(today - 6 + i).dayOfWeek
                        Text(day.getDisplayName(TextStyle.NARROW, Locale.getDefault()), fontSize = 11.sp, color = Muted)
                    }
                }
            }
        }
        if (days.isEmpty()) item { Text("Chapters you read will show here.", color = Muted, modifier = Modifier.padding(6.dp)) }
        days.forEach { (day, sessions) ->
            item {
                val heading = when (day) {
                    today -> "TODAY"
                    today - 1 -> "YESTERDAY"
                    else -> DateUtils.formatDateTime(context, sessions.first().start, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY).uppercase()
                }
                Text(heading, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
            }
            items(sessions, contentType = { "session" }) { session ->
                val book = byId.getValue(session.book)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardFill)
                        .clickable { onRead(book, session.chapter) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    cover(book, Modifier.size(44.dp, 62.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(session.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(book.title, fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${clock.format(session.start)} · ${duration(session.seconds)}", fontSize = 12.sp, color = Muted)
                    }
                    Icon(Glyph.PLAY, Modifier.padding(end = 8.dp), size = 20.dp, color = Accent)
                }
            }
        }
        if (byBook.isNotEmpty()) {
            item { Text("BY BOOK", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(start = 6.dp, top = 8.dp)) }
            items(byBook, contentType = { "total" }) { (id, seconds) ->
                val book = byId.getValue(id)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardFill).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    cover(book, Modifier.size(44.dp, 62.dp))
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(book.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(duration(seconds), fontSize = 12.sp, color = Muted)
                    }
                }
            }
        }
    }

    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear history?") },
            text = { Text("Removes the history and time read. Your places in books and read marks stay.") },
            confirmButton = { TextButton(onClick = { onClear(); clearing = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
        )
    }
}
