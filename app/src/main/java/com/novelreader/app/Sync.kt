package com.novelreader.app

import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** A book kept in Drive. [parts] are the books a merged series was made from. */
data class CloudBook(
    val id: String, val title: String, val size: Long, val parts: List<String>, val stamp: String,
    /** For a book whose file the PC has changed: the new file's hash. */
    val content: String = "",
)

/** A place picked up from another device. */
data class Continued(val title: String, val chapter: Int, val percent: Int, val lastRead: Long)

private const val PROGRESS = "progress.json"
private val bookId = Regex("[0-9a-f]{32}")

private fun JSONArray?.strings() = if (this == null) emptyList() else List(length()) { getString(it) }
private fun JSONArray?.ints() = if (this == null) emptySet() else List(length()) { getInt(it) }.toSet()

/**
 * Keeps the library and Drive in step. Each book is three files: the EPUB, a cover and a description.
 * One more file holds where every book was left.
 */
class Sync(private val library: Library, private val remote: Remote, private val dir: File) {
    private val covers = File(dir, "covers").apply { mkdirs() }
    private val list = File(dir, "cloud.json")
    /** The read marks both sides last agreed on, which tells a mark added from one taken away. */
    private val agreed = File(dir, "agreed.json")
    /** Each book's title, author, description and cover as both sides last had them. */
    private val details = File(dir, "details.json")
    /** The hash of each changed file that has been fetched, so it isn't worked out again. */
    private val versions = File(dir, "versions.json")

    private fun read(file: File) = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    private fun coverHash(id: String) = library.coverFile(id).takeIf { it.exists() }?.let(::hash).orEmpty()

    /** What is remembered of a book that is now the same on both sides. */
    private fun same(book: Book, stamp: String, coverStamp: String) = JSONObject().put("stamp", stamp).put("coverStamp", coverStamp)
        .put("title", book.title).put("about", book.about.orEmpty()).put("author", book.author.orEmpty()).put("cover", coverHash(book.id))

    private fun remember(id: String, entry: JSONObject) = details.writeText(read(details).put(id, entry).toString())

    private fun describe(book: Book, meta: JSONObject) {
        fun set(key: String, value: String?) = if (value.isNullOrEmpty()) meta.remove(key) else meta.put(key, value)
        meta.put("title", book.title)
        set("about", book.about)
        set("author", book.author)
        set("fileTitle", book.fileTitle)
    }

    /** Carries edits to titles, authors, descriptions and covers whichever way they were made. */
    private suspend fun edits(files: Map<String, RemoteFile>) {
        library.shelf().forEach { local ->
            val id = local.id
            val metaFile = files["$id.json"] ?: return@forEach
            if ("$id.epub" !in files) return@forEach
            val picture = files["$id.png"]
            val before = read(details).optJSONObject(id)
            val theirs = before == null || before.getString("stamp") != metaFile.modified
            val mine = before != null && (before.getString("title") != local.title || before.getString("about") != local.about.orEmpty() ||
                before.getString("author") != local.author.orEmpty() || before.getString("cover") != coverHash(id))
            if (!theirs && !mine) return@forEach
            val meta = JSONObject(text(metaFile))
            // Never compared before: an edit made on the PC or another device is marked, anything else is older than this one.
            val take = if (before == null) meta.has("edited") else theirs
            if (take) {
                fun said(key: String) = meta.optString(key).ifEmpty { null }
                library.update(id) {
                    val title = said("title") ?: it.title
                    it.copy(title = title, about = said("about"), author = said("author"),
                        fileTitle = if (title == it.title) it.fileTitle else it.fileTitle ?: it.title)
                }
                if (picture != null && picture.modified != before?.optString("coverStamp")) {
                    temp { got ->
                        remote.download(picture.id, got)
                        if (hash(got) != coverHash(id)) got.copyTo(library.customCover(id), overwrite = true)
                    }
                }
                remember(id, same(library.book(id) ?: return@forEach, metaFile.modified, picture?.modified.orEmpty()))
            } else {
                describe(local, meta)
                val cover = library.coverFile(id)
                val coverChanged = cover.exists() && (before == null || before.getString("cover") != coverHash(id))
                if (coverChanged) remote.upload("$id.png", cover, picture?.id)
                meta.put("edited", System.currentTimeMillis())
                temp { it.writeText(meta.toString()); remote.upload("$id.json", it, metaFile.id) }
                if (coverChanged) cover.copyTo(this.cover(id), overwrite = true)
                val now = remote.list()
                remember(id, same(local, now["$id.json"]?.modified.orEmpty(), now["$id.png"]?.modified.orEmpty()))
                keep(books().map { if (it.id == id) it.copy(title = local.title, stamp = now["$id.json"]?.modified.orEmpty()) else it })
            }
        }
    }

