package com.novelreader.app

private val heading = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
internal val tag = Regex("<[^>]+>")

/** The chapter name from a page's first heading, without decoration such as "###". */
fun headingOf(html: String): String? =
    heading.find(html)?.groupValues?.get(1)
        ?.replace(tag, " ")
        ?.replace("&amp;", "&")?.replace("&#39;", "'")?.replace("&apos;", "'")?.replace("&quot;", "\"")
        ?.replace(Regex("\\s+"), " ")
        ?.trim(' ', '#')
        ?.take(80)
        ?.ifEmpty { null }

private val numbered = Regex("^ch[a-z]*r\\s*(\\d+)", RegexOption.IGNORE_CASE)

/** The chapter number the book itself prints, tolerating typos such as "Chpter". */
fun chapterNumber(title: String): Int? = numbered.find(title)?.groupValues?.get(1)?.toIntOrNull()

/** "Chapter 7" for numbered headings, otherwise the heading itself. */
fun chapterLabel(title: String): String = chapterNumber(title)?.let { "Chapter $it" } ?: title
