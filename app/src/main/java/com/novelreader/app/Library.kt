package com.novelreader.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.text.HtmlCompat
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.util.asset.Asset
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.resource.TransformingContainer
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

data class Book(
    val id: String,
    val title: String,
    val chapter: Int = 0,
    val chapterCount: Int = 0,
    val progress: Double = 0.0,
    val locator: String? = null,
    val label: String? = null,
    /** The description the reader typed, which wins over the file's. */
    val about: String? = null,
    /** The author the reader typed, which wins over the file's. */
    val author: String? = null,
    /** The file's own title, kept once the reader has changed [title]. */
    val fileTitle: String? = null,
    val added: Long = 0,
    val lastRead: Long = 0,
    val category: String? = null,
    /** For a merged series: the books it was made from, and how many chapters each gave. */
    val parts: List<String> = emptyList(),
    val sizes: List<Int> = emptyList(),
    /** The series this book was merged into. It is kept off the shelf until split off again. */
    val series: String? = null,
) {
    val status: String
        get() = when {
            locator == null -> "Not started"
            progress > 0.995 -> "Finished"
            else -> label ?: "In progress"
        }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("chapter", chapter)
        .put("chapterCount", chapterCount).put("progress", progress)
        .putOpt("locator", locator).putOpt("label", label).putOpt("about", about)
        .putOpt("author", author).putOpt("fileTitle", fileTitle)
        .put("added", added).put("lastRead", lastRead)
        .putOpt("category", category).putOpt("series", series)
        .put("parts", JSONArray(parts)).put("sizes", JSONArray(sizes))

    companion object {
        fun from(o: JSONObject): Book {
            fun text(key: String) = if (o.has(key)) o.getString(key) else null
            val parts = o.optJSONArray("parts") ?: JSONArray()
            val sizes = o.optJSONArray("sizes") ?: JSONArray()
            return Book(
                o.getString("id"), o.getString("title"), o.optInt("chapter"),
                o.optInt("chapterCount"), o.optDouble("progress", 0.0),
                text("locator"), text("label"), text("about"), text("author"), text("fileTitle"),
                o.optLong("added"), o.optLong("lastRead"), text("category"),
                List(parts.length()) { parts.getString(it) }, List(sizes.length()) { sizes.getInt(it) },
                text("series"),
            )
        }
    }
}

/** A line the reader doesn't want to see: the whole line, or any line containing [text]. */
data class HiddenLine(val text: String, val exact: Boolean)

enum class Sort(val label: String) { RECENT("Recently read"), TITLE("Title"), ADDED("Date added"), CUSTOM("My order") }

/** [books] are in the reader's own order, which is also the order they were added in until moved. */
fun sorted(books: List<Book>, sort: Sort): List<Book> = when (sort) {
    Sort.RECENT -> books.sortedWith(compareByDescending<Book> { it.lastRead }.thenByDescending { it.added })
    Sort.TITLE -> books.sortedBy { it.title.lowercase() }
    Sort.ADDED -> books.reversed().sortedByDescending { it.added }
    Sort.CUSTOM -> books
}

/** What the book page shows, kept so that it needn't open the EPUB. */
data class Details(val author: String, val about: String?, val titles: List<String>)

private val defaultCategories = listOf("Reading", "Finished", "Plan to read")

/** Imported books live in app storage, indexed by a small JSON file. */
class Library(private val context: Context) {
    val dir = File(context.filesDir, "books").apply { mkdirs() }
    private val index = File(context.filesDir, "library.json")
    private val historyFile = File(context.filesDir, "history.json")
    val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    fun file(id: String) = File(dir, "$id.epub")
    /** The cover the reader chose, or else the file's. */
    fun coverFile(id: String) = customCover(id).takeIf { it.exists() } ?: fileCover(id)
    fun customCover(id: String) = File(dir, "$id.custom.png")
    fun fileCover(id: String) = File(dir, "$id.png")
    fun titlesFile(id: String) = File(dir, "$id.titles.json")
    private fun detailsFile(id: String) = File(dir, "$id.details.json")
    private fun hiddenFile(id: String) = File(dir, "$id.hidden.json")
    private fun readFile(id: String) = File(dir, "$id.read.json")