    fun cover(id: String) = File(covers, "$id.png")

    fun books(): List<CloudBook> = runCatching {
        val array = JSONArray(list.readText())
        List(array.length()) {
            val o = array.getJSONObject(it)
            CloudBook(o.getString("id"), o.getString("title"), o.getLong("size"), o.optJSONArray("parts").strings(), o.getString("stamp"), o.optString("content"))
        }
    }.getOrDefault(emptyList())

    private fun keep(books: List<CloudBook>) {
        val array = JSONArray()
        books.forEach {
            array.put(JSONObject().put("id", it.id).put("title", it.title).put("size", it.size).put("parts", JSONArray(it.parts)).put("stamp", it.stamp).put("content", it.content))
        }
        list.writeText(array.toString())
    }

    private suspend fun <T> temp(use: suspend (File) -> T): T {
        val file = File.createTempFile("sync", null, dir)
        try {
            return use(file)
        } finally {
            file.delete()
        }
    }

    private suspend fun text(file: RemoteFile) = temp { remote.download(file.id, it); it.readText() }

    private suspend fun progressFile(files: Map<String, RemoteFile>): JSONObject {
        val o = files[PROGRESS]?.let { JSONObject(text(it)) } ?: JSONObject()
        if (!o.has("books")) o.put("books", JSONObject())
        if (!o.has("removed")) o.put("removed", JSONArray())
        return o
    }

    private suspend fun writeProgress(files: Map<String, RemoteFile>, o: JSONObject) =
        temp { it.writeText(o.toString()); remote.upload(PROGRESS, it, files[PROGRESS]?.id) }

    /** Looks at what Drive holds, then brings reading places and read marks into line both ways. */
    suspend fun refresh(progress: Boolean): Continued? = lock.withLock {
        val files = remote.list()
        val known = books().associateBy { it.id }
        val found = files.keys.filter { it.endsWith(".epub") }.map { it.removeSuffix(".epub") }.filter { bookId.matches(it) }
        keep(found.mapNotNull { id ->
            val meta = files["$id.json"] ?: return@mapNotNull null
            val before = known[id]
            if (before != null && before.stamp == meta.modified) return@mapNotNull before
            val o = JSONObject(text(meta))
            files["$id.png"]?.let { remote.download(it.id, cover(id)) }
            CloudBook(
                id, o.getString("title"), files.getValue("$id.epub").size, o.optJSONArray("parts").strings(), meta.modified,
                if (o.has("updated")) o.optString("content") else "",
            )
        })
        edits(files)
        if (progress) places(files) else null
    }

    private suspend fun places(files: Map<String, RemoteFile>): Continued? {
        val file = progressFile(files)
        val remoteBooks = file.getJSONObject("books")
        val base = runCatching { JSONObject(agreed.readText()) }.getOrDefault(JSONObject())
        val next = JSONObject()
        var changed = false
        var continued: Continued? = null
        library.shelf().forEach { local ->
            val id = local.id
            val theirs = remoteBooks.optJSONObject(id) ?: JSONObject()
            val mine = library.readChapters(id)
            val other = theirs.optJSONArray("read").ints()
            val before = base.optJSONArray(id).ints()
            // Kept if both have it, or if either has added it since they last agreed.
            val read = mine.intersect(other) + (mine - before) + (other - before)
            if (read != mine) library.saveRead(id, read)
            if (read != other) {
                theirs.put("read", JSONArray(read.sorted()))
                changed = true
            }
            next.put(id, JSONArray(read.sorted()))

            val at = theirs.optLong("lastRead")
            if (at > local.lastRead && theirs.has("locator")) {
                val locator = theirs.getString("locator")
                library.update(id) {
                    if (it.lastRead >= at) it else it.copy(
                        chapter = theirs.getInt("chapter"), locator = locator, lastRead = at,
                        label = if (theirs.has("label")) theirs.getString("label") else null,
                        progress = theirs.optDouble("progress", it.progress),
                    )
                }
                if (locator != local.locator && at > (continued?.lastRead ?: 0)) {
                    val within = JSONObject(locator).optJSONObject("locations")?.optDouble("progression", 0.0) ?: 0.0
                    continued = Continued(local.title, theirs.getInt("chapter"), (within * 100).roundToInt(), at)
                }
            } else if (local.locator != null && local.lastRead > at) {
                theirs.put("lastRead", local.lastRead).put("chapter", local.chapter).put("progress", local.progress)
                    .put("locator", local.locator).putOpt("label", local.label)
                changed = true
            }
            if (theirs.length() > 0) remoteBooks.put(id, theirs)
        }
        if (changed) writeProgress(files, file)
        // Only once Drive has them too.
        agreed.writeText(next.toString())
        return continued
    }

