package com.auvra.app.data.model

data class LyricLine(val timeMs: Long?, val text: String)

data class Lyrics(val lines: List<LyricLine>) {
    val synced = lines.firstOrNull()?.timeMs != null

    fun activeIndex(positionMs: Long): Int {
        if (!synced) return -1
        val index = lines.binarySearchBy(positionMs) { it.timeMs }
        return if (index >= 0) index else -index - 2
    }

    companion object {
        private val stamp = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
        private val offset = Regex("""(?i)\[offset:([+-]?\d+)]""")

        fun parse(synced: String?, plain: String?): Lyrics {
            val lrc = synced.orEmpty()
            val shift = offset.find(lrc)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val timed = lrc.lineSequence().flatMap { row ->
                val text = row.replace(stamp, "").trim()
                stamp.findAll(row).map { match ->
                    val (minutes, seconds, fraction) = match.destructured
                    val ms = minutes.toLong() * 60000 + seconds.toLong() * 1000 +
                        fraction.padEnd(3, '0').toLong() - shift
                    LyricLine(ms.coerceAtLeast(0), text)
                }
            }.sortedBy { it.timeMs }.toList()
            // Blank timed lines mark gaps between verses. Never invent timings for plain text.
            if (timed.any { it.text.isNotBlank() }) return Lyrics(timed)
            return Lyrics(plain.orEmpty().lineSequence().map { it.trim() }
                .filter { it.isNotBlank() }.map { LyricLine(null, it) }.toList())
        }
    }
}
