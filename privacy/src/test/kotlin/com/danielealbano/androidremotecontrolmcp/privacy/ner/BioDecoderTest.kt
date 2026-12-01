package com.danielealbano.androidremotecontrolmcp.privacy.ner

import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("BioDecoder")
class BioDecoderTest {
    private val decoder = BioDecoder()
    private val id2label = OrtPiiModelRunner.ID2LABEL
    private val labels = id2label.entries.associate { (id, label) -> label to id }

    private fun id(label: String): Int = requireNotNull(labels[label])

    private fun ranges(
        key: String,
        start: Int,
        end: Int,
    ) = listOf(SegmentRange(key, start, end, truncated = false))

    @Test
    fun `B and I merge into one span`() {
        val labelIds = intArrayOf(id("O"), id("B-CITY"), id("I-CITY"), id("O"))
        val offsets = listOf(null, 0..2, 3..7, null)

        val result = decoder.decode("abcdefgh", labelIds, offsets, id2label, ranges("k", 0, 8))

        assertEquals(1, result.getValue("k").size)
        assertEquals(PiiCategory.ADDRESSES, result.getValue("k")[0].category)
        assertEquals(0, result.getValue("k")[0].start)
        assertEquals(8, result.getValue("k")[0].end)
    }

    @Test
    fun `I after O starts a new span`() {
        val labelIds = intArrayOf(id("B-GIVENNAME"), id("O"), id("I-GIVENNAME"))
        val offsets = listOf(0..3, 4..4, 5..8)

        val result = decoder.decode("abcd efgh", labelIds, offsets, id2label, ranges("k", 0, 9))

        assertEquals(2, result.getValue("k").size)
    }

    @Test
    fun `special tokens skipped`() {
        val labelIds = intArrayOf(id("B-EMAIL"), id("I-EMAIL"))
        val offsets = listOf(null, null) // both treated as special (null offsets)

        val result = decoder.decode("a".repeat(10), labelIds, offsets, id2label, ranges("k", 0, 10))

        assertTrue(result.isEmpty())
    }

    @Test
    fun `unmapped label dropped`() {
        val labelIds = intArrayOf(id("B-DATE"), id("I-DATE"))
        val offsets = listOf(0..3, 4..7)

        val result = decoder.decode("abcdefgh", labelIds, offsets, id2label, ranges("k", 0, 8))

        assertTrue(result.isEmpty())
    }

    @Test
    fun `span crossing segment boundary clamped`() {
        val labelIds = intArrayOf(id("B-GIVENNAME"), id("I-GIVENNAME"))
        val offsets = listOf(0..3, 4..19) // window span [0, 20)

        // Value region only covers [5, 10).
        val result = decoder.decode("a".repeat(20), labelIds, offsets, id2label, ranges("k", 5, 10))

        val detection = result.getValue("k")[0]
        assertEquals(0, detection.start) // 5 - 5
        assertEquals(5, detection.end) // 10 - 5
    }

    @Test
    fun `givenname surname adjacency stays two detections`() {
        val labelIds = intArrayOf(id("B-GIVENNAME"), id("B-SURNAME"))
        val offsets = listOf(0..4, 6..11)

        val result = decoder.decode("Sarah Connor", labelIds, offsets, id2label, ranges("k", 0, 12))

        val detections = result.getValue("k")
        assertEquals(2, detections.size)
        assertTrue(detections[0].start != detections[1].start)
        detections.forEach { assertEquals(PiiCategory.NAMES, it.category) }
    }

    /** The text each detection of [text] covers, for one labelled token per `label to substring of text`. */
    private fun detected(
        text: String,
        vararg tokens: Pair<String, String>,
    ): List<String> {
        var from = 0
        val offsets =
            tokens.map { (_, token) ->
                val at = text.indexOf(token, from)
                require(at >= 0) { "token '$token' not in '$text'" }
                from = at + token.length
                at until at + token.length
            }
        val labelIds = tokens.map { (label, _) -> id(label) }.toIntArray()
        return decoder
            .decode(text, labelIds, offsets, id2label, ranges("k", 0, text.length))["k"]
            .orEmpty()
            .map { text.substring(it.start, it.end) }
    }

    @Test
    fun `spans drop the whitespace at their ends and grow to whole words`() {
        listOf(
            // The byte-level token carries the space before the word, and the word's last sub-word is unlabelled
            detected("Met Giulia at", "B-GIVENNAME" to " Giul") to listOf("Giulia"),
            detected("Met Giulia at", "B-GIVENNAME" to "ulia") to listOf("Giulia"),
            detected("Ann  x", "B-GIVENNAME" to "Ann  ") to listOf("Ann"),
            // Growth stops at the segment separator, the context prefix and punctuation
            detected("Gi\nulia", "B-GIVENNAME" to "Gi") to listOf("Gi"),
            detected("note: Giulia", "B-GIVENNAME" to "Giul") to listOf("Giulia"),
            detected("O'Brien", "B-SURNAME" to "Bri") to listOf("Brien"),
            detected("ann@mail.com", "B-GIVENNAME" to "an") to listOf("ann"),
            detected("Jean-Luc", "B-GIVENNAME" to "Lu") to listOf("Luc"),
            // Digits, combining marks (Hindi, Telugu, NFD Latin) and letters outside the BMP are word characters
            detected("tel 55512", "B-TELEPHONENUM" to "555") to listOf("55512"),
            detected("बाद शर्मा को", "B-SURNAME" to " शर") to listOf("शर्मा"),
            detected("రెడ్డి గారు", "B-SURNAME" to "రె") to listOf("రెడ్డి"),
            detected("Jose\u0301 x", "B-GIVENNAME" to "Jos") to listOf("Jose\u0301"),
            detected("\uD835\uDC00\uD835\uDC01 x", "B-GIVENNAME" to "\uD835\uDC00") to
                listOf("\uD835\uDC00\uD835\uDC01"),
            // A side grows through its edge's class only: a name glued to a number does not swallow it
            detected("Giulia4111111111111111", "B-GIVENNAME" to "Giul") to listOf("Giulia"),
            detected("4111111111111111Giulia", "B-GIVENNAME" to "ulia") to listOf("Giulia"),
            detected("ref 12345AB", "B-TELEPHONENUM" to "123") to listOf("12345"),
            // A span ending in a script without word spaces does not grow into the letters after it
            detected("张伟zhangwei@example.com", "B-GIVENNAME" to "张伟") to listOf("张伟"),
        ).forEach { (actual, expected) -> assertEquals(expected, actual) }
    }

    @Test
    fun `spans do not grow into the spans beside them`() {
        val names =
            detected(
                "Giulia Rossi Bianchi",
                "B-GIVENNAME" to "Giulia",
                "I-GIVENNAME" to " Ros",
                "B-SURNAME" to "si",
                "I-SURNAME" to " Bianchi",
            )

        assertEquals(listOf("Giulia Ros", "si Bianchi"), names)
    }

    @Test
    fun `whitespace-only spans are dropped`() {
        val result = decoder.decode("a  b", intArrayOf(id("B-CITY")), listOf(1..2), id2label, ranges("k", 0, 4))

        assertTrue(result.isEmpty())
    }

    @Test
    fun `spans in scripts without word spaces do not grow`() {
        val text = "我叫张伟住在北京"

        val result = decoder.decode(text, intArrayOf(id("B-GIVENNAME")), listOf(2..3), id2label, ranges("k", 0, 8))

        assertEquals(2 to 4, result.getValue("k").single().let { it.start to it.end })
    }
}
