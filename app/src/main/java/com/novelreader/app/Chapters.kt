package com.novelreader.app

import java.io.File
import org.json.JSONArray
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.TransformingResource

private val heading = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val numberedHeading = Regex("^ch[a-z]*r\\s*(\\d+)\\b[\\s:.\\-–—]*(.*)$", RegexOption.IGNORE_CASE)

private const val PAW = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"16\" height=\"16\" viewBox=\"0 0 24 24\" " +
    "fill=\"#B7A6FF\" style=\"vertical-align:middle;margin:0 10px\"><ellipse cx=\"12\" cy=\"16.5\" rx=\"6\" ry=\"5\"/>" +
    "<circle cx=\"4\" cy=\"11\" r=\"2.6\"/><circle cx=\"9\" cy=\"5.5\" r=\"2.8\"/><circle cx=\"15\" cy=\"5.5\" r=\"2.8\"/>" +
    "<circle cx=\"20\" cy=\"11\" r=\"2.6\"/></svg>"

private const val RULE = "<span style=\"display:inline-block;width:44px;height:1px;background:#55467F;vertical-align:middle\"></span>"

/**
 * Redraws a numbered chapter heading such as "### Chapter 626 ###", and drops a following
 * line that only repeats the number. Other pages are returned unchanged.
 */
fun styleHeading(html: String): String {
    val match = heading.find(html) ?: return html
    val found = numberedHeading.find(headingOf(match.value) ?: return html) ?: return html
    val (number, name) = found.destructured
    val subtitle = name.trim(' ', '#').replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val styled = "<div style=\"text-align:center;text-indent:0;margin:0 0 2em\">" +
        "<h1 style=\"text-align:center;font-size:2.8em;line-height:1.2;margin:0\">" +
        "<span style=\"display:block;font-size:0.28em;letter-spacing:0.3em;color:#B7A6FF\">CHAPTER </span>$number</h1>" +
        (if (subtitle.isEmpty()) "" else "<div style=\"text-align:center\">$subtitle</div>") +
        "<div style=\"text-align:center;margin-top:0.6em\">$RULE$PAW$RULE</div></div>"
    val repeated = Regex("^\\s*<p\\b[^>]*>\\s*(?:<br\\s*/?>\\s*)?$number\\s*\\.?\\s*</p>", RegexOption.IGNORE_CASE)
    return html.substring(0, match.range.first) + styled +
        html.substring(match.range.last + 1).replaceFirst(repeated, "")
}

private val paragraph = Regex("<p\\b[^>]*?(?:/>|>(.*?)</p>)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val entity = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);")
private val entities = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")
private val space = Regex("[\\s\\u00a0]+")

/** A line as it is compared: entities decoded and runs of spaces made one. */
fun plain(text: String): String = text.replace(space, " ").trim()

private fun textOf(html: String) = plain(
    html.replace(tag, "").replace(entity) { match ->
        val name = match.groupValues[1]
        val code = when {
            name.startsWith("#x") -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> null
        }
        if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else entities[name] ?: match.value
    }
)

/** Drops the paragraphs the reader has hidden. */
fun hideLines(html: String, hidden: List<HiddenLine>): String {
    if (hidden.isEmpty()) return html
    return paragraph.replace(html) { match ->
        val text = textOf(match.groupValues[1])
        val drop = text.isNotEmpty() && hidden.any {
            if (it.exact) text == plain(it.text) else text.contains(plain(it.text), ignoreCase = true)
        }
        if (drop) "" else match.value
    }
}

/** Applies [hideLines] and [styleHeading] to each page as it is loaded. The EPUB file itself is not changed. */
fun styledPage(url: Url, resource: Resource, hidden: List<HiddenLine>): Resource {
    val path = url.path?.lowercase() ?: return resource
    if (!path.endsWith("html") && !path.endsWith(".htm")) return resource
    return object : TransformingResource(resource) {
        override suspend fun transform(data: Try<ByteArray, ReadError>): Try<ByteArray, ReadError> =
            data.map { styleHeading(hideLines(it.decodeToString(), hidden)).encodeToByteArray() }
    }
}

/**
 * One title per reading-order entry. Some books put whole chapters into their contents
 * labels, so headings are preferred. The result is cached because books can be very long.
 */
suspend fun chapterTitles(publication: Publication, cache: File): List<String> {
    if (cache.exists()) {
        val array = JSONArray(cache.readText())
        if (array.length() == publication.readingOrder.size) return List(array.length()) { array.getString(it) }
    }
    val contents = publication.tableOfContents.associate { it.url().toString() to it.title }
    val titles = publication.readingOrder.mapIndexed { i, link ->
        val resource = publication.get(link)
        val html = try {
            resource?.read()?.getOrNull()?.decodeToString()
        } finally {
            resource?.close()
        }
        html?.let(::headingOf)
            ?: contents[link.url().toString()]?.trim()?.take(80)?.ifEmpty { null }
            ?: if (i == 0) "Cover" else "Page ${i + 1}"
    }
    cache.writeText(JSONArray(titles).toString())
    return titles
}
