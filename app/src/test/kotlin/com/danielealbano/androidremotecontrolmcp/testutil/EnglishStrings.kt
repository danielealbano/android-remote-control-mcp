package com.danielealbano.androidremotecontrolmcp.testutil

import androidx.annotation.StringRes
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The English strings of the app as it shows them, read from `src/main/res/values/strings.xml`, to check text the
 * code builds from them against the English the app writes elsewhere (adb, logs, the AI agent).
 */
object EnglishStrings {
    private val root: Element by lazy {
        val file =
            listOf(File(STRINGS_XML), File("app", STRINGS_XML)).firstOrNull { it.isFile }
                ?: error("$STRINGS_XML not found from ${File(".").absolutePath}")
        DocumentBuilderFactory
            .newInstance()
            .apply {
                // The file is ours, but no test parser pulls in a DOCTYPE or external entities
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                isExpandEntityReferences = false
            }.newDocumentBuilder()
            .parse(file)
            .documentElement
    }

    private val texts: Map<String, String> by lazy {
        val strings = root.getElementsByTagName("string")
        (0 until strings.length).associate {
            val element = strings.item(it) as Element
            element.getAttribute("name") to unescape(element.textContent)
        }
    }

    private val plurals: Map<String, Map<String, String>> by lazy {
        val elements = root.getElementsByTagName("plurals")
        (0 until elements.length).associate { index ->
            val element = elements.item(index) as Element
            val items = element.getElementsByTagName("item")
            element.getAttribute("name") to
                (0 until items.length).associate {
                    val item = items.item(it) as Element
                    item.getAttribute("quantity") to unescape(item.textContent)
                }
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

    /** The English form of the plurals resource [name] for [quantity]: `one` for 1, `other` for any other. */
    fun plural(
        name: String,
        quantity: Int,
    ): String {
        val forms = plurals[name] ?: error("No plurals $name in $STRINGS_XML")
        return forms[if (quantity == 1) "one" else "other"] ?: error("No form for $quantity in $name")
    }

    /**
     * [uiText] in English, formatted as Android formats it, an argument that is itself a [UiText] first, a plurals
     * resource in its English form for the quantity.
     */
    fun format(uiText: UiText): String {
        val quantity = uiText.quantity
        val english =
            if (quantity == null) {
                text(nameOf(uiText.resId))
            } else {
                plural(
                    R.plurals::class.java.fields
                        .single { it.getInt(null) == uiText.resId }
                        .name,
                    quantity,
                )
            }
        val args = uiText.args.map { if (it is UiText) format(it) else it }
        return String.format(Locale.US, english, *args.toTypedArray())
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
