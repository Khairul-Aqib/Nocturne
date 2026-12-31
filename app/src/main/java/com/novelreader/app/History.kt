package com.novelreader.app

import java.time.Instant
import java.time.ZoneId
import org.json.JSONObject

/** A stretch of reading one chapter. [chapter] is its place in the reading order. */
data class Session(val book: String, val chapter: Int, val label: String, val start: Long, val seconds: Int) {
    fun toJson(): JSONObject =
        JSONObject().put("book", book).put("chapter", chapter).put("label", label).put("start", start).put("seconds", seconds)

    companion object {
        fun from(o: JSONObject) =
            Session(o.getString("book"), o.getInt("chapter"), o.getString("label"), o.getLong("start"), o.getInt("seconds"))
    }
}

private const val SAME_SITTING = 10 * 60 * 1000L
private const val KEPT = 2000

/** Adds a session, joining it to the last one if it carries on the same chapter. */
fun addSession(history: List<Session>, new: Session): List<Session> {
    val last = history.lastOrNull()
    if (last != null && last.book == new.book && last.chapter == new.chapter &&
        new.start - (last.start + last.seconds * 1000L) < SAME_SITTING
    ) {
        return history.dropLast(1) + last.copy(seconds = last.seconds + new.seconds)
    }
    return (history + new).takeLast(KEPT)
}

/** Time spent reading, not counting long stretches with the screen left untouched. */
class Stopwatch(private var last: Long) {
    private var counted = 0L
    fun touch(now: Long) {
        counted += (now - last).coerceIn(0, IDLE)
        last = now
    }

    fun seconds(now: Long): Int {
        touch(now)
        return (counted / 1000).toInt()
    }

    private companion object {
        const val IDLE = 2 * 60 * 1000L
    }
}

fun dayOf(time: Long, zone: ZoneId): Long = Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toEpochDay()

/** Totals for the last seven days, oldest first, and for each book overall. */
data class Stats(val days: List<Int>, val chapters: Int, val books: List<Pair<String, Int>>) {
    val today get() = days.last()
    val week get() = days.sum()
}

fun stats(history: List<Session>, now: Long, zone: ZoneId): Stats {
    val today = dayOf(now, zone)
    val week = history.filter { dayOf(it.start, zone) in today - 6..today }
    return Stats(
        List(7) { i -> week.filter { dayOf(it.start, zone) == today - 6 + i }.sumOf { it.seconds } },
        week.distinctBy { it.book to it.chapter }.size,
        history.groupBy { it.book }.map { (book, all) -> book to all.sumOf { it.seconds } }.sortedByDescending { it.second },
    )
}

/** "45 s", "26 m" or "3 h 10 m". */
fun duration(seconds: Int): String = when {
    seconds < 60 -> "$seconds s"
    seconds < 3600 -> "${seconds / 60} m"
    else -> "${seconds / 3600} h ${seconds / 60 % 60} m"
}
