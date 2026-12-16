package com.auvra.app.data.repository

import com.auvra.app.data.model.LyricLine
import com.auvra.app.data.model.LyricPart
import com.auvra.app.data.model.Lyrics
import com.auvra.app.data.model.decodeHtmlEntities
import com.auvra.app.data.model.timedLyricLine
import com.squareup.moshi.Moshi
import java.io.StringReader
import java.text.Normalizer
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.min
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

private val fromSuffix = Regex("""(?i)\s*[\[(]from [^\])]*[\])]|\s*[\[(]from .+$""")
private val creditNoise = listOf(
    Regex("""(?i)\s*[(\[]\s*(?:feat|ft|featuring|with)\b[^)\]]*[)\]]"""),
    Regex("""(?i)\s+(?:feat|ft|featuring)\.?\s+.*$"""),
    Regex("""(?i)\s*[(\[]\s*(?:official\s*)?(?:music\s*)?(?:video|audio|visuali[sz]er|lyrics?\s*video|lyrics?|m/?v|hd|hq|4k|full\s*song)\s*[)\]]"""),
    Regex("""(?i)\s*[(\[]\s*official\s*[)\]]""")
)
private val whitespace = Regex("""\s+""")

internal fun cleanLyricsTitle(title: String): String {
    var name = title.replace(fromSuffix, " ")
    for (pattern in creditNoise) name = name.replace(pattern, " ")
    return name.replace(whitespace, " ").trim().trimEnd(',', '-', '–', '—').trim().ifBlank { title.trim() }
}

// ---- lrc.red / BiniLyrics matching ------------------------------------------------------------

private val isrcPattern = Regex("""[A-Z]{2}[A-Z0-9]{3}\d{7}""")
private val bracketed = Regex("""[(\[][^)\]]*[)\]]""")
private val combiningMarks = Regex("""\p{Mn}+""")
private val artistSeparators = Regex("""\s*(?:,|&|;|/|\s+and\s+|\s+x\s+|\s+with\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""", RegexOption.IGNORE_CASE)
private val versionWords = setOf(
    "live", "remix", "remixed", "mix", "acoustic", "unplugged", "instrumental",
    "karaoke", "cappella", "acapella", "demo", "edit", "version", "cover",
    "sped", "slowed", "reverb", "nightcore", "lofi", "orchestral", "extended"
)

internal fun normalizeIsrc(isrc: String?): String? =
    isrc?.trim()?.uppercase(Locale.ROOT)?.takeIf { isrcPattern.matches(it) }

internal data class LrcRedMatchCandidate(
    val isrc: String?,
    val title: String?,
    val artist: String?,
    val duration: Double?,
    val lyricsUrl: String? = null
)

internal fun bestLrcRedHit(
    hits: List<LrcRedMatchCandidate>,
    title: String,
    artist: String,
    durationSec: Int?
): LrcRedMatchCandidate? {
    val wantedTitle = coreOf(title)
    val wantedVersion = versionOf(title)
    val wantedArtists = artistsOf(artist)
    fun distance(hit: LrcRedMatchCandidate): Double =
        if (durationSec != null && durationSec > 0 && hit.duration != null) abs(hit.duration - durationSec) else 0.0

    return hits.filter { hit ->
        val name = hit.title ?: return@filter false
        normalizeIsrc(hit.isrc) != null &&
            coreOf(name) == wantedTitle &&
            versionOf(name) == wantedVersion &&
            (wantedArtists.isEmpty() || artistsOf(hit.artist.orEmpty()).any { it in wantedArtists }) &&
            (durationSec == null || durationSec <= 0 || (hit.duration != null && abs(hit.duration - durationSec) <= 3.0))
    }.minByOrNull(::distance)
}

private fun coreOf(title: String): String =
    normalizedTerm(title.replace(bracketed, " ").substringBefore(" - ")).ifEmpty { normalizedTerm(title) }

private fun versionOf(title: String): Set<String> {
    val extras = bracketed.findAll(title).joinToString(" ") { it.value } + " " + title.substringAfter(" - ", "")
    return normalizedTerm(extras).split(' ').filter { it in versionWords }.toSet()
}

