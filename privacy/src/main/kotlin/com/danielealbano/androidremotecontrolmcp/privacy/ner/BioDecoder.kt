package com.danielealbano.androidremotecontrolmcp.privacy.ner

import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PiiDetection
import com.danielealbano.androidremotecontrolmcp.privacy.tokenizer.isCombiningMark

/**
 * Decodes per-token BIO label predictions for one packed window into per-segment [PiiDetection]s.
 * Special tokens (null offset) are skipped; consecutive `B-`/`I-` tokens of the same entity are merged
 * (with standard `I-`-after-`O` repair); entities are mapped to [PiiCategory] (unmapped labels dropped);
 * each span drops the whitespace at its ends (a byte-level token carries the space before its word) and,
 * on a side that stops inside a word, grows to the whole word through characters of its edge's class
 * (letters or digits), never past the spans beside it, as the model can leave a word's last sub-word
 * token unlabelled; each
 * window-coordinate span is then intersected with the segments' value ranges and clamped/rebased to
 * segment-relative offsets, emitting [PiiDetection.Source.MODEL].
 */
class BioDecoder {
    private data class Span(
        val category: PiiCategory,
        val start: Int,
        val end: Int,
    )

    /** Decodes [labelIds] of the window [text], whose tokens cover [offsets] of it. */
    fun decode(
        text: String,
        labelIds: IntArray,
        offsets: List<IntRange?>,
        id2label: Map<Int, String>,
        segmentRanges: List<SegmentRange>,
    ): Map<String, List<PiiDetection>> {
        val merged = mergeSpans(labelIds, offsets, id2label)
        val spans = ArrayList<Span>(merged.size)
        merged.forEachIndexed { index, span ->
            // Growth stops at the spans beside: no overlap, so every span keeps its own characters and category
            val leftLimit = spans.lastOrNull()?.end ?: 0
            val rightLimit = merged.getOrNull(index + 1)?.start ?: text.length
            span.toWords(text, leftLimit, rightLimit)?.let { spans += it }
        }
        val result = HashMap<String, MutableList<PiiDetection>>()
        for (span in spans) {
            for (range in segmentRanges) {
                val start = maxOf(span.start, range.valueStart)
                val end = minOf(span.end, range.valueEnd)
                if (start < end) {
                    result.getOrPut(range.key) { mutableListOf() } +=
                        PiiDetection(
                            span.category,
                            start - range.valueStart,
                            end - range.valueStart,
                            PiiDetection.Source.MODEL,
                        )
                }
            }
        }
        return result
    }

    private fun mergeSpans(
        labelIds: IntArray,
        offsets: List<IntRange?>,
        id2label: Map<Int, String>,
    ): List<Span> {
        val spans = mutableListOf<Span>()
        var category: PiiCategory? = null
        var start = -1
        var end = -1

        fun flush() {
            val current = category
            if (current != null) spans += Span(current, start, end)
            category = null
        }

        for (index in labelIds.indices) {
            val offset = offsets.getOrNull(index) ?: continue // special token: keep the current span open
            val label = id2label[labelIds[index]] ?: OUTSIDE
            val entity = label.substringAfter('-')
            val entityCategory = if (label == OUTSIDE) null else ENTITY_TO_CATEGORY[entity]
            if (entityCategory == null) {
                // OUTSIDE label or an ignored entity type closes any open span.
                flush()
            } else {
                val prefix = label.substringBefore('-')
                val tokenStart = offset.first
                val tokenEnd = offset.last + 1
                if (prefix == BEGIN || category != entityCategory) {
                    flush()
                    category = entityCategory
                    start = tokenStart
                    end = tokenEnd
                } else {
                    end = tokenEnd
                }
            }
        }
        flush()
        return spans
    }

