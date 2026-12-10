package com.danielealbano.androidremotecontrolmcp

import com.danielealbano.androidremotecontrolmcp.testutil.TranslationChecks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Guards that every translation of the app loads correctly, reading the string files of every language at once
 * with [TranslationChecks]: what the checks catch is proven by `TranslationChecksTest`.
 */
@DisplayName("Translations")
class TranslationsTest {
    @Test
    fun `every translation covers its source, keeps its specifiers and escapes apostrophes and quotes`() {
        val problems =
            SourceSet.entries.flatMap { sourceSet ->
                val source = TranslationChecks.parse(File(resDir(sourceSet), "values/strings.xml"))
                localeDirs(sourceSet).flatMap { dir ->
                    TranslationChecks.problems(
                        source = source,
                        language = "${sourceSet.name.lowercase()}/${dir.name}",
                        translation = TranslationChecks.parse(File(dir, "strings.xml")),
                        overrideOnly = dir.name in OVERRIDE_ONLY_LANGUAGES,
                    )
                }
            }

        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `the app ships exactly the agreed languages, in both source sets`() {
        val main = localeDirs(SourceSet.MAIN).map { it.name }.toSet()
        val gms = localeDirs(SourceSet.GMS).map { it.name }.toSet()

        assertEquals(SHIPPED_LANGUAGES + OVERRIDE_ONLY_LANGUAGES, main)
        // A language that only overrides some strings has a gms file only when it overrides gms strings
        assertEquals(SHIPPED_LANGUAGES, gms - OVERRIDE_ONLY_LANGUAGES)
    }

    @Test
    fun `every full translation of the main strings has its gms strings too`() {
        val main = localeDirs(SourceSet.MAIN).map { it.name }.toSet()
        val gms = localeDirs(SourceSet.GMS).map { it.name }.toSet()

        assertEquals(emptySet<String>(), TranslationChecks.languagesMissingGms(main, gms, OVERRIDE_ONLY_LANGUAGES))
    }

    @Test
    fun `a language that only overrides main strings overrides the gms ones too where gms has its own`() {
        val gmsSource = TranslationChecks.parse(File(resDir(SourceSet.GMS), "values/strings.xml"))
        val missing =
            localeDirs(SourceSet.MAIN).filter { it.name in OVERRIDE_ONLY_LANGUAGES }.flatMap { dir ->
                val gmsFile = File(resDir(SourceSet.GMS), "${dir.name}/strings.xml")
                val gmsOverride = if (gmsFile.isFile) TranslationChecks.parse(gmsFile) else emptyMap()
                val mainOverride = TranslationChecks.parse(File(dir, "strings.xml"))
                TranslationChecks.gmsOverridesMissing(mainOverride, gmsSource, gmsOverride).map { "${dir.name}: $it" }
            }

        assertEquals(emptyList<String>(), missing)
    }

    /** A source set of the app with its own string resources. */
    private enum class SourceSet(
        val resDir: String,
    ) {
        MAIN("src/main/res"),
        GMS("src/gms/res"),
    }

    private fun localeDirs(sourceSet: SourceSet): List<File> =
        resDir(sourceSet)
            .listFiles { dir -> dir.isDirectory && dir.name.startsWith("values-") && File(dir, "strings.xml").isFile }
            .orEmpty()
            .sortedBy { it.name }

    private fun resDir(sourceSet: SourceSet): File =
        listOf(File(sourceSet.resDir), File("app", sourceSet.resDir)).firstOrNull { it.isDirectory }
            ?: fail("${sourceSet.resDir} not found from ${File(".").absolutePath}")

    private companion object {
        /**
         * The languages the app is fully translated into: other variants fall back to these through Android's own
         * fallback, string by string.
         */
        val SHIPPED_LANGUAGES =
            setOf(
                "values-it",
                "values-fr",
                "values-de",
                "values-es",
                "values-b+es+419",
                "values-pt",
                "values-pt-rBR",
                "values-zh-rCN",
                "values-zh-rTW",
                "values-ko",
                "values-ru",
                "values-ja",
                "values-hi",
                "values-ta",
                "values-ms",
                "values-bn",
                "values-mr",
                "values-te",
            )

        /**
         * Languages that only override the strings whose words differ from their parent language, which gives them
         * the rest: Canadian French over French, Hong Kong Chinese over Traditional Chinese of Taiwan.
         */
        val OVERRIDE_ONLY_LANGUAGES = setOf("values-fr-rCA", "values-zh-rHK")
    }
}
