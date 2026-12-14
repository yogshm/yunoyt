package com.yuno

import com.google.android.gms.tasks.Task
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Lightweight on-device comment language detector + ML Kit translator (`TranslateLanguage.ENGLISH`).
 * Zero extra native dependencies; reuses Yuno's bundled `com.google.mlkit:translate:17.0.3` models.
 */
object CommentTranslator {

    private val urlRegex = Regex("https?://\\S+")
    private val mentionRegex = Regex("(^|\\s)@[\\w.\\-]+")
    private val wordSplitRegex = Regex("[^\\p{L}]+")

    private val englishStopwords = setOf(
        "the", "and", "that", "have", "for", "not", "with", "you", "this", "but", "his",
        "from", "they", "say", "her", "she", "will", "one", "all", "would", "there", "their",
        "what", "out", "about", "who", "get", "which", "when", "make", "can", "like", "just",
        "know", "take", "into", "your", "good", "some", "could", "them", "see", "other", "than",
        "then", "now", "look", "only", "come", "its", "over", "think", "also", "back", "after",
        "work", "first", "well", "way", "even", "new", "want", "because", "any", "these", "give",
        "most", "very", "bro", "video", "song", "best", "love", "awesome", "nice", "really",
    )

    private val latinHints: List<Pair<String, Set<String>>> = listOf(
        "es" to setOf("que", "para", "con", "por", "una", "como", "pero", "muy", "hola", "gracias", "bueno", "esta", "está", "qué", "cómo", "también", "hace", "esto", "más", "solo", "todo", "excelente", "genial"),
        "pt" to setOf("não", "você", "muito", "obrigado", "obrigada", "para", "com", "uma", "isso", "aqui", "bom", "mais", "também", "tudo", "lindo", "melhor", "vídeo", "música", "meu", "seu", "fazer"),
        "fr" to setOf("avec", "pour", "dans", "très", "merci", "c'est", "est", "les", "des", "une", "pas", "mais", "bien", "plus", "comme", "tout", "faire", "trop", "vrai", "magnifique", "chanson", "vidéo"),
        "de" to setOf("nicht", "und", "ich", "das", "ist", "sehr", "danke", "ein", "eine", "mit", "für", "auch", "wie", "aber", "noch", "schön", "gut", "wir", "mich", "über", "schon", "immer"),
        "it" to setOf("che", "non", "per", "sono", "molto", "grazie", "ciao", "una", "con", "più", "come", "anche", "tutto", "questo", "bellissimo", "bene", "bello", "sempre", "questo", "davvero"),
        "tr" to setOf("çok", "teşekkür", "teşekkürler", "bir", "güzel", "ben", "için", "harika", "video", "şarkı", "değil", "var", "yok", "ama", "gibi", "kadar", "böyle"),
        "id" to setOf("yang", "dan", "ini", "itu", "untuk", "dengan", "dari", "tidak", "banget", "bagus", "terima", "kasih", "keren", "sekali", "lagu", "mantap", "bisa", "sama"),
        "vi" to setOf("không", "của", "này", "cho", "một", "rất", "hay", "quá", "cảm", "bạn", "nhạc", "nghe", "thích", "được", "người"),
    )

