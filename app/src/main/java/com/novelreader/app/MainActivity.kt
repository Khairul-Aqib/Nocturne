@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.novelreader.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.scale
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Danger = Color(0xFFFF9A9A)

class MainActivity : AppCompatActivity() {
    private val library by lazy { Library(applicationContext) }
    private val prefs by lazy { getSharedPreferences("library", MODE_PRIVATE) }
    private var books by mutableStateOf(emptyList<Book>())
    private var sort by mutableStateOf(Sort.RECENT)
    private var selected by mutableStateOf(emptySet<String>())
    private var editing by mutableStateOf<Book?>(null)
    private var history by mutableStateOf(emptyList<Session>())
    private var categories by mutableStateOf(emptyList<String>())
    private var grid by mutableStateOf(true)
    /** The category tab picked on the home screen; null shows everything. */
    private var category by mutableStateOf<String?>(null)
    /** What is being searched for, or null when not searching. */
    private var query by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        Cloud.start(this)
        sort = Sort.entries.firstOrNull { it.name == prefs.getString("sort", null) } ?: Sort.RECENT
        setContent { DarkTheme { Root() } }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        Cloud.sync()
    }

    private fun refresh() {
        books = library.shelf()
        // The history can be long, so it is read in the background.
        lifecycleScope.launch { history = withContext(Dispatchers.IO) { library.history() } }
        categories = library.categories()
        grid = library.prefs.getBoolean("grid", true)
        if (category !in categories) category = null
        selected = selected.filter { id -> books.any { it.id == id } }.toSet()
    }

    private fun sortBy(new: Sort) {
        sort = new
        prefs.edit().putString("sort", new.name).apply()
    }

    private fun toggle(id: String) {
        selected = if (id in selected) selected - id else selected + id
    }

    private fun open(book: Book) =
        startActivity(Intent(this, BookActivity::class.java).putExtra(ReaderActivity.BOOK_ID, book.id))

    /** Opens the reader at [chapter], keeping the exact place if that is where the book was left. */
    private fun read(book: Book, chapter: Int = book.chapter - 1) {
        val intent = Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.BOOK_ID, book.id)
        if (book.locator == null || chapter != book.chapter - 1) intent.putExtra(ReaderActivity.CHAPTER, chapter)
        startActivity(intent)
    }

    @Composable
    private fun Root() {
        var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
        var deleting by remember { mutableStateOf(false) }
        var filing by remember { mutableStateOf(false) }
        var merging by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var adding by remember { mutableStateOf(false) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            adding = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { library.import(uri) } }
                    .onFailure {
                        Toast.makeText(this@MainActivity, "Could not add book: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                refresh()
                adding = false
            }
        }
        // A sync or a download may have changed the library.
        LaunchedEffect(Cloud.version) { refresh() }
        LaunchedEffect(Cloud.continued) {
            val from = Cloud.continued ?: return@LaunchedEffect
            Cloud.continued = null
            Toast.makeText(this@MainActivity, "Continued from your other device: Chapter ${from.chapter}, ${from.percent}%", Toast.LENGTH_LONG).show()
        }
        fun add() {
            if (!adding) picker.launch(arrayOf("application/epub+zip", "application/octet-stream"))
        }
        val selecting = selected.isNotEmpty()
        // Nothing on this device or in Drive: the screen itself offers to add, so the button is left off.
        val empty = books.isEmpty() && Cloud.books.isEmpty()
        BackHandler(selecting) { selected = emptySet() }
        BackHandler(!selecting && query != null) { query = null }
        BackHandler(!selecting && tab != Tab.HOME) { tab = Tab.HOME }

        editing?.let { book ->
            EditBook(library, book) {
                editing = null
                selected = emptySet()
                refresh()
                Cloud.sync()
            }
            return
        }

        Scaffold(
            bottomBar = {
                AnimatedContent(
                    selecting,
                    transitionSpec = { slideInVertically(tween(MOVE)) { it } togetherWith slideOutVertically(tween(MOVE)) { it } },
                    label = "bottom bar",
                ) { picking ->
                    if (picking) {
                        SelectionActions(onCategorize = { filing = true }, onMerge = { merging = true }, onDelete = { deleting = true })
                    } else {
                        NavBar(tab) {
                            tab = it
                            query = null
                            refresh()
                        }
                    }
                }
            },
            floatingActionButton = {
                if (tab == Tab.HOME && !selecting && query == null && !empty) {
                    CatButton(if (adding) "Adding…" else "Add book", icon = Glyph.PLUS, onClick = ::add)
                }
            },
        ) { padding ->
            AnimatedContent(
                tab,
                Modifier.fillMaxSize().padding(padding),
                transitionSpec = { fadeIn(tween(MOVE)) + slideInVertically(tween(MOVE)) { it / 60 } togetherWith fadeOut(tween(MOVE / 2)) },
                label = "tab",
            ) { shownTab -> Column(Modifier.fillMaxSize()) {
                when (shownTab) {
                    Tab.HOME -> Home(adding, ::add)
                    Tab.HISTORY -> HistoryTab(
                        books, history, { book, modifier -> Cover(book, modifier) }, ::read,
                        onClear = { library.saveHistory(emptyList()); refresh() },
                    )
                    Tab.SETTINGS -> SettingsTab(
                        library, grid,
                        onGrid = { grid = it; library.prefs.edit().putBoolean("grid", it).apply() },
                        onRestored = { runOnUiThread { refresh() } },
                    )
                }
            } }
        }

        if (filing) CategorizeDialog { filing = false }
        if (merging) MergeDialog { merging = false }

        if (deleting) {
            val count = selected.size
            AlertDialog(
                onDismissRequest = { deleting = false },
                title = { Text(if (count == 1) "Delete 1 book?" else "Delete $count books?") },
                text = { Text("Removes ${if (count == 1) "it and your reading position" else "them and your reading positions"} from Nocturne. The original files stay on your phone." + if (Cloud.books.any { it.id in selected }) " The copy in Drive stays too." else "") },
                confirmButton = {
                    TextButton(onClick = {
                        library.delete(selected)
                        selected = emptySet()
                        refresh()
                        deleting = false
                    }) { Text("Delete", color = Danger) }
                },
                dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
            )
        }
    }

    @Composable
    private fun Heading(text: String, extra: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            extra()
        }
    }

    @Composable
    private fun Home(adding: Boolean, onAdd: () -> Unit) {
        val search = query
        if (selected.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTap(Glyph.CLOSE, "Stop selecting", tile = true) { selected = emptySet() }
                Text("${selected.size} selected", Modifier.weight(1f).padding(start = 8.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { selected = books.map { it.id }.toSet() }) { Text("All", color = Ink) }
            }
        } else if (search != null) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                search, { query = it }, Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus), singleLine = true,
                placeholder = { Text("Title or author") }, shape = RoundedCornerShape(16.dp),
                trailingIcon = if (search.isEmpty()) null else ({ IconTap(Glyph.CLOSE, "Clear search") { query = "" } }),
                leadingIcon = { IconTap(Glyph.BACK, "Close search") { query = null } },
            )
        } else {
            var menu by remember { mutableStateOf(false) }
            var arranging by remember { mutableStateOf(false) }
            if (arranging) {
                ArrangeSheet(
                    remember { sorted(books, sort) }, categories, category,
                    authorOf = { it.author ?: library.fileAuthor(it.id) },
                    cover = { book, modifier -> Cover(book, modifier) },
                    onArrange = {
                        library.arrange(it)
                        sortBy(Sort.CUSTOM)
                        refresh()
                    },
                    onDismiss = { arranging = false },
                )
            }
            Heading("My novels") {
                PeekingCat(Modifier.padding(start = 14.dp))
                Box(Modifier.weight(1f))
                IconTap(Glyph.SEARCH, "Search", tile = true) { query = "" }
                Box {
                    IconTap(Glyph.SORT, "Sort", tile = true, on = menu) { menu = true }
                    DropdownMenu(
                        menu, onDismissRequest = { menu = false }, modifier = Modifier.width(220.dp).padding(horizontal = 8.dp),
                        shape = RoundedCornerShape(20.dp), containerColor = Bar, border = BorderStroke(1.dp, Track),
                    ) {
                        Text("Sort by", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                        Sort.entries.forEach {
                            val glyph = when (it) {
                                Sort.RECENT -> Glyph.CLOCK
                                Sort.TITLE -> Glyph.LETTERS
                                Sort.ADDED -> Glyph.CALENDAR
                                Sort.CUSTOM -> Glyph.LINES
                            }
                            ChoiceRow(glyph, it.label, it == sort) { menu = false; sortBy(it) }
                        }
                        if (books.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Track)
                            ChoiceRow(Glyph.LINES, "Arrange books\u2026", false) { menu = false; arranging = true }
                        }
                    }
                }
            }
        }

        val last = books.filter { it.locator != null && it.progress <= 0.995 }.maxByOrNull { it.lastRead }
        val shown = sorted(books, sort).filter { book ->
            if (search != null) {
                val text = book.title + " " + (book.author ?: library.fileAuthor(book.id))
                text.contains(search.trim(), ignoreCase = true)
            } else {
                category == null || book.category == category
            }
        }
        // Books in Drive that aren't on this device follow the ones that are.
        val here = remember(books) { library.books().map { it.id }.toSet() }
        val away = if (selected.isNotEmpty() || (search == null && category != null)) emptyList()
            else Cloud.books.filter { it.id !in here && (search == null || it.title.contains(search.trim(), ignoreCase = true)) }
        var removing by remember { mutableStateOf<CloudBook?>(null) }
        removing?.let { book ->
            AlertDialog(
                onDismissRequest = { removing = null },
                title = { Text("Remove from Drive?") },
                text = { Text("\u201c${book.title}\u201d goes to the bin in your Google Drive. Copies already on your devices stay.") },
                confirmButton = { TextButton(onClick = { Cloud.remove(book.id); removing = null }) { Text("Remove", color = Danger) } },
                dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
            )
        }
        if (search == null && books.isEmpty() && away.isEmpty() && Cloud.books.isEmpty()) {
            val signIn = rememberSignIn()
            EmptyState(
                asleep = true, "No books yet", "Add an EPUB from your phone, or share one to Nocturne from another app.",
                if (adding) "Adding…" else "Add book", Glyph.PLUS, onAdd,
            ) {
                if (Cloud.email == null) {
                    Text(
                        "Sign in to get books from Drive", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = signIn).padding(12.dp),
                    )
                }
            }
            return
        }
        if (!search.isNullOrBlank() && shown.isEmpty() && away.isEmpty()) {
            EmptyState(
                asleep = false, "No matches", "No title or author contains \u201c${search.trim()}\u201d.",
                "Clear search", null, { query = "" },
            )
            return
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (grid && search == null) 2 else 1),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (grid && search == null) 18.dp else 8.dp),
        ) {
            if (selected.isEmpty() && search == null) {
                if (last != null) item(span = { GridItemSpan(maxLineSpan) }) { Continue(last) }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            }
            items(shown, key = { it.id }, contentType = { "book" }) {
                if (grid && search == null) BookCard(it, Modifier.animateItem()) else BookRow(it, Modifier.animateItem())
            }
            items(away, key = { "drive-" + it.id }, contentType = { "drive" }) {
                DriveBook(it, grid && search == null, Modifier.animateItem()) { removing = it }
            }
        }
    }

    /** What Home shows when it has no books to list: a message and the next step. */
    @Composable
    private fun EmptyState(
        asleep: Boolean, title: String, message: String, action: String, glyph: Glyph?, onAction: () -> Unit,
        more: @Composable () -> Unit = {},
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 36.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CatFace(asleep, Modifier.size(84.dp))
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            Text(message, fontSize = 14.sp, lineHeight = 21.sp, color = Muted, textAlign = TextAlign.Center)
            val press = remember { MutableInteractionSource() }
            Row(
                Modifier.padding(top = 22.dp).shrinkOnPress(press).clip(RoundedCornerShape(14.dp)).background(Accent)
                    .clickable(press, LocalIndication.current, onClick = onAction).padding(horizontal = 22.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (glyph != null) Icon(glyph, Modifier.padding(end = 8.dp), size = 16.dp, color = Page)
                Text(action, color = Page, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            more()
        }
    }

    @Composable
    private fun Continue(book: Book) {
        val press = remember { MutableInteractionSource() }
        Row(
            Modifier.shrinkOnPress(press).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Bar)
                .clickable(press, LocalIndication.current) { open(book) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(book, Modifier.size(44.dp, 62.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Continue reading", fontSize = 12.sp, color = Muted)
                Text(book.status, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(book.title, fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Accent).clickable { read(book) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Glyph.PLAY, size = 15.dp, color = Page)
                Text("Resume", color = Page, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }

    @Composable
    private fun BookRow(book: Book, modifier: Modifier) {
        val marked = book.id in selected
        val press = remember { MutableInteractionSource() }
        Row(
            modifier.shrinkOnPress(press).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (marked) Selected else CardFill)
                .combinedClickable(
                    interactionSource = press,
                    indication = LocalIndication.current,
                    onClick = { if (selected.isEmpty()) open(book) else toggle(book.id) },
                    onLongClick = { toggle(book.id) },
                ).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(book, Modifier.size(44.dp, 62.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(book.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(moving(book) ?: book.status, fontSize = 12.sp, color = Muted)
            }
            if (marked) Icon(Glyph.CHECK, color = Accent, says = "Selected")
        }
    }

    @Composable
    private fun DriveBook(book: CloudBook, card: Boolean, modifier: Modifier, onRemove: () -> Unit) {
        val moving = Cloud.transfers[book.id]
        val about = if (moving != null) when {
            moving < 0 -> "Starting…"
            moving >= 1 -> "Finishing…"
            else -> "Downloading ${(moving * 100).toInt()}%"
        }
            else "In Drive · ${android.text.format.Formatter.formatShortFileSize(this, book.size)}"
        val press = remember { MutableInteractionSource() }
        val tap = modifier.shrinkOnPress(press).combinedClickable(
            interactionSource = press, indication = LocalIndication.current,
            onClick = { Cloud.download(book.id) }, onLongClick = onRemove,
        )
        val art: @Composable (Modifier) -> Unit = { size ->
            val file = remember(book.stamp) { Cloud.cover(book.id) }
            val cover = rememberCover(file, resources.displayMetrics.widthPixels / 2)
            Box(size.clip(RoundedCornerShape(12.dp)).background(Bar), contentAlignment = Alignment.Center) {
                if (cover != null) Image(cover, book.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.45f)
                if (moving != null) Transfer(moving, Modifier.align(Alignment.BottomCenter))
            }
        }
        if (card) {
            Column(tap) {
                Box {
                    art(Modifier.fillMaxWidth().aspectRatio(0.7f))
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(8.dp).size(32.dp).clip(RoundedCornerShape(11.dp)).background(Bar)
                            .border(1.dp, Line, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Glyph.DOWNLOAD, size = 18.dp, color = Accent, says = "Download") }
                }
                Text(book.title, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                Text(about, fontSize = 12.sp, color = Muted)
            }
        } else {
            Row(tap.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardFill).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                art(Modifier.size(44.dp, 62.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(book.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(about, fontSize = 12.sp, color = Muted)
                }
                Icon(Glyph.DOWNLOAD, color = Accent, says = "Download")
            }
        }
    }

    private fun moving(book: Book): String? = Cloud.transfers[book.id]?.let {
        if (book.id in Cloud.updating) "Getting new chapters…" else "Uploading ${(it * 100).toInt()}%"
    }

    /** The bar across a cover while its book is being sent or fetched. */
    @Composable
    private fun Transfer(done: Float, modifier: Modifier) {
        val track = modifier.fillMaxWidth().padding(6.dp).height(5.dp).clip(CircleShape).background(Color(0x99000000))
        if (done < 0) {
            // A short length going to and fro, to show that it is working.
            val at by rememberInfiniteTransition(label = "waiting").animateFloat(
                0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "waiting",
            )
            Box(track.drawBehind {
                drawRoundRect(Accent, Offset(at * size.width * 0.68f, 0f), Size(size.width * 0.32f, size.height), CornerRadius(size.height / 2))
            })
        } else {
            Box(track) { Box(Modifier.fillMaxWidth(done.coerceAtMost(1f)).height(5.dp).background(Accent)) }
        }
    }

    @Composable
    private fun CategorizeDialog(onDismiss: () -> Unit) {
        val chosen = books.filter { it.id in selected }.map { it.category }.distinct().singleOrNull()
        var pick by remember { mutableStateOf(chosen) }
        var new by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (selected.size == 1) "Move 1 book to" else "Move ${selected.size} books to") },
            text = {
                var typing by remember { mutableStateOf(false) }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    (listOf<String?>(null) + categories).forEach { name ->
                        val glyph = when (name) {
                            null -> Glyph.NONE
                            "Reading" -> Glyph.BOOK
                            "Finished" -> Glyph.FLAG
                            "Plan to read" -> Glyph.BOOKMARK
                            else -> Glyph.FOLDER
                        }
                        ChoiceRow(glyph, name ?: "No category", pick == name && new.isBlank()) { pick = name; new = "" }
                    }
                    if (typing) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        OutlinedTextField(
                            new, { new = it }, Modifier.fillMaxWidth().padding(top = 6.dp).focusRequester(focus), singleLine = true,
                            placeholder = { Text("New category") }, shape = RoundedCornerShape(13.dp),
                        )
                    } else {
                        Row(
                            Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).clickable { typing = true }
                                .drawBehind {
                                    drawRoundRect(
                                        Line, cornerRadius = CornerRadius(13.dp.toPx()),
                                        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                                    )
                                }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Glyph.PLUS, size = 20.dp, color = Accent)
                            Text("New category", color = Accent, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = new.trim().ifEmpty { pick }
                    if (name != null) library.saveCategories(library.categories() + name)
                    library.setCategory(selected, name)
                    selected = emptySet()
                    refresh()
                    onDismiss()
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }

    @Composable
    private fun MergeDialog(onDismiss: () -> Unit) {
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        val ranges = remember { selected.associateWith { chapterRange(library.savedTitles(it)) } }
        // Starts in chapter order, as far as the books print chapter numbers.
        var order by remember { mutableStateOf(books.filter { it.id in selected }.sortedBy { ranges[it.id]?.first ?: Int.MAX_VALUE }) }
        fun move(from: Int, to: Int) {
            order = order.toMutableList().apply { add(to, removeAt(from)) }
        }
        AlertDialog(
            onDismissRequest = { if (!busy) onDismiss() },
            title = { Text("Merge into one series") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    order.forEachIndexed { i, book ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${i + 1}. ${book.title}", fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val range = ranges[book.id]
                                Text(range?.let { "Chapters ${it.first}–${it.last}" } ?: "${book.chapterCount} pages", fontSize = 12.sp, color = Muted)
                            }
                            IconTap(Glyph.UP, "Move up", enabled = i > 0) { move(i, i - 1) }
                            IconTap(Glyph.DOWN, "Move down", enabled = i < order.lastIndex) { move(i, i + 1) }
                        }
                    }
                    Text(if (busy) "Merging…" else gapNote(order.map { ranges[it.id] }), fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { library.merge(order.map { it.id }) } }
                            .onFailure { Toast.makeText(this@MainActivity, "Could not merge: ${it.message}", Toast.LENGTH_LONG).show() }
                        selected = emptySet()
                        refresh()
                        onDismiss()
                    }
                }) { Text("Merge") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
        )
    }

    @Composable
    private fun Cover(book: Book, modifier: Modifier) {
        // Looking for the file is done once, not on every frame.
        val file = remember(book.id, Cloud.version) { library.coverFile(book.id) }
        val exists = remember(file) { file.exists() }
        // The widest a cover is shown is half the screen.
        val cover = rememberCover(file, resources.displayMetrics.widthPixels / 2)
        Box(modifier.clip(RoundedCornerShape(12.dp)).background(Bar), contentAlignment = Alignment.Center) {
            if (cover != null) {
                Image(cover, book.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (!exists) {
                Text(book.title, fontFamily = FontFamily.Serif, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
            }
        }
    }

    @Composable
    private fun BookCard(book: Book, modifier: Modifier) {
        val marked = book.id in selected
        val press = remember { MutableInteractionSource() }
        Column(
            modifier.shrinkOnPress(press).combinedClickable(
                interactionSource = press,
                indication = LocalIndication.current,
                onClick = { if (selected.isEmpty()) open(book) else toggle(book.id) },
                onLongClick = { toggle(book.id) },
            )
        ) {
            Box {
                val frame = if (marked) Modifier.border(3.dp, Accent, RoundedCornerShape(12.dp)) else Modifier
                Cover(book, Modifier.fillMaxWidth().aspectRatio(0.7f).then(frame))
                Cloud.transfers[book.id]?.let { Transfer(it, Modifier.align(Alignment.BottomCenter)) }
                if (selected.isNotEmpty()) {
                    // Pops as the book is picked.
                    val pop by animateFloatAsState(if (marked) 1f else 0.85f, spring(Spring.DampingRatioMediumBouncy), label = "tick")
                    val square = RoundedCornerShape(10.dp)
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).scale(pop).clip(square)
                            .background(if (marked) Accent else Color(0x77000000)).border(2.dp, if (marked) Accent else Color.White, square),
                        contentAlignment = Alignment.Center,
                    ) { if (marked) Icon(Glyph.CHECK, size = 18.dp, color = Page, says = "Selected") }
                }
            }
            Text(book.title, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
            Text(moving(book) ?: book.status, fontSize = 12.sp, color = Muted)
        }
    }

    @Composable
    private fun SelectionActions(onCategorize: () -> Unit, onMerge: () -> Unit, onDelete: () -> Unit) {
        Row(
            Modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Bar).padding(6.dp),
        ) {
            val each = Modifier.weight(1f)
            BarAction(Glyph.TO_TOP, "To top", each) {
                library.moveToTop(selected)
                sortBy(Sort.CUSTOM)
                selected = emptySet()
                refresh()
            }
            BarAction(Glyph.FOLDER, "Category", each, onClick = onCategorize)
            if (selected.size == 1) BarAction(Glyph.PENCIL, "Edit", each) { editing = library.book(selected.first()) }
            if (selected.size > 1) BarAction(Glyph.MERGE, "Merge", each, onClick = onMerge)
            if (Cloud.signedIn) BarAction(Glyph.UPLOAD, "Upload", each) {
                Cloud.upload(selected.toList())
                selected = emptySet()
            }
            BarAction(Glyph.TRASH, "Delete", each, danger = true, onClick = onDelete)
        }
    }

}
