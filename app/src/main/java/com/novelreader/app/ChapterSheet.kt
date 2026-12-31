@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.novelreader.app

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The chapter list, over the page being read. It opens at the [current] chapter. */
@Composable
fun ChapterSheet(
    titles: List<String>, sizes: List<Int>, current: Int, read: Set<Int>, startNewest: Boolean,
    onNewest: (Boolean) -> Unit, onPick: (Int) -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var newest by remember { mutableStateOf(startNewest) }
    val order = remember(titles.size, newest) { if (newest) titles.indices.reversed().toList() else titles.indices.toList() }
    val pages = (titles.size + PER_PAGE - 1) / PER_PAGE
    var page by remember { mutableStateOf(order.indexOf(current).coerceAtLeast(0) / PER_PAGE) }
    /** The chapter to scroll to once its page is showing. */
    var target by remember { mutableStateOf<Int?>(current) }
    var going by remember { mutableStateOf(false) }
    var jumping by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    fun turn(to: Int) {
        page = to
        list.requestScrollToItem(0)
    }
    LaunchedEffect(target, order) {
        val position = order.indexOf(target ?: return@LaunchedEffect)
        if (position >= 0) {
            page = position / PER_PAGE
            // A couple of earlier chapters stay in view above it.
            list.scrollToItem((position % PER_PAGE - 2).coerceAtLeast(0))
        }
        target = null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Bar,
    ) {
        Column(Modifier.fillMaxHeight(0.85f)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Chapters", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                ListTool(Glyph.SEARCH, "Go to", Selected) { going = true }
                ListTool(if (newest) Glyph.ARROW_UP else Glyph.ARROW_DOWN, if (newest) "Newest first" else "Oldest first", Selected) {
                    newest = !newest
                    onNewest(newest)
                    target = current
                }
            }
            Box(Modifier.align(Alignment.End)) {
                Pager(titles, order, page, pages, ::turn, { jumping = true }, fill = Selected)
                DropdownMenu(jumping, onDismissRequest = { jumping = false }, modifier = Modifier.heightIn(max = 360.dp)) {
                    repeat(pages) { i ->
                        DropdownMenuItem(
                            { Text(pageRange(titles, order, i), color = if (i == page) Accent else Ink) },
                            onClick = { jumping = false; turn(i) },
                        )
                    }
                }
            }
            val first = page * PER_PAGE
            val count = (order.size - first).coerceIn(0, PER_PAGE)
            LazyColumn(Modifier.weight(1f), state = list) {
                items(count, key = { order[first + it] }) {
                    val index = order[first + it]
                    Column {
                        PartHeading(sizes, titles, newest, index)
                        SheetRow(titles[index], index, index == current, index in read) { onPick(index) }
                    }
                }
            }
        }
    }

    if (going) {
        GoToChapter(titles, onDismiss = { going = false }) { index, typed ->
            if (index == null) Toast.makeText(context, "No chapter $typed in this book", Toast.LENGTH_SHORT).show() else target = index
        }
    }
}

@Composable
private fun SheetRow(title: String, index: Int, now: Boolean, done: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).clip(shape)
            .background(if (now) Selected else CardFill)
            .border(1.dp, if (now) Accent.copy(alpha = 0.45f) else Color.Transparent, shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp, 32.dp).clip(RoundedCornerShape(10.dp)).background(if (now) Accent else Bar),
            contentAlignment = Alignment.Center,
        ) { Text("${chapterNumber(title) ?: (index + 1)}", fontSize = 12.sp, color = if (now) Page else Muted) }
        Text(
            chapterLabel(title), Modifier.weight(1f).padding(start = 14.dp), fontSize = 15.sp,
            color = if (now) Accent else if (done) Faded else Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (now) Text("Reading", fontSize = 12.sp, color = Accent) else if (done) Paw()
    }
}
