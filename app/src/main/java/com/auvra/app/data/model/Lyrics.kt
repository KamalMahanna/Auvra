package com.auvra.app.data.model

// Offsets refer to the displayed text, including any spaces between repeated words.
data class LyricSpan(val start: Int, val end: Int, val startMs: Long, val endMs: Long) {
    fun progress(positionMs: Long): Float = when {
        positionMs <= startMs -> 0f
        positionMs >= endMs -> 1f
        else -> (positionMs - startMs).toFloat() / (endMs - startMs)
    }
}

data class LyricLine(val timeMs: Long?, val text: String, val spans: List<LyricSpan> = emptyList())

internal data class LyricPart(val text: String, val startMs: Long? = null, val endMs: Long? = null)

// Build the text and its offsets together. Adjacent timed pieces can be syllables of one word.
internal fun timedLyricLine(startMs: Long, parts: List<LyricPart>, endMs: Long? = null): LyricLine {
    val text = StringBuilder()
    val spans = mutableListOf<LyricSpan>()
    var space = false
    for ((index, part) in parts.withIndex()) {
        val before = text.length
        for (char in decodeHtmlEntities(part.text)) {
            if (char.isWhitespace()) {
                space = text.isNotEmpty()
            } else {
                if (space) text.append(' ')
                space = false
                text.append(char)
            }
        }
        val start = part.startMs ?: continue
        if (text.length == before || start < 0) continue
        val from = if (text[before] == ' ') before + 1 else before
        // An empty trailing stamp can close the previous syllable. Keep explicit pauses intact.
        val end = part.endMs?.takeIf { it > start }
            ?: (index + 1 until parts.size).firstNotNullOfOrNull { parts[it].startMs?.takeIf { t -> t > start } }
            ?: endMs?.takeIf { it > start }
            ?: (start + 800)
        spans += LyricSpan(from, text.length, start, end)
    }
    val content = text.toString()
    // Backing vocals can overlap the lead, so keep explicit spans in text order.
    // A single timestamp around a whole phrase carries no word boundaries.
    if (spans.size == 1 && ' ' in content) return LyricLine(startMs, content)
    return LyricLine(startMs, content, spans)
}

data class Lyrics(val lines: List<LyricLine>) {
    val synced = lines.firstOrNull()?.timeMs != null

    fun activeIndex(positionMs: Long): Int {
        if (!synced) return -1
        val index = lines.binarySearchBy(positionMs) { it.timeMs }
        return if (index >= 0) index else -index - 2
    }

    companion object {
        private val stamp = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
        private val wordStamp = Regex("""<(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?>""")
        private val voiceTag = Regex("""^\s*(?:<R>|v\d+:)\s*""", RegexOption.IGNORE_CASE)
        private val offset = Regex("""(?i)\[offset:([+-]?\d+)]""")

        private data class LrcRow(val start: Long, val body: String, val delta: Long)

        private fun MatchResult.millis(): Long {
            val (minutes, seconds, fraction) = destructured
            return minutes.toLong() * 60000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
        }

        fun parse(synced: String?, plain: String?): Lyrics {
            val lrc = synced.orEmpty()
            val shift = offset.find(lrc)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val rows = lrc.lineSequence().flatMap { row ->
                val body = row.replace(stamp, "").replace(voiceTag, "").trim()
                val stamps = stamp.findAll(row).map { it.millis() }.toList()
                stamps.map { time -> LrcRow((time - shift).coerceAtLeast(0), body, time - stamps.first() - shift) }
            }.sortedBy { it.start }.toList()
            val timed = rows.mapIndexed { index, row ->
                val markers = wordStamp.findAll(row.body).toList()
                if (markers.isEmpty()) return@mapIndexed LyricLine(row.start, decodeHtmlEntities(row.body))
                val parts = buildList {
                    add(LyricPart(row.body.substring(0, markers.first().range.first)))
                    markers.forEachIndexed { i, marker ->
                        val until = markers.getOrNull(i + 1)?.range?.first ?: row.body.length
                        val text = row.body.substring(marker.range.last + 1, until)
                        add(LyricPart(text, (marker.millis() + row.delta).coerceAtLeast(0)))
                    }
                }
                timedLyricLine(row.start, parts, rows.getOrNull(index + 1)?.start)
            }
            // Blank timed lines mark gaps between verses. Never invent timings for plain text.
            if (timed.any { it.text.isNotBlank() }) return Lyrics(timed)
            return Lyrics(plain.orEmpty().lineSequence().map { decodeHtmlEntities(it.trim()) }
                .filter { it.isNotBlank() }.map { LyricLine(null, it) }.toList())
        }
    }
}

private val hexEntity = Regex("""&#x([0-9a-fA-F]+);""")
private val decEntity = Regex("""&#(\d+);""")

internal fun decodeHtmlEntities(text: String): String {
    if ('&' !in text) return text
    return text
        .replace(hexEntity) { codePointEntity(it.groupValues[1], 16, it.value) }
        .replace(decEntity) { codePointEntity(it.groupValues[1], 10, it.value) }
        .replace("&apos;", "'")
        .replace("&quot;", "\"")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
}

private fun codePointEntity(digits: String, radix: Int, fallback: String): String {
    val cp = digits.toIntOrNull(radix) ?: return fallback
    return if (Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else fallback
}
