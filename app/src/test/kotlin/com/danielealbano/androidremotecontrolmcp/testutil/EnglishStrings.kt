package com.danielealbano.androidremotecontrolmcp.testutil

import androidx.annotation.StringRes
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.ui.components.UiText
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The English strings of the app as it shows them, read from `src/main/res/values/strings.xml`, to check text the
 * code builds from them against the English the app writes elsewhere (adb, logs, the AI agent).
 */
object EnglishStrings {
    private val texts: Map<String, String> by lazy {
        val file =
            listOf(File(STRINGS_XML), File("app", STRINGS_XML)).firstOrNull { it.isFile }
                ?: error("$STRINGS_XML not found from ${File(".").absolutePath}")
        val root =
            DocumentBuilderFactory
                .newInstance()
                .apply {
                    // The file is ours, but no test parser pulls in a DOCTYPE or external entities
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                    isExpandEntityReferences = false
                }.newDocumentBuilder()
                .parse(file)
                .documentElement
        val strings = root.getElementsByTagName("string")
        (0 until strings.length).associate {
            val element = strings.item(it) as Element
            element.getAttribute("name") to unescape(element.textContent)
        }
    }

    /** The English text of the string resource [name]. */
    fun text(name: String): String = texts[name] ?: error("No string $name in $STRINGS_XML")

    /** The name of the string resource [resId]. */
    fun nameOf(
        @StringRes resId: Int,
    ): String =
        R.string::class.java.fields
            .single { it.getInt(null) == resId }
            .name

    /** [uiText] in English, formatted as Android formats it. */
    fun format(uiText: UiText): String {
        val english = text(nameOf(uiText.resId))
        return String.format(Locale.US, english, *uiText.args.toTypedArray())
    }

    /** [raw], a string resource as written, as Android shows it. */
    internal fun unescapeForTest(raw: String): String = unescape(raw)

    // Android's escapes in string resources: \' \" \n \t \uXXXX \\
    private fun unescape(raw: String): String =
        Regex("""\\(u[0-9a-fA-F]{4}|.)""").replace(raw) { match ->
            val escaped = match.groupValues[1]
            when {
                escaped == "n" -> {
                    "\n"
                }

                escaped == "t" -> {
                    "\t"
                }

                escaped.length == UNICODE_ESCAPE_LENGTH -> {
                    escaped
                        .drop(1)
                        .toInt(HEX)
                        .toChar()
                        .toString()
                }

                else -> {
                    escaped
                }
            }
        }

    private const val UNICODE_ESCAPE_LENGTH = 5
    private const val HEX = 16
    private const val STRINGS_XML = "src/main/res/values/strings.xml"
}
