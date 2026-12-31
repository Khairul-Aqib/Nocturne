@file:OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class)

package com.novelreader.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import org.json.JSONTokener
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color as ReaderColor
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

class ReaderActivity : AppCompatActivity() {
    companion object {
        const val BOOK_ID = "book"
        /** Reading-order index to open at, instead of the saved position. */
        const val CHAPTER = "chapter"
        /** How far past the end of a chapter the finger has to travel to change chapter. */
        private const val PULL_DP = 130
    }

    private val library by lazy { Library(applicationContext) }

    private lateinit var book: Book
    private var publication: Publication? = null
    private var navigator: EpubNavigatorFragment? = null

    private var titles by mutableStateOf(emptyList<String>())
    private var chapter by mutableStateOf(0)
    private var progress by mutableStateOf(0.0)
    private var menu by mutableStateOf(false)
    /** How far through the current chapter, 0 to 1. */
    private var within by mutableStateOf(0f)
    /** The hint shown while pulling: direction, and whether letting go will change chapter. */
    private var pullHint by mutableStateOf<Pair<Int, Boolean>?>(null)
    /** The line under a long press, while its menu is open. */
    private var picked by mutableStateOf<String?>(null)
    private var containing by mutableStateOf<String?>(null)
    private var pickedPage: WebView? = null
    private var openAt = -1

    private lateinit var pageArea: PageSwipe
    private lateinit var pages: FragmentContainerView
    private var pulled = 0f
    private var settling = false
    /** The bar at the top is being held. */
    private var scrubbing = false
    /** The chapter sheet is open. */
    private var listing by mutableStateOf(false)
    /** The page is on screen, so there is something for the bar to show. */
    private var showing by mutableStateOf(false)
    private var reading by mutableStateOf(Reading())
    private var adjusting by mutableStateOf(false)
    /** The picture being looked at full screen. */
    private var zoomed by mutableStateOf<ImageBitmap?>(null)
    /** The chapter whose time is being counted, or -1. */
    private var timed = -1
    private var timedSince = 0L
    private var stopwatch: Stopwatch? = null
    private var checking: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val chosen = if (savedInstanceState == null) intent.getIntExtra(CHAPTER, -1) else -1
        // The navigator needs an opened publication, so it is rebuilt rather than restored.
        super.onCreate(null)
        slideScreen()
        book = intent.getStringExtra(BOOK_ID)?.let(library::book) ?: return finish()
        reading = Reading.load(this)
        keepScreen()
        progress = book.progress
        chapter = (book.chapter - 1).coerceAtLeast(0)
        openAt = chosen
        Cloud.start(this)

        pages = FragmentContainerView(this).apply { id = View.generateViewId() }
        ViewCompat.setOnApplyWindowInsetsListener(pages) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val bar = (CHAPTER_BAR.value * resources.displayMetrics.density).roundToInt()
            view.setPadding(bars.left, bars.top + bar, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val overlay = ComposeView(this).apply { setContent { DarkTheme { Overlay() } } }
        pageArea = PageSwipe(this, gestures).apply { addView(pages) }
        // Keeps the bar in step while the page is being scrolled.
        pageArea.viewTreeObserver.addOnScrollChangedListener {
            if (!settling && !scrubbing && navigator != null) pageArea.scrolled()?.let { within = it }
        }
        setContentView(FrameLayout(this).apply {
            addView(pageArea)
            addView(overlay)
        })

        lifecycleScope.launch {
            // Another device may be further along. Not waited for long, so a poor connection doesn't hold the book up.
            Cloud.sync()?.let { syncing -> withTimeoutOrNull(3000) { syncing.join() } }
            book = library.book(book.id) ?: return@launch finish()
            progress = book.progress
            chapter = (book.chapter - 1).coerceAtLeast(0)
            // Written before the position moves, so that opening far ahead doesn't count as having read up to there.
            library.saveRead(book.id, library.readChapters(book.id))
            runCatching { withContext(Dispatchers.IO) { library.open(library.file(book.id), library.hiddenLines(book.id)) } }
                .onSuccess { show(it, pages.id) }
                .onFailure {
                    Toast.makeText(this@ReaderActivity, "Could not open book: ${it.message}", Toast.LENGTH_LONG).show()
                    finish()
                }
        }
    }

