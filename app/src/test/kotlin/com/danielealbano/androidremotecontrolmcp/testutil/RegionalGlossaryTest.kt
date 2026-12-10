package com.danielealbano.androidremotecontrolmcp.testutil

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** Proves what [RegionalGlossary] reads and catches. */
@DisplayName("RegionalGlossary")
class RegionalGlossaryTest {
    private val glossary =
        listOf(
            "source,target,developer_comments",
            "tap (verb),\"toucher, touchez\",\"instead of appuyer/appuyez; \"\"Touchez X\"\", without \"\"sur\"\"\"",
            "email,courriel,instead of e-mail",
            "Event Channel,Canal,a term with no replaced word",
        ).joinToString("\n", postfix = "\n")

    @Test
    fun `a quoted field keeps its commas and doubled quotes`() {
        val rows = RegionalGlossary.rows(glossary)

        assertEquals(4, rows.size)
        assertEquals(
            listOf("tap (verb)", "toucher, touchez", "instead of appuyer/appuyez; \"Touchez X\", without \"sur\""),
            rows[1],
        )
    }

    @Test
    fun `a quoted field keeps its line breaks, and a file may end without one`() {
        assertEquals(listOf(listOf("a", "b\nc"), listOf("d", "")), RegionalGlossary.rows("a,\"b\nc\"\r\nd,"))
    }

    @Test
    fun `the replaced words are those of every instead of comment`() {
        assertEquals(listOf("appuyer", "appuyez", "e-mail"), RegionalGlossary.replacedWords(glossary))
    }

    @Test
    fun `a replaced word is caught in a parent string or an override, whatever its case`() {
        val parent =
            TranslationChecks.parse(
                """
                <resources>
                    <string name="open">Appuyez pour ouvrir</string>
                    <string name="close">Fermer</string>
                    <plurals name="mails">
                        <item quantity="one">%1${'$'}d e-mail</item>
                        <item quantity="other">%1${'$'}d e-mails</item>
                    </plurals>
                </resources>
                """.trimIndent(),
            )
        val override =
            TranslationChecks.parse("""<resources><string name="open">Touchez pour ouvrir</string></resources>""")
        val words = listOf("appuyez", "e-mail")

        assertEquals(listOf("open: appuyez", "mails: e-mail"), RegionalGlossary.wordsLeft(parent, emptyMap(), words))
        assertEquals(listOf("mails: e-mail"), RegionalGlossary.wordsLeft(parent, override, words))
    }
}
