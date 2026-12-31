package com.novelreader.app

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

private const val DC = "http://purl.org/dc/elements/1.1/"

private fun parse(zip: ZipFile, name: String): Element {
    val entry = zip.getEntry(name) ?: error("$name is missing from the EPUB")
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    return zip.getInputStream(entry).use { factory.newDocumentBuilder().parse(it).documentElement }
}

private fun Element.all(name: String, namespace: String = "*"): List<Element> {
    val found = getElementsByTagNameNS(namespace, name)
    return List(found.length) { found.item(it) as Element }
}

private class Package(zip: ZipFile) {
    private val path = parse(zip, "META-INF/container.xml").all("rootfile").first().getAttribute("full-path")
    val root = parse(zip, path)
    /** The folder the package's links are relative to, as part of a URL. */
    val folder = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else it.replace(" ", "%20") + "/" }
    val items = root.all("item")
    /** The reading order, without the pages that are only reached by links. */
    val spine = root.all("itemref").filter { it.getAttribute("linear") != "no" }.map { it.getAttribute("idref") }
        .filter { id -> items.any { it.getAttribute("id") == id } }
}

/** How many reading-order pages the EPUB has. */
fun spineSize(file: File): Int = ZipFile(file).use { Package(it).spine.size }

private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun ZipOutputStream.add(name: String, bytes: ByteArray) {
    putNextEntry(ZipEntry(name))
    write(bytes)
    closeEntry()
}

/** Writes one EPUB holding every part's pages in turn. Part N's files go under "pN/". */
fun mergeEpubs(parts: List<File>, out: File, id: String) {
    val manifest = StringBuilder()
    val spine = StringBuilder()
    val contents = StringBuilder()
    var metadata = ""
    ZipOutputStream(out.outputStream().buffered()).use { to ->
        // The format requires this to come first and be stored as it is.
        val type = "application/epub+zip".toByteArray()
        to.putNextEntry(ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = type.size.toLong()
            crc = CRC32().apply { update(type) }.value
        })
        to.write(type)
        to.closeEntry()

        parts.forEachIndexed { i, part ->
            ZipFile(part).use { from ->
                val pack = Package(from)
                if (i == 0) {
                    metadata = listOf("title", "creator", "language", "description").joinToString("") { name ->
                        pack.root.all(name, DC).joinToString("") { "<dc:$name>${escape(it.textContent)}</dc:$name>" }
                    }
                }
                pack.items.forEach { item ->
                    val media = item.getAttribute("media-type")
                    if (media == "application/x-dtbncx+xml") return@forEach
                    // Only one contents page, and one cover, are allowed.
                    val properties = item.getAttribute("properties").split(' ')
                        .filter { it.isNotEmpty() && it != "nav" && (i == 0 || it != "cover-image") }
                    manifest.append("<item id=\"p$i-${escape(item.getAttribute("id"))}\" href=\"p$i/${escape(pack.folder + item.getAttribute("href"))}\" media-type=\"${escape(media)}\"")
                    if (properties.isNotEmpty()) manifest.append(" properties=\"${escape(properties.joinToString(" "))}\"")
                    manifest.append("/>")
                }
                pack.spine.forEach { spine.append("<itemref idref=\"p$i-${escape(it)}\"/>") }
                pack.spine.firstOrNull()?.let { first ->
                    val href = pack.items.first { it.getAttribute("id") == first }.getAttribute("href")
                    contents.append("<li><a href=\"p$i/${escape(pack.folder + href)}\">Part ${i + 1}</a></li>")
                }
                from.entries().asSequence()
                    .filter { !it.isDirectory && it.name != "mimetype" && !it.name.startsWith("META-INF/") }
                    .forEach { entry -> to.add("p$i/${entry.name}", from.getInputStream(entry).use { it.readBytes() }) }
            }
        }

        to.add(
            "META-INF/container.xml",
            ("<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">" +
                "<rootfiles><rootfile full-path=\"series.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>").toByteArray(),
        )
        to.add(
            "series-nav.xhtml",
            ("<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\">" +
                "<head><title>Contents</title></head><body><nav epub:type=\"toc\"><ol>$contents</ol></nav></body></html>").toByteArray(),
        )
        to.add(
            "series.opf",
            ("<?xml version=\"1.0\" encoding=\"utf-8\"?><package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"id\">" +
                "<metadata xmlns:dc=\"$DC\"><dc:identifier id=\"id\">nocturne-$id</dc:identifier>$metadata" +
                "<meta property=\"dcterms:modified\">2000-01-01T00:00:00Z</meta></metadata>" +
                "<manifest><item id=\"nav\" href=\"series-nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>$manifest</manifest>" +
                "<spine>$spine</spine></package>").toByteArray(),
        )
    }
}

/** The first and last chapter numbers a book prints, or null if it prints none. */
fun chapterRange(titles: List<String>): IntRange? {
    val numbers = titles.mapNotNull(::chapterNumber)
    return if (numbers.isEmpty()) null else numbers.min()..numbers.max()
}

/** What to warn about before joining books with these chapter ranges, in this order. */
fun gapNote(ranges: List<IntRange?>): String {
    if (ranges.any { it == null }) return "Chapter numbers couldn't be checked."
    val notes = ranges.filterNotNull().zipWithNext().mapNotNull { (a, b) ->
        when {
            b.first > a.last + 1 -> "Chapters ${a.last + 1}–${b.first - 1} are in neither file."
            b.first <= a.last -> "Chapters ${b.first}–${minOf(a.last, b.last)} appear twice."
            else -> null
        }
    }
    return if (notes.isEmpty()) "No gaps or overlaps found." else notes.joinToString("\n")
}