    /**
     * Returns an ML Kit [TranslateLanguage] code when [text] is confidently non-English and
     * supported by ML Kit Translate 17.0.3, or `null` if English / too short / unsupported.
     */
    fun detectLanguageTag(text: String): String? {
        val cleaned = text
            .replace(urlRegex, " ")
            .replace(mentionRegex, " ")
            .trim()
        if (cleaned.length < 3) return null

        var kannada = 0
        var tamil = 0
        var telugu = 0
        var hindi = 0
        var bengali = 0
        var gujarati = 0
        var arabic = 0
        var urduChars = 0
        var cyrillic = 0
        var hangul = 0
        var kana = 0
        var cjk = 0
        var thai = 0
        var greek = 0
        var hebrew = 0
        var latin = 0
        var nonAsciiLatin = 0

        for (ch in cleaned) {
            val code = ch.code
            when {
                code in 0x0C80..0x0CFF -> kannada++
                code in 0x0B80..0x0BFF -> tamil++
                code in 0x0C00..0x0C7F -> telugu++
                code in 0x0900..0x097F -> hindi++
                code in 0x0980..0x09FF -> bengali++
                code in 0x0A80..0x0AFF -> gujarati++
                code in 0x0600..0x06FF -> {
                    arabic++
                    if (ch in "ٹڈڑںےھپچژگ") urduChars++
                }
                code in 0x0400..0x04FF -> cyrillic++
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF -> hangul++
                code in 0x3040..0x30FF -> kana++
                code in 0x4E00..0x9FFF -> cjk++
                code in 0x0E00..0x0E7F -> thai++
                code in 0x0370..0x03FF -> greek++
                code in 0x0590..0x05FF -> hebrew++
                ch.isLetter() && code < 0x0250 -> {
                    latin++
                    if (code > 0x007F) nonAsciiLatin++
                }
                ch.isLetter() && code in 0x1E00..0x1EFF -> {
                    latin++
                    nonAsciiLatin++
                }
            }
        }

        val scriptCounts = listOf(
            "kn" to kannada,
            "ta" to tamil,
            "te" to telugu,
            "hi" to hindi,
            "bn" to bengali,
            "gu" to gujarati,
            (if (urduChars > 0) "ur" else "ar") to arabic,
            "ru" to cyrillic,
            "ko" to hangul,
            "ja" to kana,
            "zh" to cjk,
            "th" to thai,
            "el" to greek,
            "he" to hebrew,
        )
        val topScript = scriptCounts.maxByOrNull { it.second }
        if (topScript != null && topScript.second >= 2) {
            return TranslateLanguage.fromLanguageTag(topScript.first)
        }

        if (latin >= 6) {
            if (cleaned.any { it in "ñ¿¡" }) return TranslateLanguage.fromLanguageTag("es")
            if (cleaned.any { it in "ğışİ" }) return TranslateLanguage.fromLanguageTag("tr")
            if (cleaned.any { it in "ăơưđĂƠƯĐ" }) return TranslateLanguage.fromLanguageTag("vi")
            if (cleaned.any { it in "ß" }) return TranslateLanguage.fromLanguageTag("de")
            if (cleaned.any { it in "ãõ" }) return TranslateLanguage.fromLanguageTag("pt")

            val words = cleaned.lowercase().split(wordSplitRegex).filter { it.length >= 2 }
            if (words.size >= 2) {
                val enHits = words.count { it in englishStopwords }
                var bestLang: String? = null
                var bestHits = 0
                for ((lang, hints) in latinHints) {
                    val hits = words.count { it in hints }
                    if (hits > bestHits) {
                        bestHits = hits
                        bestLang = lang
                    }
                }
                val threshold = if (nonAsciiLatin > 0) 1 else 2
                if (bestLang != null && bestHits >= threshold && bestHits > enHits) {
                    return TranslateLanguage.fromLanguageTag(bestLang)
                }
            }
        }
        return null
    }

    suspend fun translateToEnglish(text: String, sourceTag: String): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val sourceCode = TranslateLanguage.fromLanguageTag(sourceTag)
                    ?: return@withContext Result.failure(IllegalArgumentException("Unsupported language: $sourceTag"))
                if (sourceCode == TranslateLanguage.ENGLISH) {
                    return@withContext Result.success(text)
                }
                CaptionTranslator.prepare(sourceCode, TranslateLanguage.ENGLISH)
                val translator = Translation.getClient(
                    TranslatorOptions.Builder()
                        .setSourceLanguage(sourceCode)
                        .setTargetLanguage(TranslateLanguage.ENGLISH)
                        .build(),
                )
                try {
                    val output = translator.translate(text).awaitTask().trim()
                    Result.success(output.ifBlank { text })
                } finally {
                    translator.close()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
