package com.yuno.music

import androidx.compose.runtime.Immutable
import com.yuno.CaptionTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

enum class LyricAlignment { START, END }

@Immutable
data class LyricSyllable(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

@Immutable
data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val syllables: List<LyricSyllable> = emptyList(),
)

@Immutable
data class LyricLine(
    val timeMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val background: Boolean = false,
    val alignment: LyricAlignment = LyricAlignment.START,
) {
    val isSynced: Boolean get() = timeMs >= 0L
}

@Immutable
data class LyricsResult(
    val lines: List<LyricLine>,
    val source: String,
    val isSynced: Boolean,
    val isWordSynced: Boolean,
    val credit: String? = null,
)

/**
 * Multi-provider synced lyrics repository inspired by BitChord:
 * BetterLyrics (TTML word-synced) -> LyricsPlus (syllable JSON) -> LRCLIB (LRC/word) -> YT Music timed/plain lyrics.
 */
object LyricsRepository {
    private const val LRCLIB_BASE = "https://lrclib.net/api"
    private const val BETTER_BASE = "https://lyrics-api.boidu.dev"
    private val LYRICS_PLUS_MIRRORS = listOf(
        "https://lyricsplus.binimum.org/v2/lyrics/get",
        "https://lyricsplus-seven.vercel.app/v2/lyrics/get",
        "https://lyrics-plus-backend.vercel.app/v2/lyrics/get",
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 3, TimeUnit.MINUTES))
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, LyricsResult>()

    private val NOISE_PARENS = Regex(
        """\s*[\[(](?:official\s*(?:music\s*)?(?:video|audio|lyric(?:s)?\s*video|visualizer)|lyrics?|audio|hd|4k|hq|mv|live|remastered(?:\s+\d{4})?|explicit|clean)[^)\]]*[\])]""",
        RegexOption.IGNORE_CASE,
    )
    private val PIPE_TAIL = Regex("""\s*\|\s*.*$""")
    private val FEAT_TAIL = Regex("""\s+(?:ft\.?|feat\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val TOPIC_SUFFIX = Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE)
    private val DUET_PREFIX = Regex("""^\s*v(\d+)\s*:\s*""", RegexOption.IGNORE_CASE)
    private val LRC_LINE_STAMP = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?]""")
    private val WORD_STAMP = Regex("""<(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?>\s*([^<]*)""")

    fun cached(videoId: String): LyricsResult? = cache[videoId]

    fun clearCache(videoId: String) {
        cache.remove(videoId)
    }

    suspend fun getLyrics(
        videoId: String,
        title: String,
        artist: String,
        durationSec: Long = 0L,
        forceRefresh: Boolean = false,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        if (!forceRefresh) cache[videoId]?.let { return@withContext it }

        val cleanTitle = cleanTitle(title)
        val cleanArtist = cleanArtist(artist)
        val result = coroutineScope {
            val betterJob = async { runCatching { fetchBetterLyrics(cleanTitle, cleanArtist, durationSec) }.getOrNull() }
            val plusJob = async { runCatching { fetchLyricsPlus(cleanTitle, cleanArtist, durationSec) }.getOrNull() }
            val lrcJob = async { runCatching { fetchLrcLib(cleanTitle, cleanArtist, durationSec) }.getOrNull() }
            val ytJob = async { runCatching { fetchYouTubeMusic(videoId) }.getOrNull() }

            betterJob.await()
                ?: plusJob.await()
                ?: lrcJob.await()?.takeIf { it.isSynced }
                ?: ytJob.await()?.takeIf { it.isSynced }
                ?: lrcJob.await()
                ?: ytJob.await()
        }
        if (result != null && result.lines.isNotEmpty()) {
            cache[videoId] = result
        }
        result
    }

    suspend fun searchManual(
        videoId: String,
        customTitle: String,
        customArtist: String,
        durationSec: Long = 0L,
    ): LyricsResult? {
        cache.remove(videoId)
        return getLyrics(videoId, customTitle, customArtist, durationSec, forceRefresh = true)
    }

    /** Translates all lyric lines using Yuno's bundled on-device ML Kit translator. */
    suspend fun translateLines(
        lines: List<LyricLine>,
        targetLang: String = Locale.getDefault().language.ifBlank { "en" },
    ): List<String>? = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext null
        try {
            val targetCode = CaptionTranslator.code(targetLang) ?: return@withContext null
            val nonEmpty = lines.map { it.text }.filter { it.isNotBlank() }
            val sample = nonEmpty.take(6).joinToString(" ")
            val sourceCode = guessSourceLanguage(sample, targetCode)
            if (sourceCode == targetCode) return@withContext null
            CaptionTranslator.prepare(sourceCode, targetCode)
            val translated = Array<String?>(lines.size) { null }
            val indexed = lines.mapIndexed { idx, line -> idx to line.text }.filter { it.second.isNotBlank() }
            CaptionTranslator.translate(sourceCode, targetCode, indexed) { idx, out ->
                translated[idx] = out
            }
            translated.mapIndexed { idx, s -> s ?: lines[idx].text }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            null
        }
    }

    private fun guessSourceLanguage(sample: String, targetCode: String): String {
        val hasCjk = sample.any { it.code in 0x4E00..0x9FFF }
        val hasHangul = sample.any { it.code in 0xAC00..0xD7AF }
        val hasKana = sample.any { it.code in 0x3040..0x30FF }
        val hasDevanagari = sample.any { it.code in 0x0900..0x097F }
        val hasTamil = sample.any { it.code in 0x0B80..0x0BFF }
        val hasArabic = sample.any { it.code in 0x0600..0x06FF }
        val hasCyrillic = sample.any { it.code in 0x0400..0x04FF }
        return when {
            hasKana -> "ja"
            hasHangul -> "ko"
            hasCjk -> "zh"
            hasDevanagari -> "hi"
            hasTamil -> "ta"
            hasArabic -> "ar"
            hasCyrillic -> "ru"
            targetCode != "en" -> "en"
            else -> "es"
        }
    }

    // -------------------------------------------------------------------------
    // BetterLyrics (TTML word-synced)
    // -------------------------------------------------------------------------

    private fun fetchBetterLyrics(title: String, artist: String, durationSec: Long): LyricsResult? {
        if (title.isBlank()) return null
        val q = buildString {
            append("?s=").append(enc(title))
            if (artist.isNotBlank()) append("&a=").append(enc(artist))
            if (durationSec > 0L) append("&d=").append(durationSec)
        }
        for (path in listOf("/getLyrics", "/qq/getLyrics")) {
            val raw = httpGet("$BETTER_BASE$path$q") ?: continue
            val ttml = runCatching { JSONObject(raw).optString("ttml") }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue
            val parsed = parseTtml(ttml)
            if (parsed.isNotEmpty()) {
                return LyricsResult(
                    lines = parsed,
                    source = "BetterLyrics",
                    isSynced = true,
                    isWordSynced = parsed.any { it.words.isNotEmpty() },
                    credit = "Lyrics via BetterLyrics",
                )
            }
        }
        return null
    }

    // -------------------------------------------------------------------------
    // LyricsPlus (Apple Music / Musixmatch mirrors)
    // -------------------------------------------------------------------------

    private fun fetchLyricsPlus(title: String, artist: String, durationSec: Long): LyricsResult? {
        if (title.isBlank()) return null
        val q = buildString {
            append("?title=").append(enc(title))
            if (artist.isNotBlank()) append("&artist=").append(enc(artist))
            if (durationSec > 0L) append("&duration=").append(durationSec)
        }
        for (mirror in LYRICS_PLUS_MIRRORS) {
            val raw = httpGet("$mirror$q") ?: continue
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            val type = obj.optString("type").lowercase(Locale.ROOT)
            val arr = obj.optJSONArray("lyrics") ?: continue
            val lines = parseLyricsPlusArray(arr, wordLevel = type.contains("word") || type.contains("syllable"))
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    lines = lines,
                    source = "LyricsPlus",
                    isSynced = lines.any { it.isSynced },
                    isWordSynced = lines.any { it.words.isNotEmpty() },
                    credit = "Lyrics via LyricsPlus",
                )
            }
        }
        return null
    }

    private fun parseLyricsPlusArray(arr: JSONArray, wordLevel: Boolean): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val timeMs = row.optLong("time", -1L)
            val durMs = row.optLong("duration", 3000L).coerceAtLeast(300L)
            val endMs = if (timeMs >= 0L) timeMs + durMs else -1L
            val rawText = row.optString("text").trim()
            val (align, cleanText) = extractDuetPrefix(rawText)
            val sylArr = row.optJSONArray("syllabus")
            val words = if (wordLevel && sylArr != null && sylArr.length() > 0) {
                parseSyllabusWords(sylArr)
            } else {
                emptyList()
            }
            val finalText = cleanText.ifBlank { words.joinToString(" ") { it.text } }
            if (finalText.isBlank()) continue
            val isBg = row.optBoolean("isBackground", false)
            out += LyricLine(
                timeMs = timeMs,
                endMs = endMs,
                text = finalText,
                words = words,
                background = isBg,
                alignment = align,
            )
        }
        return fillEndTimes(out)
    }

    private fun parseSyllabusWords(sylArr: JSONArray): List<LyricWord> {
        val words = mutableListOf<LyricWord>()
        val curSyls = mutableListOf<LyricSyllable>()
        val curText = StringBuilder()

        fun flush() {
            if (curSyls.isNotEmpty() && curText.isNotEmpty()) {
                words += LyricWord(
                    startMs = curSyls.first().startMs,
                    endMs = curSyls.last().endMs,
                    text = curText.toString(),
                    syllables = curSyls.toList(),
                )
            }
            curSyls.clear()
            curText.clear()
        }

        for (i in 0 until sylArr.length()) {
            val s = sylArr.optJSONObject(i) ?: continue
            val raw = s.optString("text")
            val tMs = s.optLong("time", 0L)
            val dMs = s.optLong("duration", 200L).coerceAtLeast(40L)
            val endsSpace = raw.endsWith(' ')
            val clean = raw.trim()
            if (clean.isNotEmpty()) {
                curSyls += LyricSyllable(tMs, tMs + dMs, clean)
                curText.append(clean)
            }
            if (endsSpace) flush()
        }
        flush()
        return words
    }

    // -------------------------------------------------------------------------
    // LRCLIB (Synced LRC + Search Fallback)
    // -------------------------------------------------------------------------

    private fun fetchLrcLib(title: String, artist: String, durationSec: Long): LyricsResult? {
        if (title.isBlank()) return null
        val q = buildString {
            append("?track_name=").append(enc(title))
            if (artist.isNotBlank()) append("&artist_name=").append(enc(artist))
            if (durationSec > 0L) append("&duration=").append(durationSec)
        }
        httpGet("$LRCLIB_BASE/get$q")?.let { raw ->
            parseLrcLibRecord(runCatching { JSONObject(raw) }.getOrNull())?.let { return it }
        }
        val searchQ = buildString {
            append("?track_name=").append(enc(title))
            if (artist.isNotBlank()) append("&artist_name=").append(enc(artist))
        }
        val arrRaw = httpGet("$LRCLIB_BASE/search$searchQ") ?: return null
        val arr = runCatching { JSONArray(arrRaw) }.getOrNull() ?: return null
        var best: JSONObject? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val hasSynced = !item.optString("syncedLyrics").isNullOrBlank()
            val hasPlain = !item.optString("plainLyrics").isNullOrBlank()
            if (!hasSynced && !hasPlain) continue
            val d = item.optDouble("duration", 0.0).toLong()
            val diff = if (durationSec > 0L && d > 0L) abs(d - durationSec) else 10L
            val penalty = if (hasSynced) 0L else 10_000L
            val score = diff + penalty
            if (score < bestScore) {
                bestScore = score
                best = item
            }
        }
        return parseLrcLibRecord(best)
    }

    private fun parseLrcLibRecord(obj: JSONObject?): LyricsResult? {
        if (obj == null) return null
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            val lines = parseLrcText(synced)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    lines = lines,
                    source = "LRCLIB",
                    isSynced = true,
                    isWordSynced = lines.any { it.words.isNotEmpty() },
                    credit = "Lyrics via LRCLIB",
                )
            }
        }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val lines = plain.lines().map { it.trim() }.filter { it.isNotBlank() }
            .map {
                val (align, txt) = extractDuetPrefix(it)
                LyricLine(-1L, -1L, txt, alignment = align)
            }
        return if (lines.isNotEmpty()) {
            LyricsResult(lines, "LRCLIB", isSynced = false, isWordSynced = false, credit = "Lyrics via LRCLIB")
        } else null
    }

    private fun parseLrcText(lrc: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (rawLine in lrc.lines()) {
            val stamps = LRC_LINE_STAMP.findAll(rawLine).toList()
            if (stamps.isEmpty()) continue
            val bodyRaw = LRC_LINE_STAMP.replace(rawLine, "").trim()
            if (bodyRaw.isBlank()) continue
            val (align, cleanedBody) = extractDuetPrefix(bodyRaw)
            val wordMatches = WORD_STAMP.findAll(cleanedBody).toList()
            val words = if (wordMatches.isNotEmpty()) {
                wordMatches.mapIndexedNotNull { idx, m ->
                    val wStart = stampToMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                    val wText = m.groupValues[4].trim()
                    if (wText.isBlank()) null
                    else {
                        val nextStart = wordMatches.getOrNull(idx + 1)?.let {
                            stampToMs(it.groupValues[1], it.groupValues[2], it.groupValues[3])
                        } ?: (wStart + 450L)
                        LyricWord(wStart, maxOf(nextStart, wStart + 80L), wText)
                    }
                }
            } else emptyList()
            val plainText = if (words.isNotEmpty()) words.joinToString(" ") { it.text } else cleanedBody
            for (s in stamps) {
                val tMs = stampToMs(s.groupValues[1], s.groupValues[2], s.groupValues[3])
                out += LyricLine(tMs, tMs + 4000L, plainText, words = words, alignment = align)
            }
        }
        return fillEndTimes(out.sortedBy { it.timeMs })
    }

    // -------------------------------------------------------------------------
    // YouTube Music ANDROID_MUSIC fallback
    // -------------------------------------------------------------------------

    private suspend fun fetchYouTubeMusic(videoId: String): LyricsResult? {
        val pair = YouTubeMusicApi.fetchYouTubeMusicLyrics(videoId) ?: return null
        val (rawLines, credit) = pair
        if (rawLines.isEmpty()) return null
        val synced = rawLines.any { it.startMs >= 0L }
        val lines = rawLines.map { row ->
            val (align, clean) = extractDuetPrefix(row.text)
            LyricLine(
                timeMs = row.startMs,
                endMs = row.endMs,
                text = clean,
                alignment = align,
            )
        }
        return LyricsResult(
            lines = if (synced) fillEndTimes(lines) else lines,
            source = "YouTube Music",
            isSynced = synced,
            isWordSynced = false,
            credit = credit ?: "Lyrics from YouTube Music",
        )
    }

    // -------------------------------------------------------------------------
    // TTML DOM Parser (adapted cleanly from BitChord's TtmlLyrics)
    // -------------------------------------------------------------------------

    private fun parseTtml(ttml: String): List<LyricLine> = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { isExpandEntityReferences = false }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(ttml)))
        val ps = doc.getElementsByTagName("p")
        val parsed = ArrayList<LyricLine>(ps.length)
        for (i in 0 until ps.length) {
            val p = ps.item(i) as? Element ?: continue
            val role = p.getAttribute("ttm:role")
            if (role == "x-translation" || role == "x-roman") continue
            val lineStart = parseTtmlTime(p.getAttribute("begin"))
            val lineEnd = parseTtmlTime(p.getAttribute("end"))
            val agent = p.getAttribute("ttm:agent")
            val alignment = if (agent.equals("v2", ignoreCase = true)) LyricAlignment.END else LyricAlignment.START

            val words = mutableListOf<LyricWord>()
            val syls = mutableListOf<LyricSyllable>()
            val wordText = StringBuilder()

            fun flushWord() {
                if (syls.isNotEmpty() && wordText.isNotEmpty()) {
                    words += LyricWord(syls.first().startMs, syls.last().endMs, wordText.toString(), syls.toList())
                }
                syls.clear()
                wordText.clear()
            }

            val children = p.childNodes
            val lineBuf = StringBuilder()
            for (c in 0 until children.length) {
                val n = children.item(c)
                if (n.nodeType == Node.TEXT_NODE) {
                    val txt = n.textContent.orEmpty()
                    if (txt.isBlank()) {
                        flushWord()
                        if (lineBuf.isNotEmpty() && !lineBuf.endsWith(' ')) lineBuf.append(' ')
                    } else {
                        val trimmed = txt.trim()
                        if (trimmed.isNotEmpty()) {
                            if (lineBuf.isNotEmpty() && !lineBuf.endsWith(' ')) lineBuf.append(' ')
                            lineBuf.append(trimmed)
                        }
                    }
                } else if (n is Element && n.tagName.endsWith("span")) {
                    val spanRole = n.getAttribute("ttm:role")
                    if (spanRole == "x-translation" || spanRole == "x-roman" || spanRole == "x-bg") continue
                    val spanText = n.textContent.orEmpty()
                    val clean = spanText.trim()
                    val sStart = parseTtmlTime(n.getAttribute("begin")).takeIf { it >= 0L } ?: lineStart
                    val sEnd = parseTtmlTime(n.getAttribute("end")).takeIf { it >= 0L } ?: (sStart + 250L)
                    if (clean.isNotEmpty() && sStart >= 0L) {
                        syls += LyricSyllable(sStart, maxOf(sEnd, sStart + 50L), clean)
                        wordText.append(clean)
                        lineBuf.append(clean)
                    }
                    if (spanText.endsWith(' ')) {
                        flushWord()
                        if (lineBuf.isNotEmpty() && !lineBuf.endsWith(' ')) lineBuf.append(' ')
                    }
                }
            }
            flushWord()
            val finalRaw = lineBuf.toString().trim().replace(Regex("""\s+"""), " ")
            val (_, cleanedText) = extractDuetPrefix(finalRaw)
            if (cleanedText.isBlank()) continue
            val tMs = if (lineStart >= 0L) lineStart else words.firstOrNull()?.startMs ?: continue
            val eMs = if (lineEnd > tMs) lineEnd else words.lastOrNull()?.endMs ?: (tMs + 3000L)
            parsed += LyricLine(
                timeMs = tMs,
                endMs = eMs,
                text = cleanedText,
                words = words,
                background = role == "x-bg",
                alignment = alignment,
            )
        }
        fillEndTimes(parsed.sortedBy { it.timeMs })
    }.getOrDefault(emptyList())

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun parseTtmlTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return -1L
        val s = raw.trim()
        if (s.endsWith("s") && !s.contains(':')) {
            return (s.dropLast(1).toDoubleOrNull()?.times(1000.0))?.toLong() ?: -1L
        }
        if (!s.contains(':')) {
            return (s.toDoubleOrNull()?.times(1000.0))?.toLong() ?: -1L
        }
        val parts = s.split(':')
        return when (parts.size) {
            2 -> {
                val m = parts[0].toLongOrNull() ?: return -1L
                val sec = parts[1].toDoubleOrNull() ?: return -1L
                m * 60_000L + (sec * 1000.0).toLong()
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return -1L
                val m = parts[1].toLongOrNull() ?: return -1L
                val sec = parts[2].toDoubleOrNull() ?: return -1L
                h * 3_600_000L + m * 60_000L + (sec * 1000.0).toLong()
            }
            else -> -1L
        }
    }

    private fun stampToMs(minStr: String, secStr: String, fracStr: String): Long {
        val m = minStr.toLongOrNull() ?: 0L
        val s = secStr.toLongOrNull() ?: 0L
        val ms = when (fracStr.length) {
            0 -> 0L
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            else -> fracStr.take(3).toLongOrNull() ?: 0L
        }
        return m * 60_000L + s * 1000L + ms
    }

    private fun fillEndTimes(lines: List<LyricLine>): List<LyricLine> = lines.mapIndexed { idx, line ->
        if (!line.isSynced) line
        else {
            val nextTime = lines.getOrNull(idx + 1)?.timeMs?.takeIf { it > line.timeMs }
            val safeEnd = when {
                line.endMs > line.timeMs && (nextTime == null || line.endMs <= nextTime + 250L) -> line.endMs
                nextTime != null -> maxOf(line.timeMs + 400L, nextTime)
                else -> line.timeMs + 5000L
            }
            line.copy(endMs = safeEnd)
        }
    }

    private fun extractDuetPrefix(text: String): Pair<LyricAlignment, String> {
        val m = DUET_PREFIX.find(text) ?: return LyricAlignment.START to text.trim()
        val voiceNum = m.groupValues[1].toIntOrNull() ?: 1
        val align = if (voiceNum >= 2) LyricAlignment.END else LyricAlignment.START
        return align to text.removeRange(m.range).trim()
    }

    private fun cleanTitle(raw: String): String = raw
        .replace(PIPE_TAIL, "")
        .replace(NOISE_PARENS, "")
        .replace(FEAT_TAIL, "")
        .trim()
        .ifBlank { raw.trim() }

    private fun cleanArtist(raw: String): String = raw
        .replace(TOPIC_SUFFIX, "")
        .substringBefore(",")
        .substringBefore("&")
        .trim()
        .ifBlank { raw.trim() }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Yuno/1.1.1 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()
}
