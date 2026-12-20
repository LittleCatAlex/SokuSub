package com.sokusub.app.translation

/**
 * Pure heuristic detecting whether an ASR segment appears syntactically incomplete
 * (especially Japanese SOV clauses ending in particles/conjunctions or short fragments),
 * so the translation pipeline can briefly wait and merge the rest of the sentence.
 */
object ClauseBoundaryHeuristic {

    private val TERMINAL_PUNCTUATION = setOf('。', '！', '？', '!', '?', '.')

    // Ordered longest-first for clear intent
    private val CONTINUATION_SUFFIXES = listOf(
        "けれども", "けれど", "だから", "なので", "だけど", "ながら",
        "として", "について", "ってば",
        "けど", "から", "ので", "のに", "たり", "って", "とか", "なんか",
        "なら", "でも", "そして", "また",
        "、", ",", "ー", "っ",
        "て", "で", "が", "は", "を", "に", "へ", "と", "も", "の", "し", "ば"
    )

    private val COMPLETE_ENDINGS = listOf(
        "ありがとうございます", "ありがとうございました", "ありがとう",
        "お願いします", "よろしくお願いします", "よろしくね", "よろしく",
        "お疲れ様でした", "お疲れ様", "お疲れ",
        "ませんでした", "ましょう", "ません", "ました", "ます",
        "でしたね", "でしたよ", "でした", "ですね", "ですよ", "です",
        "じゃなかった", "なかった", "くない", "ない", "たい",
        "ください", "だよ", "だね", "かな", "かも", "ね", "よ",
        "笑", "草"
    )

    private val ENGLISH_CONTINUATION_WORDS = setOf(
        "and", "but", "or", "so", "because", "that", "which",
        "to", "of", "in", "for", "with", "if", "when", "while"
    )

    fun shouldWaitForContinuation(text: String, maxMergedChars: Int = 34): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length >= maxMergedChars) return false

        val lastChar = trimmed.last()
        if (lastChar in TERMINAL_PUNCTUATION) return false

        // Explicit dangling Japanese/Chinese continuation particle, conjunction, or comma
        if (CONTINUATION_SUFFIXES.any { trimmed.endsWith(it) }) return true

        // English trailing conjunction / preposition
        val lastWord = trimmed.substringAfterLast(' ').lowercase()
        if (lastWord != trimmed.lowercase() && lastWord in ENGLISH_CONTINUATION_WORDS) return true

        // Clear Japanese sentence-final polite/casual endings can flush immediately
        if (COMPLETE_ENDINGS.any { trimmed.endsWith(it) }) return false

        // Very short fragments without terminal markers are frequently incomplete mid-clause cuts
        return trimmed.length < 6
    }

    fun joinFragments(first: String, second: String): String {
        val a = first.trim()
        val b = second.trim()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        return if (isCjkOrKana(a.last()) || isCjkOrKana(b.first())) {
            a + b
        } else {
            "$a $b"
        }
    }

    private fun isCjkOrKana(ch: Char): Boolean {
        val code = ch.code
        return code in 0x3000..0x30FF || // CJK symbols, Hiragana, Katakana
            code in 0x4E00..0x9FFF ||    // CJK Unified Ideographs
            code in 0xFF00..0xFFEF       // Fullwidth forms
    }
}
