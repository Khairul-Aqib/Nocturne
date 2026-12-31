@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.novelreader.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A book's cover, description and chapters. */
class BookActivity : AppCompatActivity() {
    private val library by lazy { Library(applicationContext) }
    private val id by lazy { intent.getStringExtra(ReaderActivity.BOOK_ID).orEmpty() }

    private var book by mutableStateOf<Book?>(null)
    private var titles by mutableStateOf(emptyList<String>())
    private var author by mutableStateOf("")
    private var fileAbout by mutableStateOf<String?>(null)
    private var read by mutableStateOf(emptySet<Int>())
    private var newest by mutableStateOf(false)
    private var selected by mutableStateOf(emptySet<Int>())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        slideScreen()
        book = library.book(id) ?: return finish()
        val cover = BitmapFactory.decodeFile(library.coverFile(id).path)
        // Shrinking and re-stretching the cover blurs it on every Android version.
        val backdrop = cover?.let { Bitmap.createScaledBitmap(it, 24, 36, true) }
        setContent {
            // A sync may bring a place or read marks from another device while this page is open.
            LaunchedEffect(Cloud.version) {
                book = library.book(id) ?: book
                read = library.readChapters(id)
            }
            DarkTheme { Screen(cover?.asImageBitmap(), backdrop?.asImageBitmap()) }
        }

