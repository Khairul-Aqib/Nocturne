import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val OPF = "http://www.idpf.org/2007/opf"

private fun parse(zip: ZipFile, name: String): Document {
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    return zip.getInputStream(zip.getEntry(name) ?: error("$name is missing from the EPUB")).use { factory.newDocumentBuilder().parse(it) }
}

private fun Document.all(name: String): List<Element> {
    val found = getElementsByTagNameNS("*", name)
    return List(found.length) { found.item(it) as Element }
}

private class Opened(zip: ZipFile) {
    val path: String = parse(zip, "META-INF/container.xml").all("rootfile").first().getAttribute("full-path")
    val document = parse(zip, path)
    val folder = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
    val items = document.all("item")
    val spine = document.all("itemref").filter { it.getAttribute("linear") != "no" }.map { it.getAttribute("idref") }
        .filter { id -> items.any { it.getAttribute("id") == id } }
}

private fun decode(href: String) = java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")

private fun normal(path: String): String {
    val out = ArrayList<String>()
    path.split('/').forEach { if (it == "..") out.removeLastOrNull() else if (it != "." && it.isNotEmpty()) out.add(it) }
    return out.joinToString("/")
}

private fun ZipOutputStream.add(name: String, bytes: ByteArray) {
    putNextEntry(ZipEntry(name))
    write(bytes)
    closeEntry()
}

/**
 * Writes [base] with the chosen pages of each addition after its own. Nothing already in [base]
 * is renamed, so a reading place saved in it still points at the same page. Returns the page count.
 */
fun appendEpub(base: File, additions: List<Pair<File, Set<Int>>>, out: File): Int = ZipFile(base).use { from ->
    val pack = Opened(from)
    val manifest = pack.document.all("manifest").first()
    val spine = pack.document.all("spine").first()
    var total = pack.spine.size
    var next = 1
    ZipOutputStream(out.outputStream().buffered()).use { to ->
        val type = "application/epub+zip".toByteArray()
        to.putNextEntry(ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = type.size.toLong()
            crc = CRC32().apply { update(type) }.value
        })
        to.write(type)
        to.closeEntry()
        val names = from.entries().asSequence().map { it.name }.toList()
        names.filter { it != "mimetype" && it != pack.path && !it.endsWith("/") }
            .forEach { name -> to.add(name, from.getInputStream(from.getEntry(name)).use { it.readBytes() }) }

        additions.forEach { (file, keep) ->
            while (names.any { it.startsWith("${pack.folder}a$next/") }) next++
            val prefix = "a$next"
            next++
            ZipFile(file).use { source ->
                val add = Opened(source)
                val kept = add.spine.filterIndexed { i, _ -> i in keep }
                val dropped = mutableSetOf<String>()
                add.items.forEach { item ->
                    val id = item.getAttribute("id")
                    val media = item.getAttribute("media-type")
                    val page = media.contains("html")
                    // Contents pages and pages not asked for are left behind; pictures and styles come along.
                    if (media == "application/x-dtbncx+xml" || (page && id !in kept)) {
                        dropped += normal(add.folder + decode(item.getAttribute("href")))
                        return@forEach
                    }
                    manifest.appendChild(pack.document.createElementNS(OPF, "item").apply {
                        setAttribute("id", "$prefix-$id")
                        setAttribute("href", "$prefix/${add.folder.replace(" ", "%20")}${item.getAttribute("href")}")
                        setAttribute("media-type", media)
                    })
                }
                kept.forEach { id ->
                    spine.appendChild(pack.document.createElementNS(OPF, "itemref").apply { setAttribute("idref", "$prefix-$id") })
                }
                total += kept.size
                source.entries().asSequence()
                    .filter { !it.isDirectory && it.name != "mimetype" && !it.name.startsWith("META-INF/") && it.name !in dropped }
                    .forEach { entry -> to.add("${pack.folder}$prefix/${entry.name}", source.getInputStream(entry).use { it.readBytes() }) }
            }
        }
        to.putNextEntry(ZipEntry(pack.path))
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(pack.document), StreamResult(to))
        to.closeEntry()
    }
    total
}
