package com.novelreader.app

import android.content.Context
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

private const val INDEX = "backup.json"
private val bookId = Regex("[0-9a-f]{32}")
/** The only other names a backup may hold, so that a doctored file can't write elsewhere. */
private val entryName = Regex("books/[0-9a-f]{32}\\.(epub|png|custom\\.png|titles\\.json|details\\.json|read\\.json|hidden\\.json)")

private val readerKeys = listOf("fontSize", "font", "spacing", "margins", "keepOn")

fun writeBackup(context: Context, library: Library, out: OutputStream, includeFiles: Boolean) {
    val books = library.books()
    val reader = context.getSharedPreferences("reader", Context.MODE_PRIVATE).all
    ZipOutputStream(out.buffered()).use { zip ->
        val index = JSONObject().put("version", 1)
            .put("books", JSONArray().also { array -> books.forEach { array.put(it.toJson()) } })
            .put("categories", JSONArray(library.categories()))
            .put("history", JSONArray().also { array -> library.history().forEach { array.put(it.toJson()) } })
            .put("reader", JSONObject().also { o -> readerKeys.forEach { key -> reader[key]?.let { o.put(key, it) } } })
        zip.putNextEntry(ZipEntry(INDEX))
        zip.write(index.toString().toByteArray())
        zip.closeEntry()

        val always = listOf("custom.png", "read.json", "hidden.json")
        val kinds = if (includeFiles) always + listOf("epub", "png", "titles.json", "details.json") else always
        books.forEach { book ->
            kinds.map { File(library.dir, "${book.id}.$it") }.filter { it.exists() }.forEach { file ->
                zip.putNextEntry(ZipEntry("books/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}

/** Adds what the backup holds to what is already here. Nothing is removed. Returns a summary. */
fun restoreBackup(context: Context, library: Library, input: InputStream): String {
    val temp = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
    try {
        var text: String? = null
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == INDEX) text = zip.readBytes().decodeToString()
                else if (entryName.matches(entry.name)) File(temp, entry.name.substringAfter('/')).outputStream().use { zip.copyTo(it) }
            }
        }
        val index = JSONObject(text ?: error("That is not a Nocturne backup"))
        val saved = index.getJSONArray("books").let { a -> List(a.length()) { Book.from(a.getJSONObject(it)) } }

        // Files first, only where there is none here yet. Read marks and hidden lines are combined below.
        temp.listFiles().orEmpty().filterNot { it.name.endsWith(".read.json") || it.name.endsWith(".hidden.json") }.forEach {
            val to = File(library.dir, it.name)
            if (!to.exists()) it.copyTo(to)
        }

        var restored = 0
        var missing = 0
        saved.forEach { book ->
            if (!bookId.matches(book.id) || !library.file(book.id).exists()) {
                missing++
                return@forEach
            }
            val here = library.book(book.id)
            val merged = when {
                here == null -> book
                book.lastRead >= here.lastRead -> book.copy(category = book.category ?: here.category)
                else -> here.copy(category = here.category ?: book.category, about = here.about ?: book.about, author = here.author ?: book.author)
            }
            val read = readNumbers(File(temp, "${book.id}.read.json"))
            if (read.isNotEmpty()) library.saveRead(book.id, library.readChapters(book.id) + read)
            val hidden = readLines(File(temp, "${book.id}.hidden.json"))
            if (hidden.isNotEmpty()) library.saveHiddenLines(book.id, (library.hiddenLines(book.id) + hidden).distinct())
            library.save(merged)
            restored++
        }
        // A part whose series didn't come back goes on the shelf again.
        val ids = library.books().map { it.id }.toSet()
        library.books().filter { it.series != null && it.series !in ids }.forEach { library.save(it.copy(series = null)) }

        index.optJSONArray("categories")?.let { a ->
            library.saveCategories(library.categories() + List(a.length()) { a.getString(it) })
        }
        index.optJSONArray("history")?.let { a ->
            val old = List(a.length()) { Session.from(a.getJSONObject(it)) }.filter { it.book in ids }
            library.saveHistory((library.history() + old).distinctBy { it.book to it.start }.sortedBy { it.start })
        }
        index.optJSONObject("reader")?.let { o ->
            val edit = context.getSharedPreferences("reader", Context.MODE_PRIVATE).edit()
            if (o.has("fontSize")) edit.putFloat("fontSize", o.getDouble("fontSize").toFloat())
            listOf("font", "spacing", "margins").filter(o::has).forEach { edit.putInt(it, o.getInt(it)) }
            if (o.has("keepOn")) edit.putBoolean("keepOn", o.getBoolean("keepOn"))
            edit.apply()
        }
        val books = if (restored == 1) "1 book" else "$restored books"
        return "Restored $books" + if (missing > 0) ". $missing not on this phone: add the files, then restore again." else "."
    } finally {
        temp.deleteRecursively()
    }
}

private fun readNumbers(file: File): Set<Int> = runCatching {
    val a = JSONArray(file.readText())
    List(a.length()) { a.getInt(it) }.toSet()
}.getOrDefault(emptySet())

private fun readLines(file: File): List<HiddenLine> = runCatching {
    val a = JSONArray(file.readText())
    List(a.length()) { a.getJSONObject(it).run { HiddenLine(getString("text"), getBoolean("exact")) } }
}.getOrDefault(emptyList())
