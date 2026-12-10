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
    fun `every full translation of the main strings has its gms strings too`() {
        val main = localeDirs(SourceSet.MAIN).map { it.name }.toSet() - OVERRIDE_ONLY_LANGUAGES
        val gms = localeDirs(SourceSet.GMS).map { it.name }.toSet() - OVERRIDE_ONLY_LANGUAGES

        assertEquals(main, gms)
    }

    @Test
    fun `a language that only overrides main strings overrides the gms ones too where gms has its own`() {
        val gmsSource = TranslationChecks.parse(File(resDir(SourceSet.GMS), "values/strings.xml")).keys
        val missing =
            localeDirs(SourceSet.MAIN).filter { it.name in OVERRIDE_ONLY_LANGUAGES }.flatMap { dir ->
                val overridden = TranslationChecks.parse(File(dir, "strings.xml")).keys intersect gmsSource
                val gmsFile = File(resDir(SourceSet.GMS), "${dir.name}/strings.xml")
                val gmsOverridden = if (gmsFile.isFile) TranslationChecks.parse(gmsFile).keys else emptySet()
                // The gms build would show the main text of the parent language, not its own
                (overridden - gmsOverridden).map { "${dir.name}: $it" }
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
        /** Languages that only override the words that differ from their parent language. */
        val OVERRIDE_ONLY_LANGUAGES = setOf("values-fr-rCA", "values-zh-rHK")
    }
}