private fun artistsOf(artist: String): Set<String> =
    artist.split(artistSeparators).map(::normalizedTerm).filter { it.isNotEmpty() }.toSet()

private fun normalizedTerm(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .lowercase(Locale.ROOT)
        .map { if (it.isLetterOrDigit()) it else ' ' }
        .joinToString("")
        .replace(whitespace, " ")
        .trim()

// ---- TTML parsing -----------------------------------------------------------------------------

private val skippedTtmlRoles = setOf("x-translation", "x-roman")

internal fun parseTtmlLyrics(ttml: String): Lyrics = runCatching {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        // Expat on Android rejects Apache features individually; harden each one best-effort.
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { isExpandEntityReferences = false }
    }
    val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(ttml)))
    val paragraphs = doc.getElementsByTagName("p")
    val lines = ArrayList<LyricLine>(paragraphs.length)
    for (i in 0 until paragraphs.length) {
        val p = paragraphs.item(i) as? Element ?: continue
        val lead = mutableListOf<LyricPart>()
        val backing = mutableListOf<LyricPart>()
        collectTtmlText(p, lead, backing)
        if (backing.isNotEmpty()) {
            lead += LyricPart(" ")
            lead += backing
        }
        val firstSpan = lead.mapNotNull { it.startMs }.minOrNull()
        val begin = listOfNotNull(parseTtmlTimeMs(p.getAttribute("begin")), firstSpan).minOrNull() ?: continue
        val line = timedLyricLine(begin, lead, p.ttmlEnd(begin))
        if (line.text.isNotEmpty()) lines += line
    }
    Lyrics(lines.sortedBy { it.timeMs })
}.getOrDefault(Lyrics(emptyList()))

private fun Element.ttmlEnd(begin: Long?): Long? =
    parseTtmlTimeMs(getAttribute("end")) ?: begin?.let { start ->
        parseTtmlTimeMs(getAttribute("dur"))?.let { start + it }
    }

private fun collectTtmlText(
    node: Node,
    target: MutableList<LyricPart>,
    backing: MutableList<LyricPart>,
    begin: Long? = null,
    end: Long? = null
) {
    val children = node.childNodes
    for (i in 0 until children.length) {
        val child = children.item(i)
        if (child is Element) {
            val role = child.qualifiedAttr("ttm:role")
            if (role in skippedTtmlRoles) continue
            val start = parseTtmlTimeMs(child.getAttribute("begin"))
            val until = child.ttmlEnd(start) ?: if (start == null) end else null
            collectTtmlText(child, if (role == "x-bg") backing else target, backing, start ?: begin, until)
        } else if (child.nodeType == Node.TEXT_NODE || child.nodeType == Node.CDATA_SECTION_NODE) {
            target += LyricPart(child.textContent.orEmpty(), begin, end)
        }
    }
}

private fun Element.qualifiedAttr(name: String): String {
    getAttribute(name).takeIf { it.isNotEmpty() }?.let { return it }
    val local = name.substringAfter(':')
    val attrs = attributes ?: return ""
    for (i in 0 until attrs.length) {
        val attr = attrs.item(i) ?: continue
        if (attr.nodeName == name || attr.nodeName == local || attr.localName == local) {
            return attr.nodeValue.orEmpty()
        }
    }
    return ""
}

internal fun parseTtmlTimeMs(value: String?): Long? {
    val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (raw.endsWith("ms")) return raw.dropLast(2).toDoubleOrNull()?.toLong()
    val parts = raw.removeSuffix("s").split(':')
    val seconds = when (parts.size) {
        1 -> parts[0].toDoubleOrNull()
        2 -> parts[0].toDoubleOrNull()?.let { m -> parts[1].toDoubleOrNull()?.let { m * 60 + it } }
        3 -> parts[0].toDoubleOrNull()?.let { h ->
            parts[1].toDoubleOrNull()?.let { m -> parts[2].toDoubleOrNull()?.let { h * 3600 + m * 60 + it } }
        }
        else -> null
    } ?: return null
    return (seconds * 1000).toLong()
}