    private suspend fun show(opened: Publication, container: Int) {
        publication = opened
        val saved = opened.readingOrder.getOrNull(openAt)?.let(opened::locatorFromLink)
            ?: book.locator?.let { Locator.fromJSON(JSONObject(it)) }?.takeIf { place ->
                opened.readingOrder.any { it.url().toString() == place.href.toString() }
            }
            // The file was replaced and the saved page is gone: open at the same chapter.
            ?: book.locator?.let { opened.readingOrder.getOrNull(book.chapter - 1)?.let(opened::locatorFromLink) }
        supportFragmentManager.fragmentFactory = EpubNavigatorFactory(opened).createFragmentFactory(
            initialLocator = saved,
            initialPreferences = preferences(),
            // Readium would otherwise turn back a chapter when a short scroll drifts to the side.
            configuration = EpubNavigatorFragment.Configuration(disablePageTurnsWhileScrolling = true),
        )
        supportFragmentManager.beginTransaction()
            .replace(container, EpubNavigatorFragment::class.java, null, "pages")
            .commitNow()
        val pages = supportFragmentManager.findFragmentByTag("pages") as EpubNavigatorFragment
        navigator = pages
        showing = true

        pages.addInputListener(object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                val width = pages.publicationView.width
                val middle = event.point.x >= width * 0.2f && event.point.x <= width * 0.8f
                // A tap on a picture opens it; anywhere else in the middle shows the menu.
                pageArea.pictureAt { picture ->
                    if (picture != null) zoomed = picture
                    else if (middle) {
                        if (!menu) within = pageArea.scrolled() ?: within
                        menu = !menu
                    }
                }
                return true
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                pages.currentLocator.collect(::remember)
            }
        }
        titles = withContext(Dispatchers.IO) { chapterTitles(opened, library.titlesFile(book.id)) }
        navigator?.currentLocator?.value?.let(::remember)
    }

    private fun remember(locator: Locator) {
        val order = publication?.readingOrder ?: return
        val at = order.indexOfFirst { it.url().toString() == locator.href.toString() }
        if (at < 0) return
        chapter = at
        time(at)
        progress = locator.locations.totalProgression ?: progress
        book = book.copy(
            chapter = at + 1,
            chapterCount = order.size,
            progress = progress,
            locator = locator.toJSON().toString(),
            label = titles.getOrNull(at)?.let(::chapterLabel) ?: book.label,
            lastRead = System.currentTimeMillis(),
        )
        library.save(book)
        measure(locator)
    }

    /** Scroll position within the chapter, where 1 means the last line is on screen. */
    private fun measure(locator: Locator) {
        val at = chapter
        lifecycleScope.launch {
            delay(150) // Lets a page that has only just been opened lay itself out.
            if (at != chapter) return@launch
            within = pageArea.scrolled() ?: locator.locations.progression?.toFloat()?.coerceIn(0f, 1f) ?: within
            checking?.cancel()
            if (within < 0.95f) return@launch
            checking = launch {
                // Looked at again after a moment, as a page that is still loading seems to be at its end.
                delay(3000)
                if (at == chapter && (pageArea.scrolled() ?: 0f) >= 0.95f) markRead(at)
            }
        }
    }

    private fun markRead(index: Int) {
        val read = library.readChapters(book.id)
        if (index !in read) library.saveRead(book.id, read + index)
    }

    /** Counts reading time against the chapter at [index]. */
    private fun time(index: Int) {
        if (index == timed || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        stopTiming()
        timed = index
        timedSince = System.currentTimeMillis()
        stopwatch = Stopwatch(SystemClock.elapsedRealtime())
    }

    private fun stopTiming() {
        val seconds = stopwatch?.seconds(SystemClock.elapsedRealtime()) ?: return
        // Chapters only passed through aren't worth listing.
        if (seconds >= 5) library.record(Session(book.id, timed, label(timed), timedSince, seconds))
        stopwatch = null
        timed = -1
    }

    override fun onStop() {
        stopTiming()
        super.onStop()
        Cloud.sync()
    }

    private fun label(index: Int) = titles.getOrNull(index)?.let(::chapterLabel) ?: "Page ${index + 1}"

    private val gestures = object : PageSwipe.Listener {
        override fun enabled() = !menu && !adjusting && zoomed == null && !settling && picked == null && navigator != null

        override fun canPull(direction: Int) = publication?.readingOrder?.getOrNull(chapter + direction) != null

        override fun pull(direction: Int, distance: Float) {
            val density = resources.displayMetrics.density
            pulled = distance
            pages.translationY = -direction * (distance * 0.75f).coerceAtMost(160 * density)
            val ready = distance >= PULL_DP * density
            // One tick as the finger passes the point where letting go changes chapter.
            if (ready && pullHint?.second != true) pages.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            pullHint = if (distance > 0) direction to ready else null
        }

        override fun release(direction: Int, cancelled: Boolean) {
            val turn = !cancelled && pulled >= PULL_DP * resources.displayMetrics.density
            pulled = 0f
            pullHint = null
            if (turn) turn(direction) else pages.animate().translationY(0f).setDuration(200).start()
        }

        override fun touched() {
            stopwatch?.touch(SystemClock.elapsedRealtime())
        }

        override fun lifted() {
            // Once any fling has had time to settle.
            pageArea.postDelayed({ navigator?.currentLocator?.value?.let(::measure) }, 700)
        }

        override fun longPress(page: WebView, x: Float, y: Float) {
            val script = "(function(){var e=document.elementFromPoint($x*window.innerWidth,$y*window.innerHeight);" +
                "var p=e&&e.closest('p');if(!p)return null;p.style.background='#2B2050';" +
                "p.setAttribute('data-picked','1');return p.textContent})()"
            page.evaluateJavascript(script) { result ->
                val line = (JSONTokener(result).nextValue() as? String)?.let(::plain)
                if (!line.isNullOrEmpty()) {
                    pickedPage = page
                    picked = line
                }
            }
        }
    }

    /**
     * Slides to the next chapter (1) or the previous one (-1): up or down after a pull, [sideways]
     * after a button. Only a pull back opens the previous chapter at its end.
     */
    private fun turn(direction: Int, sideways: Boolean = false) {
        // Going on to the next chapter means this one is finished.
        if (!settling && direction > 0 && publication?.readingOrder?.getOrNull(chapter + 1) != null) markRead(chapter)
        slideTo(chapter + direction, direction, sideways, if (direction > 0 || sideways) 0.0 else 1.0)
    }

    /** Slides the page away and the chapter at [index] in, opened [progression] of the way down. */
    private fun slideTo(index: Int, direction: Int, sideways: Boolean, progression: Double) {
        if (settling) return
        val opened = publication ?: return
        val link = opened.readingOrder.getOrNull(index) ?: return
        val target = opened.locatorFromLink(link)?.copyWithLocations(progression = progression) ?: return
        settling = true
        val x = if (sideways) direction * pageArea.width * 0.3f else 0f
        val y = if (sideways) 0f else direction * pageArea.height * 0.2f
        pages.animate().translationX(-x).translationY(-y).alpha(0f).setDuration(140).withEndAction {
            navigator?.go(target, false)
            // Long enough for the page to be drawn before it is shown.
            pages.postDelayed({
                pages.translationX = x
                pages.translationY = y
                pages.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(200).withEndAction { settling = false }.start()
            }, 200)
        }.start()
    }

    private fun unpick() {
        pickedPage?.evaluateJavascript(
            "document.querySelectorAll('[data-picked]').forEach(function(p){p.style.background='';p.removeAttribute('data-picked')})", null,
        )
        picked = null
        containing = null
    }

    /** Saves the rule, then reopens the book so that every page is loaded with it. */
    private fun hide(line: HiddenLine) {
        library.saveHiddenLines(book.id, (library.hiddenLines(book.id) + line).distinct())
        recreate()
    }

    private fun preferences() = EpubPreferences(
        scroll = true,
        theme = Theme.DARK,
        backgroundColor = ReaderColor(Page.toArgb()),
        textColor = ReaderColor(Ink.toArgb()),
        publisherStyles = false,
        fontFamily = listOf(FontFamily.SERIF, FontFamily.SANS_SERIF, FontFamily.OPEN_DYSLEXIC)[reading.font],
        lineHeight = listOf(1.35, 1.6, 1.9)[reading.spacing],
        pageMargins = listOf(0.5, 1.0, 1.8)[reading.margins],
        fontSize = reading.fontSize.toDouble(),
    )

    private fun apply(new: Reading) {
        reading = new
        new.save(this)
        keepScreen()
        navigator?.submitPreferences(preferences())
    }

    private fun keepScreen() {
        if (reading.keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStart() {
        super.onStart()
        if (navigator != null) time(chapter)
    }

    override fun onDestroy() {
        super.onDestroy()
        publication?.close()
    }

    @Composable
    private fun Overlay() {
        Box(Modifier.fillMaxSize()) {
            // First, so that the menus and sheets cover it.
            if (showing) {
                ChapterBar(
                    within,
                    onScrub = {
                        scrubbing = true
                        stopwatch?.touch(SystemClock.elapsedRealtime())
                        within = it
                        pageArea.scrollTo(it)
                    },
                    onDone = {
                        scrubbing = false
                        // Once the navigator has noticed where the page now is.
                        pageArea.postDelayed({ navigator?.currentLocator?.value?.let(::measure) }, 300)
                    },
                    modifier = Modifier.background(Page).statusBarsPadding(),
                )
            }
            pullHint?.let { (direction, ready) ->
                val edge = if (direction > 0) Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp)
                else Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = CHAPTER_BAR + 12.dp)
                Column(edge, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).background(if (ready) Accent else Page)
                            .border(2.dp, if (ready) Accent else Line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(if (direction > 0) Glyph.ARROW_UP else Glyph.ARROW_DOWN, color = if (ready) Page else Accent) }
                    val name = label(chapter + direction)
                    Text(
                        if (ready) "Release for $name" else "Keep pulling for $name",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            // Kept while the menu slides away, after [picked] has been cleared.
            var line by remember { mutableStateOf("") }
            picked?.let { line = it }
            AnimatedVisibility(picked != null, Modifier.fillMaxSize(), enter = fadeIn(tween(MOVE)), exit = fadeOut(tween(MOVE))) {
                Box(Modifier.fillMaxSize()) { LineMenu(line) }
            }
            if (adjusting) {
                BackHandler { adjusting = false }
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { adjusting = false } })
            }
            AnimatedVisibility(
                adjusting, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(MOVE)) { it }, exit = slideOutVertically(tween(MOVE)) { it },
            ) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 480.dp)
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Bar)
                        .pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState())
                        .navigationBarsPadding().padding(18.dp),
                ) {
                    Text("Reading settings", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink)
                    ReadingOptions(reading, ::apply)
                }
            }
            var picture by remember { mutableStateOf<ImageBitmap?>(null) }
            zoomed?.let { picture = it }
            AnimatedVisibility(zoomed != null, enter = fadeIn(tween(MOVE)) + scaleIn(tween(MOVE), 0.92f), exit = fadeOut(tween(MOVE))) {
                picture?.let { Zoom(it) }
            }
            if (listing) {
                val read = remember { library.readChapters(book.id) }
                ChapterSheet(
                    titles, book.sizes, chapter, read,
                    startNewest = library.prefs.getBoolean("newestFirst", false),
                    onNewest = { library.prefs.edit().putBoolean("newestFirst", it).apply() },
                    onPick = {
                        listing = false
                        // Jumping ahead doesn't count as having read what was skipped.
                        if (it != chapter) slideTo(it, if (it > chapter) 1 else -1, sideways = true, progression = 0.0)
                    },
                    onDismiss = { listing = false },
                )
            }
            AnimatedVisibility(
                menu, Modifier.align(Alignment.TopCenter),
                enter = slideInVertically(tween(MOVE)) { -it }, exit = slideOutVertically(tween(MOVE)) { -it },
            ) {
                Row(
                    Modifier.fillMaxWidth().background(Bar).statusBarsPadding().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconTap(Glyph.BACK, "Back", onClick = ::finish)
                    Text(book.title, color = Ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            AnimatedVisibility(
                menu, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(MOVE)) { it }, exit = slideOutVertically(tween(MOVE)) { it },
            ) { Panel(Modifier) }
        }
    }

    @Composable
    private fun BoxScope.LineMenu(line: String) {
        containing?.let { start ->
            HideContainingDialog(start, ::unpick) { hide(HiddenLine(it, exact = false)) }
            return
        }
        BackHandler(onBack = ::unpick)
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { unpick() } })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Bar).pointerInput(Unit) { detectTapGestures { } }.navigationBarsPadding().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("“$line”", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val full = Modifier.fillMaxWidth()
            PanelKey("Hide this line in this book", full, main = true) { hide(HiddenLine(line, exact = true)) }
            PanelKey("Hide any line containing…", full) { containing = line }
            PanelKey("Cancel", full, onClick = ::unpick)
        }
    }

    @Composable
    private fun Panel(modifier: Modifier) {
        val count = publication?.readingOrder?.size ?: book.chapterCount
        Column(
            modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Bar)
                .pointerInput(Unit) {
                    var pulled = 0f
                    detectVerticalDragGestures(onDragStart = { pulled = 0f }) { _, amount ->
                        pulled += amount
                        if (pulled > 40.dp.toPx()) menu = false
                    }
                }
                .navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Line))
            Row {
                Text(label(chapter), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.alignByBaseline().weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val total = titles.mapNotNull(::chapterNumber).maxOrNull() ?: count
                Text("of $total · ${(progress * 100).roundToInt()}% of book", fontSize = 12.sp, color = Muted, modifier = Modifier.alignByBaseline().padding(start = 8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CatProgress(within, Modifier.weight(1f))
                Text("${(within * 100).roundToInt()}%", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(start = 12.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelKey("Previous", Modifier.weight(2f), enabled = chapter > 0, before = Glyph.LEFT) { turn(-1, sideways = true) }
                PanelKey("Next chapter", Modifier.weight(3f), enabled = chapter < count - 1, main = true, after = Glyph.RIGHT) {
                    turn(1, sideways = true)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelKey("Chapters", Modifier.weight(2f), enabled = titles.isNotEmpty(), before = Glyph.LIST) {
                    menu = false
                    listing = true
                }
                PanelKey("Aa Settings", Modifier.weight(3f)) {
                    menu = false
                    adjusting = true
                }
            }
        }
    }

    @Composable
    private fun Zoom(picture: ImageBitmap) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        BackHandler { zoomed = null }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(picture) { detectTapGestures { zoomed = null } }
                .pointerInput(picture) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        val room = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
                        offset = Offset((offset.x + pan.x).coerceIn(-room.x, room.x), (offset.y + pan.y).coerceIn(-room.y, room.y))
                    }
                },
        ) {
            Image(
                picture, null,
                Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            )
        }
    }

    @Composable
    private fun PanelKey(
        text: String, modifier: Modifier, enabled: Boolean = true, main: Boolean = false,
        before: Glyph? = null, after: Glyph? = null, onClick: () -> Unit,
    ) {
        val press = remember { MutableInteractionSource() }
        Box(
            modifier.shrinkOnPress(press).height(48.dp).clip(RoundedCornerShape(14.dp)).background(if (main && enabled) Accent else Selected)
                .clickable(press, LocalIndication.current, enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val color = if (!enabled) Faded else if (main) Page else Ink
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (before != null) Icon(before, size = 16.dp, color = color)
                Text(text, fontSize = 14.sp, fontWeight = if (main) FontWeight.Bold else FontWeight.Normal, color = color)
                if (after != null) Icon(after, size = 16.dp, color = color)
            }
        }
    }
}