    /** The saved details, or null if they haven't been read from the EPUB yet. */
    fun savedDetails(book: Book): Details? = runCatching {
        val o = JSONObject(detailsFile(book.id).readText())
        val titles = savedTitles(book.id)
        check(titles.size == book.chapterCount)
        Details(o.getString("author"), if (o.has("about")) o.getString("about") else null, titles)
    }.getOrNull()

    fun savedTitles(id: String): List<String> = runCatching {
        val titles = JSONArray(titlesFile(id).readText())
        List(titles.length()) { titles.getString(it) }
    }.getOrDefault(emptyList())

    /** Reads the details from an opened book and saves them for next time. */
    suspend fun saveDetails(id: String, publication: Publication): Details {
        val author = publication.metadata.authors.joinToString { it.name }
        val about = publication.metadata.description
            ?.let { HtmlCompat.fromHtml(it, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim() }
            ?.ifEmpty { null }
        val titles = chapterTitles(publication, titlesFile(id))
        detailsFile(id).writeText(JSONObject().put("author", author).putOpt("about", about).toString())
        return Details(author, about, titles)
    }

    fun hiddenLines(id: String): List<HiddenLine> = runCatching {
        val array = JSONArray(hiddenFile(id).readText())
        List(array.length()) { array.getJSONObject(it).run { HiddenLine(getString("text"), getBoolean("exact")) } }
    }.getOrDefault(emptyList())

    fun saveHiddenLines(id: String, lines: List<HiddenLine>) {
        val array = JSONArray()
        lines.forEach { array.put(JSONObject().put("text", it.text).put("exact", it.exact)) }
        hiddenFile(id).writeText(array.toString())
    }

    /** Which chapters are read. Before this was tracked, everything before the current one counted. */
    fun readChapters(id: String): Set<Int> {
        if (readFile(id).exists()) {
            return runCatching {
                val array = JSONArray(readFile(id).readText())
                List(array.length()) { array.getInt(it) }.toSet()
            }.getOrDefault(emptySet())
        }
        val book = book(id)
        return if (book?.locator == null) emptySet() else (0 until book.chapter - 1).toSet()
    }

    fun saveRead(id: String, chapters: Set<Int>) = readFile(id).writeText(JSONArray(chapters.sorted()).toString())

    /** The author as the file states it, or "" if it isn't known yet. */
    fun fileAuthor(id: String): String =
        runCatching { JSONObject(detailsFile(id).readText()).getString("author") }.getOrDefault("")

    fun books(): List<Book> {
        if (!index.exists()) return emptyList()
        val array = JSONArray(index.readText())
        return List(array.length()) { Book.from(array.getJSONObject(it)) }
    }

    /** The books to show: parts of a series are left out. */
    fun shelf() = books().filter { it.series == null }

    fun book(id: String) = books().firstOrNull { it.id == id }

    /** Changes one entry without losing a change made to it meanwhile. */
    fun update(id: String, change: (Book) -> Book) = synchronized(lock) { book(id)?.let { save(change(it)) } }

    /** Records an author already known, so the book page needn't open the EPUB for it. */
    fun saveFileDetails(id: String, author: String, about: String) =
        detailsFile(id).writeText(JSONObject().put("author", author).putOpt("about", about.ifEmpty { null }).toString())

    /** The description as the file states it, or null if it isn't known yet. */
    fun fileAbout(id: String): String? =
        runCatching { JSONObject(detailsFile(id).readText()).optString("about") }.getOrNull()

    /** Replaces the entry with the same id, or adds it at the end. */
    fun save(book: Book) = synchronized(lock) {
        val books = books().toMutableList()
        val at = books.indexOfFirst { it.id == book.id }
        if (at >= 0) books[at] = book else books.add(book)
        write(books)
    }

    fun moveToTop(ids: Set<String>) = synchronized(lock) {
        val (top, rest) = books().partition { it.id in ids }
        write(top + rest)
    }

    /** Puts the books named in [ids] in that order, ahead of any it doesn't name. */
    fun arrange(ids: List<String>) = synchronized(lock) {
        val all = books()
        val byId = all.associateBy { it.id }
        val named = ids.toSet()
        write(ids.mapNotNull(byId::get) + all.filter { it.id !in named })
    }

    fun setCategory(ids: Set<String>, category: String?) = synchronized(lock) {
        write(books().map { if (it.id in ids) it.copy(category = category) else it })
    }

    fun categories(): List<String> {
        val saved = prefs.getString("categories", null) ?: return defaultCategories
        val array = JSONArray(saved)
        return List(array.length()) { array.getString(it) }
    }

    fun saveCategories(categories: List<String>) =
        prefs.edit().putString("categories", JSONArray(categories.distinct()).toString()).apply()

    /** Removes books and everything the app saved for them. The picked files are not touched. */
    fun delete(ids: Set<String>) = synchronized(lock) {
        val all = ids + books().filter { it.id in ids }.flatMap { it.parts }
        write(books().filterNot { it.id in all })
        all.forEach(::deleteFiles)
        saveHistory(history().filterNot { it.book in all })
    }

    private fun deleteFiles(id: String) {
        listOf(file(id), fileCover(id), customCover(id), titlesFile(id), detailsFile(id), hiddenFile(id), readFile(id))
            .forEach { it.delete() }
    }

    private fun write(books: List<Book>) {
        val array = JSONArray()
        books.forEach { array.put(it.toJson()) }
        val tmp = File(index.path + ".tmp")
        tmp.writeText(array.toString())
        check(tmp.renameTo(index)) { "Could not save the library" }
    }

    fun history(): List<Session> = runCatching {
        val array = JSONArray(historyFile.readText())
        List(array.length()) { Session.from(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun saveHistory(sessions: List<Session>) {
        val array = JSONArray()
        sessions.forEach { array.put(it.toJson()) }
        historyFile.writeText(array.toString())
    }

    fun record(session: Session) = synchronized(lock) { saveHistory(addSession(history(), session)) }

    private val http by lazy { DefaultHttpClient() }
    private val assets by lazy { AssetRetriever(context.contentResolver, http) }

    suspend fun open(file: File, hidden: List<HiddenLine> = emptyList()): Publication =
        open(assets.retrieve(file).getOrElse { error(it.message) }, hidden)

    suspend fun open(asset: Asset, hidden: List<HiddenLine> = emptyList()): Publication {
        val opener = PublicationOpener(DefaultPublicationParser(context, http, assets, null))
        // The hook has to be passed to open(): Readium 3.4.0 ignores one given to the opener,
        // and calls this one twice, which would restyle the headings twice.
        var hooked = false
        return opener.open(asset, allowUserInteraction = false, onCreatePublication = {
            if (!hooked) {
                hooked = true
                container = TransformingContainer(container) { url, resource -> styledPage(url, resource, hidden) }
            }
        }).getOrElse {
            asset.close()
            error(it.message)
        }
    }

    /** Copies the file into the library and returns the id to show. The same file is only added once. */
    suspend fun import(uri: Uri): String {
        val tmp = File.createTempFile("import", ".epub", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read that file")
            DigestInputStream(input, digest).use { from -> tmp.outputStream().use { from.copyTo(it) } }
            val id = digest.digest().take(16).joinToString("") { "%02x".format(it) }
            book(id)?.let { return it.series ?: id }

            val publication = open(tmp)
            try {
                check(publication.conformsTo(Publication.Profile.EPUB)) { "That is not an EPUB" }
                publication.cover()?.let { cover ->
                    fileCover(id).outputStream().use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                tmp.copyTo(file(id), overwrite = true)
                save(Book(id, publication.metadata.title ?: "Untitled", chapterCount = publication.readingOrder.size, added = System.currentTimeMillis()))
                // Done now, while adding, so the first visit is quick. The book page retries if this fails.
                runCatching { saveDetails(id, publication) }
            } finally {
                publication.close()
            }
            return id
        } finally {
            tmp.delete()
        }
    }

    /**
     * Joins books, in the order given, into one series. The originals are kept, hidden,
     * so that the series can be split again. Returns the series' id.
     */
    suspend fun merge(chosen: List<String>): String {
        val picked = chosen.map { book(it) ?: error("A book is missing") }
        check(picked.size > 1) { "Pick at least two books" }
        // A series goes in as the books it was made from.
        val ids = picked.flatMap { it.parts.ifEmpty { listOf(it.id) } }
        val id = MessageDigest.getInstance("SHA-256").digest(ids.joinToString("+").toByteArray())
            .take(16).joinToString("") { "%02x".format(it) }
        val first = picked.first()
        val hidden = (chosen + ids).flatMap(::hiddenLines).distinct()
        val tmp = File.createTempFile("series", ".epub", context.cacheDir)
        try {
            mergeEpubs(ids.map(::file), tmp, id)
            tmp.copyTo(file(id), overwrite = true)
        } finally {
            tmp.delete()
        }
        val publication = open(file(id))
        val details = try {
            saveDetails(id, publication)
        } finally {
            publication.close()
        }
        val cover = coverFile(first.id)
        if (cover.exists()) cover.copyTo(fileCover(id), overwrite = true)
        val sizes = ids.map { spineSize(file(it)) }
        check(sizes.sum() == details.titles.size) { "The merged book doesn't add up" }
        val offsets = sizes.runningFold(0, Int::plus)

        // Only now that the new book is known to work are the old series taken apart,
        // which hands their read marks, places and history back to their books.
        picked.filter { it.parts.isNotEmpty() }.forEach { split(it.id) }
        val parts = ids.map { book(it) ?: error("A book is missing") }

        val read = ids.flatMapIndexed { i, part -> readChapters(part).map { it + offsets[i] } }.toSet()
        saveRead(id, read)
        saveHiddenLines(id, hidden)

        var series = Book(
            id, first.title, chapterCount = details.titles.size, about = first.about, author = first.author,
            added = System.currentTimeMillis(), category = first.category, parts = ids, sizes = sizes,
        )
        // Carry on from whichever part was read last.
        val at = parts.indices.filter { parts[it].locator != null }.maxByOrNull { parts[it].lastRead }
        if (at != null) {
            val part = parts[at]
            val chapter = offsets[at] + part.chapter
            series = series.copy(
                chapter = chapter, locator = moveLocator(part.locator!!) { "p$at/$it" }, label = part.label,
                lastRead = part.lastRead, progress = chapter.toDouble() / details.titles.size,
            )
        }
        synchronized(lock) {
            write(books().map { if (it.id in ids) it.copy(series = id) else it } + series)
            saveHistory(history().map {
                val i = ids.indexOf(it.book)
                if (i < 0) it else it.copy(book = id, chapter = it.chapter + offsets[i])
            })
        }
        return id
    }

    /** Undoes [merge], handing the read marks, position and history back to the parts. */
    fun split(id: String) = synchronized(lock) {
        val series = book(id) ?: return
        val offsets = series.sizes.runningFold(0, Int::plus)
        fun partOf(chapter: Int) = series.parts.indices.lastOrNull { chapter >= offsets[it] } ?: 0
        val read = readChapters(id)
        series.parts.forEachIndexed { i, part ->
            // Chapters added from the PC belong to none of the parts.
            saveRead(part, read.filter { partOf(it) == i }.map { it - offsets[i] }.filter { it < series.sizes[i] }.toSet())
        }
        val within = series.sizes.take(series.parts.size).sum()
        val at = if (series.locator != null && series.chapter <= within) partOf(series.chapter - 1) else -1
        val books = books().filterNot { it.id == id }.map { book ->
            val i = series.parts.indexOf(book.id)
            when {
                i < 0 -> book
                i != at -> book.copy(series = null)
                else -> book.copy(
                    series = null, chapter = series.chapter - offsets[i], label = series.label, lastRead = series.lastRead,
                    locator = moveLocator(series.locator!!) { it.removePrefix("p$i/") },
                )
            }
        }
        write(books)
        saveHistory(history().map {
            if (it.book != id) it else partOf(it.chapter).let { i -> it.copy(book = series.parts[i], chapter = it.chapter - offsets[i]) }
        })
        deleteFiles(id)
    }

    private fun moveLocator(locator: String, href: (String) -> String): String {
        val o = JSONObject(locator)
        o.put("href", href(o.getString("href")))
        o.optJSONObject("locations")?.apply {
            remove("totalProgression")
            remove("position")
        }
        return o.toString()
    }

    private companion object {
        val lock = Any()
    }
}