// ---- Provider envelope & KaraokeLrc parsing ---------------------------------------------------

private val ttElement = Regex("""<tt(?:\s|>)""", RegexOption.IGNORE_CASE)
private val providerErrorText = Regex("""(?i)\b(?:lyrics? (?:not found|unavailable)|error)\b""")
private val metadataTagLine = Regex("""\[[A-Za-z]+:.*]""")
private val karaokeLine = Regex("""^\[(\d{1,8}),(\d{1,8})](.*)$""")
private val karaokeWordTime = Regex("""\((\d{1,8}),(\d{1,8})(?:,\d{1,8})?\)""")
private val karaokeContentAttr = Regex("""LyricContent\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
private val contentKeys = listOf(
    "ttml", "ttmlContent", "lyrics", "lrc", "content", "text",
    "syncedLyrics", "plainLyrics", "line", "lines", "lyric",
    "data", "result", "response"
)

internal fun parseProviderLyrics(raw: String, moshi: Moshi): Lyrics {
    val content = unwrapProviderContent(raw, moshi) ?: return Lyrics(emptyList())
    val lyrics = when {
        ttElement.containsMatchIn(content) || content.contains("http://www.w3.org/ns/ttml", ignoreCase = true) ->
            parseTtmlLyrics(content)
        looksLikeKaraokeLrc(content) -> parseKaraokeLrc(content)
        content.trimStart().startsWith("<") -> Lyrics(emptyList())
        else -> {
            val synced = Lyrics.parse(content, null)
            when {
                synced.lines.isNotEmpty() -> synced
                providerErrorText.containsMatchIn(content) -> Lyrics(emptyList())
                else -> Lyrics(
                    content.lineSequence()
                        .map { decodeHtmlEntities(it.trim()) }
                        .filter { it.isNotEmpty() && !metadataTagLine.matches(it) }
                        .map { LyricLine(null, it) }
                        .toList()
                )
            }
        }
    }
    return if (lyrics.lines.any { it.text.isNotBlank() } && !isInstrumentalNotice(lyrics)) lyrics else Lyrics(emptyList())
}

private fun unwrapProviderContent(raw: String, moshi: Moshi): String? {
    var value = raw.replace("\uFEFF", "").trim()
    if (value.startsWith("```")) {
        value = value.lineSequence().drop(1).toList()
            .let { if (it.lastOrNull()?.trim() == "```") it.dropLast(1) else it }
            .joinToString("\n").trim()
    }
    if (value.isBlank()) return null
    val looksJson = value.startsWith("{") || value.startsWith("\"") || value.startsWith("[{") || value.startsWith("[\"")
    val adapter = moshi.adapter(Any::class.java)
    val parsed = if (looksJson) runCatching { adapter.fromJson(value) }.getOrNull() else null
    val unwrapped = if (parsed != null) extractFromJson(parsed, adapter)?.trim() else value
    if (unwrapped.isNullOrBlank()) return null
    return if (unwrapped.contains("&lt;tt", ignoreCase = true)) decodeHtmlEntities(unwrapped) else unwrapped
}

private fun extractFromJson(node: Any?, adapter: com.squareup.moshi.JsonAdapter<Any>): String? = when (node) {
    null -> null
    is String -> {
        val text = node.trim()
        val nested = if (text.startsWith("{") || text.startsWith("[")) {
            runCatching { adapter.fromJson(text) }.getOrNull()
        } else null
        if (nested != null) extractFromJson(nested, adapter) else text
    }
    is List<*> -> node.mapNotNull { extractFromJson(it, adapter) }.joinToString("\n").takeIf { it.isNotBlank() }
    is Map<*, *> -> {
        val err = node["error"]
        if (node["isError"] == true || node["ok"] == false || (err != null && err != false && err != "")) {
            null
        } else {
            contentKeys.asSequence().mapNotNull { node[it]?.let { v -> extractFromJson(v, adapter) } }.firstOrNull()
                ?: (node["metadata"] as? Map<*, *>)?.let { extractFromJson(it, adapter) }
                ?: node["words"]?.let { extractFromJson(it, adapter) }
        }
    }
    else -> null
}

private fun karaokeBody(raw: String): String =
    karaokeContentAttr.find(raw)?.groupValues?.get(1)?.let(::decodeHtmlEntities) ?: raw

internal fun looksLikeKaraokeLrc(raw: String): Boolean = karaokeBody(raw).lineSequence().any { line ->
    val body = karaokeLine.matchEntire(line.trim())?.groupValues?.get(3) ?: return@any false
    karaokeWordTime.containsMatchIn(body)
}

internal fun parseKaraokeLrc(raw: String): Lyrics {
    val lines = karaokeBody(raw).lineSequence().mapNotNull { source ->
        val match = karaokeLine.matchEntire(source.trim()) ?: return@mapNotNull null
        val start = match.groupValues[1].toLong()
        val body = match.groupValues[3].trim()
        val markers = karaokeWordTime.findAll(body).toList()
        if (markers.isEmpty()) return@mapNotNull LyricLine(start, decodeHtmlEntities(body))
        // YRC places each timestamp before its text, QRC puts it after.
        val prefix = markers.first().range.first == 0
        val parts = buildList {
            var cursor = 0
            markers.forEachIndexed { i, marker ->
                val from = if (prefix) marker.range.last + 1 else cursor
                val to = if (prefix) markers.getOrNull(i + 1)?.range?.first ?: body.length else marker.range.first
                val time = marker.groupValues[1].toLong()
                add(LyricPart(body.substring(from, to), time, time + marker.groupValues[2].toLong()))
                cursor = marker.range.last + 1
            }
            if (!prefix && cursor < body.length) add(LyricPart(body.substring(cursor)))
        }
        timedLyricLine(start, parts, start + match.groupValues[2].toLong()).takeIf { it.text.isNotEmpty() }
    }.sortedBy { it.timeMs }.toList()
    return Lyrics(lines)
}

// ---- KuGou helpers ----------------------------------------------------------------------------

private val kugouStamped = Regex("""\[\d{2}:\d{2}\.\d{2,3}].*""")
private val kugouCredit = Regex(""".+][^\[]+[:：].+""")
private val kugouInstrumental = Regex("""纯音乐.*欣赏""")
private val kugouParens = Regex("""[(（].*?[)）]""")

internal fun stripKugouParenthetical(value: String): String =
    value.replace(kugouParens, "").trim().ifBlank { value }

internal fun stripKugouCredits(lrc: String): String {
    val lines = lrc.lineSequence().filter { kugouStamped.matches(it) }.toList()
    if (lines.isEmpty()) return ""
    // Restrict head scan to the first half so a trailing credit on a short track isn't treated as a header.
    val headLimit = min(30, lines.size / 2 - 1)
    val headCut = if (headLimit >= 0) {
        (headLimit downTo 0).firstOrNull { kugouCredit.matches(lines[it]) }?.let { it + 1 } ?: 0
    } else 0
    val body = lines.drop(headCut)
    val tailLimit = min(30, body.lastIndex)
    val tailCut = if (tailLimit >= 0) {
        (0..tailLimit).firstOrNull { kugouCredit.matches(body[body.lastIndex - it]) }?.let { it + 1 } ?: 0
    } else 0
    return body.dropLast(tailCut).joinToString("\n")
}

internal fun isInstrumentalNotice(lyrics: Lyrics): Boolean {
    val sung = lyrics.lines.map { it.text.trim() }.filter { it.isNotEmpty() }
    return sung.isNotEmpty() && sung.all { kugouInstrumental.containsMatchIn(it) }
}

// ---- Genius helpers ---------------------------------------------------------------------------

private val geniusTitleSep = Regex("""\s*[-–—:]\s*""")
private val geniusDecor = Regex("""[♪♫★☆【】《》「」~_]""")
private val geniusProducer = Regex("""(?i)\b(?:prod(?:uced)?\.?(?:\s+by)?)\s+.*$""")
private val geniusNoise = Regex(
    """(?i)\s*[(\[]\s*(?:from|feat\.?|ft\.?|featuring|with|prod\.?|produced by|official|lyrical|video|audio|remix|music video|visualizer|mv|hd|4k|hq|full song)[^)\]]*[)\]]|\s*\b(?:official\s+(?:music\s+)?(?:video|audio)|lyrical(?:\s+video)?|full\s+song|4k\s+video|hd\s+video|music\s+video)\b"""
)
private val geniusBareRemove = Regex("""\s*[(\[].*?[)\]]""")
private val geniusNonAlnum = Regex("""[^\p{L}\p{N}\s]""")
private val geniusYouMightLike = Regex("""(?i)\d*You might also like""")
private val geniusTrailingEmbed = Regex("""(?i)\d*Embed\s*$""")
private val geniusContainerOpen = Regex("""<div\b[^>]*data-lyrics-container\s*=\s*["']?true["']?[^>]*>""", RegexOption.IGNORE_CASE)
private val geniusLegacyOpen = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\blyrics\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
private val geniusSkipBlockOpen = Regex(
    """<(div|span)\b[^>]*(?:data-exclude-from-selection\s*=\s*["']?true["']?|LyricsHeader__Container|SongBioPreview|InreadAd)[^>]*>""",
    RegexOption.IGNORE_CASE
)
private val divTag = Regex("""<(/?)div\b[^>]*>""", RegexOption.IGNORE_CASE)
private val spanTag = Regex("""<(/?)span\b[^>]*>""", RegexOption.IGNORE_CASE)
private val scriptStyleButton = Regex("""<(script|style|button)\b[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val brOrP = Regex("""<br\s*/?>|<p\b[^>]*>|</p>""", RegexOption.IGNORE_CASE)
private val anyHtmlTag = Regex("""<[^>]+>""")

internal data class GeniusSearchCandidate(val title: String?, val artistNames: String?, val path: String?, val url: String?)

internal fun geniusSearchQueries(title: String, artist: String): List<String> {
    val cleanTitle = cleanGeniusTerm(title)
    val cleanArtist = cleanGeniusTerm(artist)
    val parts = if (geniusTitleSep.containsMatchIn(cleanTitle)) cleanTitle.split(geniusTitleSep, limit = 2) else null
    val extractedTitle = when {
        parts != null && parts[0].trim().equals(cleanArtist, ignoreCase = true) -> parts[1].trim()
        parts != null && parts[1].trim().equals(cleanArtist, ignoreCase = true) -> parts[0].trim()
        parts != null && parts[0].isNotBlank() && parts[1].isNotBlank() -> parts[1].trim()
        else -> cleanTitle
    }
    val extractedArtist = when {
        parts != null && parts[0].trim().equals(cleanArtist, ignoreCase = true) -> cleanArtist
        parts != null && parts[1].trim().equals(cleanArtist, ignoreCase = true) -> cleanArtist
        parts != null && cleanArtist.isBlank() -> parts[0].trim()
        else -> cleanArtist
    }
    val bare = extractedTitle.replace(geniusBareRemove, " ").replace(geniusNonAlnum, " ").replace(whitespace, " ").trim()
    return buildList {
        if (extractedArtist.isNotBlank() && extractedTitle.isNotBlank()) add("$extractedArtist $extractedTitle".trim())
        if (extractedArtist.isNotBlank() && bare.isNotBlank() && bare != extractedTitle) add("$extractedArtist $bare".trim())
        if (cleanTitle != extractedTitle) {
            add("$cleanArtist $cleanTitle".trim())
            add(cleanTitle)
        }
        if (bare.isNotBlank()) add(bare) else if (extractedTitle.isNotBlank()) add(extractedTitle)
    }.distinct()
}

private fun cleanGeniusTerm(text: String): String = text
    .replace(geniusDecor, " ")
    .replace(geniusNoise, " ")
    .replace(geniusProducer, " ")
    .substringBefore(" | ")
    .replace(whitespace, " ")
    .trim()
    .ifBlank { text.trim() }

internal fun bestGeniusHit(
    candidates: List<GeniusSearchCandidate>,
    targetTitle: String,
    targetArtist: String
): GeniusSearchCandidate? {
    val normTitle = cleanGeniusTerm(targetTitle).replace(geniusBareRemove, " ").replace(whitespace, " ").trim().lowercase(Locale.ROOT)
    val normArtist = cleanGeniusTerm(targetArtist).lowercase(Locale.ROOT)
    return candidates.mapNotNull { item ->
        val t = item.title?.lowercase(Locale.ROOT) ?: ""
        val a = item.artistNames?.lowercase(Locale.ROOT) ?: ""
        val titleOk = normTitle.isNotBlank() && (t == normTitle || t.contains(normTitle) || normTitle.contains(t))
        val artistOk = normArtist.isNotBlank() && (a == normArtist || a.contains(normArtist) || normArtist.contains(a))
        if (!titleOk && !artistOk) return@mapNotNull null
        var score = 0
        if (t == normTitle) score += 50 else if (titleOk) score += 25
        if (artistOk) score += if (a == normArtist) 40 else 20
        val path = item.path.orEmpty()
        if (path.contains("translation", ignoreCase = true) && !normTitle.contains("translation")) score -= 30
        if (path.contains("türkçe", ignoreCase = true) || path.contains("polskie-tlumaczenie", ignoreCase = true)) score -= 40
        if (path.contains("tracklist", ignoreCase = true) || path.contains("album-art", ignoreCase = true)) score -= 50
        if (score > 0 && !item.url.isNullOrBlank()) item to score else null
    }.maxByOrNull { it.second }?.first
}

internal fun parseGeniusHtml(html: String): Lyrics {
    val blocks = extractDivBlocks(html, geniusContainerOpen).ifEmpty { extractDivBlocks(html, geniusLegacyOpen) }
    if (blocks.isEmpty()) return Lyrics(emptyList())
    val combined = blocks.joinToString("\n") { block ->
        val stripped = stripDivBlocks(block, geniusSkipBlockOpen)
            .replace(scriptStyleButton, "")
            .replace(brOrP, "\n")
            .replace(anyHtmlTag, "")
        decodeHtmlEntities(stripped)
    }
    val cleaned = combined
        .replace('\u00A0', ' ')
        .replace('\u200B', ' ')
        .replace('\uFEFF', ' ')
        .replace(geniusYouMightLike, "")
        .trim()
        .replace(geniusTrailingEmbed, "")
        .trim()
    val lines = cleaned.lines()
        .map { it.trim().replace(geniusTrailingEmbed, "").trim() }
        .filter { it.isNotEmpty() }
        .map { LyricLine(null, it) }
    return Lyrics(lines)
}

private fun extractDivBlocks(html: String, openRegex: Regex): List<String> {
    val results = mutableListOf<String>()
    var cursor = 0
    while (cursor < html.length) {
        val open = openRegex.find(html, cursor) ?: break
        val end = findMatchingTagEnd(html, open.range.last + 1, divTag)
        if (end < 0) break
        results += html.substring(open.range.last + 1, end - "</div>".length)
        cursor = end
    }
    return results
}

private fun stripDivBlocks(html: String, openRegex: Regex): String {
    val out = StringBuilder(html.length)
    var cursor = 0
    while (cursor < html.length) {
        val open = openRegex.find(html, cursor)
        if (open == null) {
            out.append(html, cursor, html.length)
            break
        }
        out.append(html, cursor, open.range.first)
        val tagRegex = if (open.groupValues[1].equals("span", ignoreCase = true)) spanTag else divTag
        val end = findMatchingTagEnd(html, open.range.last + 1, tagRegex)
        if (end < 0) break
        cursor = end
    }
    return out.toString()
}

private fun findMatchingTagEnd(html: String, contentStart: Int, tagRegex: Regex): Int {
    var depth = 1
    var match = tagRegex.find(html, contentStart)
    while (match != null) {
        if (match.groupValues[1] == "/") depth-- else depth++
        if (depth == 0) return match.range.last + 1
        match = tagRegex.find(html, match.range.last + 1)
    }
    return -1
}

private val brTag = Regex("""(?i)<br\s*/?>""")

internal fun unescapeSaavnLyrics(raw: String): String =
    decodeHtmlEntities(raw.replace(brTag, "\n").replace(anyHtmlTag, ""))