        newest = library.prefs.getBoolean("newestFirst", false)
        val saved = book?.let(library::savedDetails)
        if (saved != null) return show(saved)
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val publication = library.open(library.file(id))
                    try {
                        library.saveDetails(id, publication)
                    } finally {
                        publication.close()
                    }
                }
            }.onSuccess(::show).onFailure {
                Toast.makeText(this@BookActivity, "Could not open book: ${it.message}", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun show(details: Details) {
        author = details.author
        fileAbout = details.about
        titles = details.titles
    }

    override fun onResume() {
        super.onResume()
        Cloud.start(this)
        Cloud.sync()
        book = library.book(id) ?: book
        read = library.readChapters(id)
    }

    private fun mark(chapters: Iterable<Int>, asRead: Boolean) {
        read = if (asRead) read + chapters else read - chapters.toSet()
        library.saveRead(id, read)
        selected = emptySet()
    }

    private fun open(chapter: Int? = null) {
        val intent = Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.BOOK_ID, id)
        if (chapter != null) intent.putExtra(ReaderActivity.CHAPTER, chapter)
        startActivity(intent)
    }

    private fun describe(text: String) {
        val current = library.book(id) ?: return
        val updated = current.copy(about = text.trim().ifEmpty { null })
        library.save(updated)
        book = updated
    }

    @Composable
    private fun Screen(cover: ImageBitmap?, backdrop: ImageBitmap?) {
        val book = book ?: return
        val started = book.locator != null
        val current = if (started) (book.chapter - 1).coerceAtLeast(0) else -1
        val pages = (titles.size + PER_PAGE - 1) / PER_PAGE
        var page by remember { mutableIntStateOf(0) }
        var jumping by remember { mutableStateOf(false) }
        var editing by remember { mutableStateOf(false) }
        var hiding by remember { mutableStateOf(false) }
        var going by remember { mutableStateOf(false) }
        var splitting by remember { mutableStateOf(false) }
        /** A chapter to scroll to once its page is showing. */
        var target by remember { mutableStateOf<Int?>(null) }
        val order = remember(titles.size, newest) { if (newest) titles.indices.reversed().toList() else titles.indices.toList() }
        val selecting = selected.isNotEmpty()
        BackHandler(selecting) { selected = emptySet() }
        // Title bar plus pager; an estimate until both have been measured.
        var pinnedHeight by remember { mutableIntStateOf((140 * resources.displayMetrics.density).toInt()) }
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()

        // Items before the chapters: 0 header, 1 description, 2 pager.
        val pinned by remember {
            derivedStateOf {
                val pager = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 2 }
                list.firstVisibleItemIndex > 2 || (pager != null && pager.offset <= pinnedHeight - pager.size)
            }
        }
        val solid by remember {
            derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 80 }
        }

        // Land on the page holding the current chapter.
        LaunchedEffect(current, titles.size, newest) {
            if (titles.isEmpty()) return@LaunchedEffect
            val position = order.indexOf(current).coerceAtLeast(0)
            page = position / PER_PAGE
            val row = position - page * PER_PAGE
            if (row > 4) list.scrollToItem(3 + row - 2, -pinnedHeight) else list.scrollToItem(0)
        }
        LaunchedEffect(target) {
            val position = order.indexOf(target ?: return@LaunchedEffect)
            if (position >= 0) {
                page = position / PER_PAGE
                withFrameNanos { }
                list.scrollToItem(3 + position % PER_PAGE, -pinnedHeight)
            }
            target = null
        }

        // Where the chapter rows are, in screen widths from their place.
        val slide = remember { Animatable(0f) }
        fun turn(to: Int) {
            if (to == page) return
            val direction = if (to > page) 1f else -1f
            scope.launch {
                slide.animateTo(-direction, tween(MOVE / 2))
                page = to
                if (pinned) list.scrollToItem(3, -pinnedHeight)
                slide.snapTo(direction)
                slide.animateTo(0f, tween(MOVE))
            }
        }

        Box(Modifier.fillMaxSize().background(Page)) {
            LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), state = list) {
                item { Header(book, cover, backdrop) }
                item { Description(book.about ?: fileAbout) { editing = true } }
                item {
                    if (titles.isEmpty()) Text("Loading chapters…", color = Muted, modifier = Modifier.padding(22.dp))
                    else Column {
                        Tools { going = true }
                        Pager(titles, order, page, pages, ::turn, { jumping = true })
                    }
                }
                val first = page * PER_PAGE
                val count = (order.size - first).coerceIn(0, PER_PAGE)
                items(count, key = { order[first + it] }) {
                    val index = order[first + it]
                    Column(Modifier.animateItem().graphicsLayer { translationX = slide.value * size.width }) {
                        PartHeading(book.sizes, titles, newest, index)
                        ChapterRow(index, current)
                    }
                }
                item { Spacer(Modifier.height(104.dp)) }
            }

            Column(Modifier.fillMaxWidth().onSizeChanged { if (pinned) pinnedHeight = it.height }) {
                if (selecting) SelectionBar() else TopBar(
                    book.title, solid || pinned, { editing = true }, { hiding = true },
                    if (book.parts.isEmpty()) null else ({ splitting = true }),
                )
                if (pinned && titles.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().background(Page)) { Pager(titles, order, page, pages, ::turn, { jumping = true }) }
                }
            }

            AnimatedVisibility(
                selecting, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(MOVE)) { it }, exit = slideOutVertically(tween(MOVE)) { it },
            ) { SelectionActions(Modifier) }
            if (!selecting) {
                CatButton(
                    if (started) "Resume" else "Start reading",
                    Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                    icon = Glyph.PLAY,
                ) { open() }
            }
        }

        if (jumping) {
            ModalBottomSheet(onDismissRequest = { jumping = false }) {
                Text("Jump to", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
                LazyVerticalGrid(
                    GridCells.Fixed(2), Modifier.padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(pages) { i ->
                        Box(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(if (i == page) Accent else Selected)
                                .clickable { jumping = false; turn(i) }.padding(12.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(pageRange(titles, order, i), color = if (i == page) Page else Ink, fontSize = 14.sp) }
                    }
                }
            }
        }

        if (going) {
            GoToChapter(titles, onDismiss = { going = false }) { index, typed ->
                if (index == null) Toast.makeText(this, "No chapter $typed in this book", Toast.LENGTH_SHORT).show() else target = index
            }
        }

        if (splitting) {
            AlertDialog(
                onDismissRequest = { splitting = false },
                title = { Text("Split the series?") },
                text = { Text("The books go back on the shelf separately, with their read marks and your place.") },
                confirmButton = { TextButton(onClick = { library.split(id); finish() }) { Text("Split") } },
                dismissButton = { TextButton(onClick = { splitting = false }) { Text("Cancel") } },
            )
        }

        if (hiding) HiddenTextScreen(library, id) { hiding = false }

        if (editing) {
            var text by remember { mutableStateOf(book.about ?: fileAbout.orEmpty()) }
            AlertDialog(
                onDismissRequest = { editing = false },
                title = { Text("Description") },
                text = {
                    OutlinedTextField(
                        text, { text = it }, Modifier.fillMaxWidth().height(220.dp),
                        placeholder = { Text("Type or paste a description…") },
                    )
                },
                confirmButton = { TextButton(onClick = { describe(text); editing = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
            )
        }
    }

    @Composable
    private fun TopBar(title: String, solid: Boolean, onEdit: () -> Unit, onHidden: () -> Unit, onSplit: (() -> Unit)?) {
        var menu by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().background(if (solid) Bar else Color.Transparent).statusBarsPadding().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTap(Glyph.BACK, "Back", onClick = ::finish)
            Text(
                if (solid) title else "", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Box {
                IconTap(Glyph.MORE, "More") { menu = true }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem({ Text("Edit description") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem({ Text("Hidden text") }, onClick = { menu = false; onHidden() })
                    if (onSplit != null) DropdownMenuItem({ Text("Split back into separate books") }, onClick = { menu = false; onSplit() })
                }
            }
        }
    }

    @Composable
    private fun Header(book: Book, cover: ImageBitmap?, backdrop: ImageBitmap?) {
        Box(Modifier.fillMaxWidth()) {
            if (backdrop != null) {
                Image(backdrop, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = 0.45f)
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Page)))
            Row(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 60.dp, bottom = 20.dp)) {
                Box(Modifier.size(108.dp, 154.dp).clip(RoundedCornerShape(12.dp)).background(Bar)) {
                    if (cover != null) Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.padding(start = 16.dp)) {
                    Text(book.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    val by = book.author ?: author
                    if (by.isNotEmpty()) Text(by, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 10.dp))
                    val count = if (titles.isEmpty()) book.chapterCount else titles.size
                    Text(
                        "$count chapters" + (book.label?.let { " · On ${it.replaceFirstChar(Char::lowercase)}" } ?: ""),
                        fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }

    @Composable
    private fun Description(text: String?, onAdd: () -> Unit) {
        var open by remember { mutableStateOf(false) }
        var long by remember { mutableStateOf(false) }
        if (text == null) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                    .clip(RoundedCornerShape(16.dp)).background(CardFill).border(1.dp, Line, RoundedCornerShape(16.dp))
                    .clickable(onClick = onAdd).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Glyph.PLUS, color = Accent)
                Column(Modifier.padding(start = 14.dp)) {
                    Text("Add description", fontSize = 14.sp)
                    Text("Type or paste a summary", fontSize = 12.sp, color = Muted)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 20.dp, end = 20.dp, bottom = 14.dp)) {
                Text(
                    text, fontSize = 14.sp, lineHeight = 22.sp,
                    maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!open) long = it.hasVisualOverflow },
                )
                if (long) Text(if (open) "Less" else "More", color = Accent, fontSize = 13.sp, modifier = Modifier.align(Alignment.End).padding(top = 4.dp))
            }
        }
    }

    @Composable
    private fun Tools(onGo: () -> Unit) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            ListTool(Glyph.SEARCH, "Go to chapter", onClick = onGo)
            ListTool(if (newest) Glyph.ARROW_UP else Glyph.ARROW_DOWN, if (newest) "Newest first" else "Oldest first") {
                newest = !newest
                library.prefs.edit().putBoolean("newestFirst", newest).apply()
            }
        }
    }

    @Composable
    private fun SelectionBar() {
        Row(Modifier.fillMaxWidth().background(Bar).statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(Glyph.CLOSE, "Stop selecting") { selected = emptySet() }
            Text("${selected.size} selected", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            TextButton(onClick = { selected = titles.indices.toSet() }) { Text("All", color = Ink) }
        }
    }

    @Composable
    private fun SelectionActions(modifier: Modifier) {
        Row(modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Bar).padding(6.dp)) {
            val each = Modifier.weight(1f)
            BarAction(Glyph.EYE, "Mark read", each) { mark(selected, true) }
            BarAction(Glyph.EYE_OFF, "Mark unread", each) { mark(selected, false) }
            BarAction(Glyph.UP_TO, "Read up to here", each) { mark(0..selected.max(), true) }
        }
    }

    @Composable
    private fun ChapterRow(index: Int, current: Int) {
        val now = index == current
        val done = index in read
        val picked = index in selected
        fun toggle() {
            selected = if (picked) selected - index else selected + index
        }
        val shape = RoundedCornerShape(14.dp)
        val press = remember { MutableInteractionSource() }
        Row(
            Modifier.shrinkOnPress(press).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).clip(shape)
                .background(if (now || picked) Selected else CardFill)
                .border(1.dp, if (picked) Accent else if (now) Accent.copy(alpha = 0.45f) else Color.Transparent, shape)
                .combinedClickable(
                    interactionSource = press,
                    indication = LocalIndication.current,
                    onClick = { if (selected.isEmpty()) open(index) else toggle() },
                    onLongClick = { toggle() },
                ).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val badge = if (now) Modifier.catEars(14.dp, 12.dp, 8.dp, 0.dp) else Modifier
            Box(
                badge.size(36.dp, 32.dp).clip(RoundedCornerShape(10.dp)).background(if (now) Accent else Bar),
                contentAlignment = Alignment.Center,
            ) { Text("${chapterNumber(titles[index]) ?: (index + 1)}", fontSize = 12.sp, color = if (now) Page else Muted) }
            Text(
                chapterLabel(titles[index]), Modifier.weight(1f).padding(start = 14.dp), fontSize = 15.sp,
                color = if (now) Accent else if (done) Faded else Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (picked) Icon(Glyph.CHECK, size = 20.dp, color = Accent, says = "Selected")
            else if (now) Text("Reading", fontSize = 12.sp, color = Accent)
            else if (done) Paw()
        }
    }
}
