package com.danielealbano.androidremotecontrolmcp.testutil

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** Proves what [TranslationChecks] catches, on an Italian translation of a small English source. */
@DisplayName("TranslationChecks")
class TranslationChecksTest {
    private val source =
        TranslationChecks.parse(
            """
            <resources>
                <string name="app_name" translatable="false">Android Remote Control MCP</string>
                <string name="server_start">Start</string>
                <string name="storage_remove">Remove \"%1${'$'}s\"?</string>
                <string name="download_progress">Downloading model… %1${'$'}d%%</string>
                <plurals name="pending">
                    <item quantity="one">%1${'$'}d request waiting</item>
                    <item quantity="other">%1${'$'}d requests waiting</item>
                </plurals>
            </resources>
            """.trimIndent(),
        )

    private val italian =
        mapOf(
            "server_start" to "<string name=\"server_start\">Avvia</string>",
            "storage_remove" to "<string name=\"storage_remove\">Rimuovere \\\"%1${'$'}s\\\"?</string>",
            "download_progress" to "<string name=\"download_progress\">Download del modello… %1${'$'}d%%</string>",
            "pending" to
                """
                <plurals name="pending">
                    <item quantity="one">%1${'$'}d richiesta in attesa</item>
                    <item quantity="many">%1${'$'}d di richieste in attesa</item>
                    <item quantity="other">%1${'$'}d richieste in attesa</item>
                </plurals>
                """.trimIndent(),
        )

    private fun problemsOf(
        entries: Map<String, String> = italian,
        overrideOnly: Boolean = false,
    ) = TranslationChecks.problems(
        source,
        "it",
        TranslationChecks.parse("<resources>${entries.values.joinToString("\n")}</resources>"),
        overrideOnly,
    )

    private fun assertOneProblem(
        expected: String,
        problems: List<String>,
    ) {
        assertEquals(1, problems.size, "$problems")
        assertTrue(expected in problems.single(), "'$expected' not in ${problems.single()}")
    }

    @Test
    fun `a complete and correct translation has no problems`() {
        assertEquals(emptyList<String>(), problemsOf())
    }

    @Test
    fun `a missing string is caught, unless the language only overrides some`() {
        assertOneProblem("it: server_start is missing", problemsOf(italian - "server_start"))
        assertEquals(emptyList<String>(), problemsOf(italian - "server_start", overrideOnly = true))
    }

    @Test
    fun `a string the source does not have, or does not translate, is caught`() {
        assertOneProblem(
            "it: extra is not a translatable string",
            problemsOf(italian + ("extra" to "<string name=\"extra\">Altro</string>")),
        )
        assertOneProblem(
            "it: app_name is not a translatable string",
            problemsOf(italian + ("app_name" to "<string name=\"app_name\">Controllo remoto</string>")),
        )
    }

    @Test
    fun `a changed, dropped or added specifier is caught`() {
        val changed = "<string name=\"storage_remove\">Rimuovere \\\"%1${'$'}d\\\"?</string>"
        val dropped = "<string name=\"download_progress\">Download del modello… %1${'$'}d</string>"
        val added = "<string name=\"server_start\">Avvia %s</string>"
        val stray = "<string name=\"server_start\">Avvia al 100% </string>"

        assertOneProblem("it: storage_remove has the specifiers", problemsOf(italian + ("storage_remove" to changed)))
        assertOneProblem(
            "it: download_progress has the specifiers",
            problemsOf(italian + ("download_progress" to dropped)),
        )
        assertOneProblem("it: server_start has the specifiers", problemsOf(italian + ("server_start" to added)))
        assertOneProblem("it: server_start has the specifiers", problemsOf(italian + ("server_start" to stray)))
    }

