@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.novelreader.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/**
 * The reader's own order of books, changed by dragging. [shown] is every book on the device in the
 * order Home has them; [onArrange] is given all their ids after each move.
 */
@Composable
fun ArrangeSheet(
    shown: List<Book>, categories: List<String>, startCategory: String?, authorOf: (Book) -> String,
    cover: @Composable (Book, Modifier) -> Unit, onArrange: (List<String>) -> Unit, onDismiss: () -> Unit,
) {
    var order by remember { mutableStateOf(shown) }
    var category by remember { mutableStateOf(startCategory) }
    /** What is being searched for, or null when not searching. */
    var query by remember { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    /** How far the held row is from its place in the list, in pixels. */
    var offset by remember { mutableFloatStateOf(0f) }
    var moved by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    val search = query?.trim()
    val visible = order.filter { book ->
        if (search != null) (book.title + " " + authorOf(book)).contains(search, ignoreCase = true)
        else category == null || book.category == category
    }

    /** Puts [id] where [other] is: after it when moving down, before it when moving up. */
    fun move(id: String, other: String) {
        val from = order.indexOfFirst { it.id == id }
        val to = order.indexOfFirst { it.id == other }
        if (from < 0 || to < 0 || from == to) return
        // The list keeps its first row in view by following it, which must not happen when that row moves.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        moved = true
    }

    /** Swaps the held row with whichever row its middle is now over. */
    fun settle() {
        val id = dragging ?: return
        val rows = list.layoutInfo.visibleItemsInfo
        val held = rows.firstOrNull { it.key == id } ?: return
        // Not until the last swap has been laid out.
        if (order.filter { category == null || it.category == category }.indexOfFirst { it.id == id } != held.index) return
        val middle = held.offset + offset + held.size / 2
        val over = rows.firstOrNull { it.key != id && middle >= it.offset && middle < it.offset + it.size } ?: return
        offset -= over.offset - held.offset
        move(id, over.key as String)
    }

    fun drop() {
        dragging = null
        offset = 0f
        if (moved) onArrange(order.map { it.id })
        moved = false
    }

    // Scrolls while the held row is near the top or bottom of the list.
    LaunchedEffect(dragging) {
        val id = dragging ?: return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val info = list.layoutInfo
            val held = info.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val top = held.offset + offset
            val step = held.size / 6f
            val by = when {
                top < info.viewportStartOffset && offset < 0 -> -step
                top + held.size > info.viewportEndOffset && offset > 0 -> step
                else -> continue
            }
            offset += list.scrollBy(by)
            settle()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Bar,
    ) {
        Column(Modifier.fillMaxHeight(0.9f).padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val typed = query
                if (typed == null) {
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text("Arrange books", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Hold ≡ and drag", fontSize = 12.sp, color = Muted)
                    }
                    IconTap(Glyph.SEARCH, "Search") { query = "" }
                } else {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    OutlinedTextField(
                        typed, { query = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                        placeholder = { Text("Title or author") }, shape = RoundedCornerShape(14.dp),
                        trailingIcon = { IconTap(Glyph.CLOSE, "Close search") { query = null } },
                    )
                }
                Text(
                    "Done", color = Page, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    modifier = Modifier.padding(start = 10.dp).clip(RoundedCornerShape(12.dp)).background(Accent)
                        .clickable(onClick = onDismiss).padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
            if (query == null) {
                Row(Modifier.padding(bottom = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf<String?>(null) + categories).forEach { name ->
                        Text(
                            name ?: "All", fontSize = 13.sp, color = if (name == category) Page else Ink,
                            fontWeight = if (name == category) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (name == category) Accent else CardFill)
                                .clickable { category = name }.padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
            }
            if (visible.isEmpty()) Text(if (search != null) "No matches" else "No books here", color = Muted, modifier = Modifier.padding(4.dp))
            LazyColumn(Modifier.weight(1f), state = list) {
                items(visible, key = { it.id }) { book ->
                    val held = book.id == dragging
                    val begin by rememberUpdatedState {
                        dragging = book.id
                        offset = 0f
                    }
                    val drag by rememberUpdatedState { by: Float ->
                        offset += by
                        settle()
                    }
                    val end by rememberUpdatedState(::drop)
                    val shape = RoundedCornerShape(14.dp)
                    Box(
                        (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = offset; scaleX = 1.02f; scaleY = 1.02f }
                        else Modifier.animateItem()).padding(bottom = 8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().height(68.dp).clip(shape).background(if (held) Selected else CardFill)
                                .border(1.dp, if (held) Accent else Color.Transparent, shape).padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            cover(book, Modifier.size(36.dp, 52.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(book.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(book.status, fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconTap(Glyph.TO_TOP, "Move ${book.title} to the top", enabled = book.id != order.firstOrNull()?.id) {
                                move(book.id, order.first().id)
                                drop()
                            }
                            if (query == null) {
                                Box(
                                    Modifier.size(48.dp, 68.dp).pointerInput(book.id) {
                                        detectDragGestures(
                                            onDragStart = { begin() }, onDragEnd = { end() }, onDragCancel = { end() },
                                        ) { change, amount -> change.consume(); drag(amount.y) }
                                    },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Glyph.LINES, size = 22.dp, color = Accent, says = "Drag to move") }
                            }
                        }
                    }
                }
            }
        }
    }
}