    /** The books that should go up by themselves: those not there, nor taken off, nor inside a series that is. */
    suspend fun waiting(): List<String> = lock.withLock {
        val there = books()
        val inside = there.flatMap { it.parts }.toSet()
        val removed = progressFile(remote.list()).getJSONArray("removed").strings().toSet()
        val ids = there.map { it.id }.toSet()
        library.shelf().map { it.id }.filter { it !in ids && it !in inside && it !in removed && library.file(it).exists() }
    }

    /** Books on this device whose file the PC has since added chapters to, or replaced. */
    suspend fun stale(): List<String> = lock.withLock {
        val had = read(versions)
        val here = library.shelf().map { it.id }.toSet()
        books().filter { it.content.isNotEmpty() && it.id in here && had.optString(it.id) != it.content }.filter {
            val same = library.file(it.id).exists() && hash(library.file(it.id)) == it.content
            if (same) versions.writeText(had.put(it.id, it.content).toString())
            !same
        }.map { it.id }
    }

    /** Fetches the changed file. The book keeps its place and read marks. */
    suspend fun update(id: String, progress: (Float) -> Unit) {
        val files = remote.list()
        val epub = files["$id.epub"] ?: return
        val meta = JSONObject(text(files["$id.json"] ?: return))
        val content = meta.getString("content")
        // Beside the book, so that taking its place is a single rename and an open reader is not cut off.
        val next = File(library.dir, "$id.next")
        try {
            remote.download(epub.id, next, epub.size, progress)
            check(hash(next) == content) { "The download was cut short" }
            val to = library.file(id)
            if (!next.renameTo(to)) next.copyTo(to, overwrite = true)
        } finally {
            next.delete()
        }
        // Read again from the new file when the book is next opened.
        library.titlesFile(id).delete()
        val count = meta.getInt("chapterCount")
        val sizes = meta.optJSONArray("sizes") ?: JSONArray()
        library.update(id) {
            it.copy(
                chapterCount = count, sizes = List(sizes.length()) { i -> sizes.getInt(i) },
                progress = if (it.locator == null) it.progress else it.chapter.toDouble() / count,
            )
        }
        lock.withLock { versions.writeText(read(versions).put(id, content).toString()) }
    }

    suspend fun upload(id: String, progress: (Float) -> Unit) {
        val book = library.book(id) ?: return
        val files = remote.list()
        // A series downloaded from Drive no longer says what it was made from, so Drive's word is kept.
        val parts = book.parts.ifEmpty { books().firstOrNull { it.id == id }?.parts.orEmpty() }
        val old = files["$id.json"]?.let { JSONObject(text(it)) }
        val content = hash(library.file(id))
        // An older copy must not take the place of one the PC has added chapters to.
        check(old == null || !old.has("updated") || old.optInt("chapterCount") <= book.chapterCount) {
            "Drive has more chapters of \"${book.title}\". Sync first."
        }
        val cover = library.coverFile(id)
        if (cover.exists()) remote.upload("$id.png", cover, files["$id.png"]?.id)
        val meta = JSONObject().put("title", book.title).put("chapterCount", book.chapterCount)
            .putOpt("about", book.about).putOpt("author", book.author).putOpt("fileTitle", book.fileTitle)
            .put("parts", JSONArray(parts)).put("sizes", JSONArray(book.sizes))
            .put("titles", JSONArray(library.savedTitles(id)))
            .put("fileAuthor", library.fileAuthor(id))
            .putOpt("fileAbout", library.fileAbout(id))
            .put("content", content)
            .put("hidden", JSONArray().also { a -> library.hiddenLines(id).forEach { a.put(JSONObject().put("text", it.text).put("exact", it.exact)) } })
        old?.opt("updated")?.let { meta.put("updated", it) }
        temp { it.writeText(meta.toString()); remote.upload("$id.json", it, files["$id.json"]?.id) }
        // The EPUB goes last: a book only counts as there once it has all arrived.
        remote.upload("$id.epub", library.file(id), files["$id.epub"]?.id, progress)

        lock.withLock {
            val now = remote.list()
            // The books inside a series needn't be in Drive as well.
            parts.forEach { part -> listOf("epub", "json", "png").forEach { kind -> now["$part.$kind"]?.let { remote.remove(it.id) } } }
            val file = progressFile(now)
            val removed = file.getJSONArray("removed").strings()
            if (id in removed) writeProgress(now, file.put("removed", JSONArray(removed - id)))
            keep(books().filterNot { it.id == id || it.id in parts } +
                CloudBook(id, book.title, library.file(id).length(), parts, now["$id.json"]?.modified.orEmpty()))
            if (cover.exists()) cover.copyTo(this.cover(id), overwrite = true)
            remember(id, same(book, now["$id.json"]?.modified.orEmpty(), now["$id.png"]?.modified.orEmpty()))
        }
    }