    /**
     * This span without the whitespace at its ends, and grown to the whole word on a side whose edge is inside a word,
     * through characters of that edge's [WordClass] (a name glued to a number stays apart from it, so a deterministic
     * detection of the number does not swallow the name), within [leftLimit] and [rightLimit]; null when only
     * whitespace is left.
     */
    private fun Span.toWords(
        text: String,
        leftLimit: Int,
        rightLimit: Int,
    ): Span? {
        var wordStart = start
        var wordEnd = end
        while (wordStart < wordEnd && text[wordStart].isWhitespace()) wordStart++
        while (wordEnd > wordStart && text[wordEnd - 1].isWhitespace()) wordEnd--
        if (wordStart == wordEnd) return null
        wordClassOf(text.codePointAt(wordStart))?.let { wordStart = wordStartBefore(text, wordStart, leftLimit, it) }
        wordClassOf(text.codePointBefore(wordEnd))?.let { wordEnd = wordEndAfter(text, wordEnd, rightLimit, it) }
        return copy(start = wordStart, end = wordEnd)
    }

    private fun wordStartBefore(
        text: String,
        from: Int,
        limit: Int,
        wordClass: WordClass,
    ): Int {
        var index = from
        while (index > limit) {
            val previous = text.codePointBefore(index)
            if (wordClassOf(previous) != wordClass || index - Character.charCount(previous) < limit) break
            index -= Character.charCount(previous)
        }
        return index
    }

    private fun wordEndAfter(
        text: String,
        from: Int,
        limit: Int,
        wordClass: WordClass,
    ): Int {
        var index = from
        while (index < limit) {
            val next = text.codePointAt(index)
            if (wordClassOf(next) != wordClass || index + Character.charCount(next) > limit) break
            index += Character.charCount(next)
        }
        return index
    }

    /** What a span grows through: the letters of a word, with its marks and joiners, or the digits of a number. */
    private enum class WordClass { LETTER, DIGIT }

    /**
     * The [WordClass] of [cp], or null when it is not part of a word or is of a script that does not separate words
     * with spaces, where growing would swallow whole sentences.
     */
    private fun wordClassOf(cp: Int): WordClass? =
        when {
            Character.UnicodeScript.of(cp) in UNSPACED_SCRIPTS -> null
            Character.isDigit(cp) -> WordClass.DIGIT
            Character.isLetter(cp) || isCombiningMark(cp) || cp in JOINERS -> WordClass.LETTER
            else -> null
        }

    companion object {
        private const val OUTSIDE = "O"
        private const val BEGIN = "B"

        // Zero width non-joiner and joiner, inside words of several Indic scripts
        private val JOINERS = setOf(0x200C, 0x200D)

        private val UNSPACED_SCRIPTS =
            setOf(
                Character.UnicodeScript.HAN,
                Character.UnicodeScript.HIRAGANA,
                Character.UnicodeScript.KATAKANA,
                Character.UnicodeScript.THAI,
                Character.UnicodeScript.LAO,
                Character.UnicodeScript.KHMER,
                Character.UnicodeScript.MYANMAR,
            )

        /**
         * Model entity name → protected [PiiCategory].
         * Unlisted entities (DATE/TIME/AGE/GENDER/SEX/TITLE) are ignored.
         */
        val ENTITY_TO_CATEGORY: Map<String, PiiCategory> =
            mapOf(
                "GIVENNAME" to PiiCategory.NAMES,
                "SURNAME" to PiiCategory.NAMES,
                "EMAIL" to PiiCategory.EMAILS,
                "TELEPHONENUM" to PiiCategory.PHONE_NUMBERS,
                "CREDITCARDNUMBER" to PiiCategory.CARDS_AND_IBAN,
                "STREET" to PiiCategory.ADDRESSES,
                "CITY" to PiiCategory.ADDRESSES,
                "ZIPCODE" to PiiCategory.ADDRESSES,
                "BUILDINGNUM" to PiiCategory.ADDRESSES,
                "SOCIALNUM" to PiiCategory.NATIONAL_IDS,
                "TAXNUM" to PiiCategory.NATIONAL_IDS,
                "PASSPORTNUM" to PiiCategory.NATIONAL_IDS,
                "DRIVERLICENSENUM" to PiiCategory.NATIONAL_IDS,
                "IDCARDNUM" to PiiCategory.NATIONAL_IDS,
            )
    }
}