    @Test
    fun `a plural without its other form, or with a form without the number, is caught`() {
        val noOther = "<plurals name=\"pending\"><item quantity=\"one\">%1${'$'}d richiesta</item></plurals>"
        val noNumber =
            "<plurals name=\"pending\"><item quantity=\"one\">una richiesta</item>" +
                "<item quantity=\"other\">%1${'$'}d richieste</item></plurals>"

        assertOneProblem("it: pending has no 'other' form", problemsOf(italian + ("pending" to noOther)))
        assertOneProblem("it: pending[one] has the specifiers", problemsOf(italian + ("pending" to noNumber)))
    }

    @Test
    fun `a string where the source has a plural, or the reverse, is caught`() {
        assertOneProblem(
            "it: pending is a string where the source has a plural",
            problemsOf(italian + ("pending" to "<string name=\"pending\">%1${'$'}d richieste</string>")),
        )
    }

    @Test
    fun `a plural where the source has a string is caught`() {
        val plural =
            "<plurals name=\"server_start\"><item quantity=\"one\">Avvia</item>" +
                "<item quantity=\"other\">Avvia</item></plurals>"

        assertOneProblem(
            "it: server_start is a plural where the source has a string",
            problemsOf(italian + ("server_start" to plural)),
        )
    }

    @Test
    fun `a full translation without its gms strings is caught, a language that only overrides some is not`() {
        assertEquals(
            setOf("values-it"),
            TranslationChecks.languagesMissingGms(
                mainLanguages = setOf("values-it", "values-fr", "values-fr-rCA"),
                gmsLanguages = setOf("values-fr"),
                overrideOnly = setOf("values-fr-rCA"),
            ),
        )
    }

    @Test
    fun `a main override of a string gms has its own text of needs a gms override`() {
        val gmsSource = TranslationChecks.parse("<resources><string name=\"server_start\">Start</string></resources>")
        val mainOverride =
            TranslationChecks.parse(
                "<resources><string name=\"server_start\">Lancia</string>" +
                    "<string name=\"storage_remove\">Togli</string></resources>",
            )

        assertEquals(setOf("server_start"), TranslationChecks.gmsOverridesMissing(mainOverride, gmsSource, emptyMap()))
        assertEquals(
            emptySet<String>(),
            TranslationChecks.gmsOverridesMissing(
                mainOverride,
                gmsSource,
                gmsOverride = mapOf("server_start" to mainOverride.getValue("server_start")),
            ),
        )
    }

    @Test
    fun `a file with a DOCTYPE is refused`() {
        val withDoctype =
            "<!DOCTYPE resources [<!ENTITY e \"x\">]>" +
                "<resources><string name=\"a\">&e;</string></resources>"

        assertThrows(Exception::class.java) { TranslationChecks.parse(withDoctype) }
    }

    @Test
    fun `an apostrophe or a double quote without a backslash is caught, an escaped one is not`() {
        val escaped = "<string name=\"server_start\">Avvia l\\'app</string>"
        val bare = "<string name=\"server_start\">Avvia l'app</string>"
        val afterEscapedBackslash = "<string name=\"server_start\">Avvia \\\\'app</string>"
        val bareQuote = "<string name=\"storage_remove\">Rimuovere \"%1${'$'}s\"?</string>"
        val quoteAfterEscapedBackslash = "<string name=\"storage_remove\">Rimuovere \\\\\"%1${'$'}s\\\"?</string>"

        assertEquals(emptyList<String>(), problemsOf(italian + ("server_start" to escaped)))
        assertOneProblem("an apostrophe without a backslash", problemsOf(italian + ("server_start" to bare)))
        assertOneProblem(
            "an apostrophe without a backslash",
            problemsOf(italian + ("server_start" to afterEscapedBackslash)),
        )
        assertOneProblem("a double quote without a backslash", problemsOf(italian + ("storage_remove" to bareQuote)))
        assertOneProblem(
            "a double quote without a backslash",
            problemsOf(italian + ("storage_remove" to quoteAfterEscapedBackslash)),
        )
    }
}