    suspend fun download(id: String, progress: (Float) -> Unit) {
        check(bookId.matches(id))
        val files = remote.list()
        val epub = files["$id.epub"] ?: error("It is no longer in Drive")
        val meta = JSONObject(text(files["$id.json"] ?: error("It is no longer in Drive")))
        val parts = meta.optJSONArray("parts").strings()
        temp { part ->
            remote.download(epub.id, part, epub.size, progress)
            check(part.length() == epub.size) { "The download was cut short" }
            // A single book is named after its contents, so a damaged copy can be told, unless the PC has changed it.
            val expected = if (meta.has("updated")) meta.optString("content") else if (parts.isEmpty()) id else ""
            if (expected.isNotEmpty()) check(hash(part) == expected) { "The downloaded file is damaged" }
            part.copyTo(library.file(id), overwrite = true)
        }
        cover(id).takeIf { it.exists() }?.copyTo(library.fileCover(id), overwrite = true)
        val titles = meta.optJSONArray("titles")
        // Without the file's description, the book page reads these from the EPUB itself.
        if (titles != null && titles.length() > 0 && meta.has("fileAbout")) {
            library.titlesFile(id).writeText(titles.toString())
            library.saveFileDetails(id, meta.optString("fileAuthor"), meta.getString("fileAbout"))
        }
        val hidden = meta.optJSONArray("hidden") ?: JSONArray()
        library.saveHiddenLines(id, List(hidden.length()) { hidden.getJSONObject(it).run { HiddenLine(getString("text"), getBoolean("exact")) } })
        fun said(key: String) = if (meta.has(key)) meta.getString(key) else null
        val sizes = meta.optJSONArray("sizes") ?: JSONArray()
        // Saved without its parts, which aren't on this device, so it can't be split here.
        library.save(
            Book(
                id, meta.getString("title"), chapterCount = meta.optInt("chapterCount"), about = said("about"),
                author = said("author"), fileTitle = said("fileTitle"), added = System.currentTimeMillis(),
                sizes = List(sizes.length()) { sizes.getInt(it) },
            )
        )
        lock.withLock {
            library.book(id)?.let { remember(id, same(it, files.getValue("$id.json").modified, files["$id.png"]?.modified.orEmpty())) }
            // It starts with no marks here, which mustn't pass for having taken them away.
            val base = runCatching { JSONObject(agreed.readText()) }.getOrDefault(JSONObject())
            base.remove(id)
            agreed.writeText(base.toString())
        }
    }

    /** Takes a book out of Drive. Copies already on devices stay. */
    suspend fun remove(id: String) = lock.withLock {
        val files = remote.list()
        listOf("epub", "json", "png").forEach { kind -> files["$id.$kind"]?.let { remote.remove(it.id) } }
        val file = progressFile(files)
        writeProgress(files, file.put("removed", JSONArray((file.getJSONArray("removed").strings() + id).distinct())))
        keep(books().filterNot { it.id == id })
        cover(id).delete()
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().take(16).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        /** One change to the shared files at a time. Sending and fetching EPUBs happen outside it. */
        val lock = Mutex()
    }
}
