package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val CLEAR_TEXT_RULE = "unknown placeholder, the value must be in clear text"

/**
 * The arguments of a tool that writes what it receives, with every string at any depth substituted: resolvable
 * placeholders become their values, clear text passes unchanged.
 */
internal object StrictArguments {
    /**
     * [arguments] substituted. With [refuseUnresolved] (Privacy Mode on) each string goes through
     * [PlaceholderSubstitutor.substituteStrict] and an unresolved placeholder throws InvalidParams naming its paths,
     * never a value. Without it (Privacy Mode off) each string goes through [PlaceholderSubstitutor.substitute], as in
     * every other tool, and an unresolved placeholder stays as given.
     */
    fun substitute(
        arguments: JsonObject,
        substitutor: PlaceholderSubstitutor,
        refuseUnresolved: Boolean,
    ): JsonObject {
        val refusedPaths = mutableListOf<String>()
        val substituted =
            walk(arguments, "") { path, text ->
                if (refuseUnresolved) {
                    val result = substitutor.substituteStrict(text)
                    if (result.refused.isNotEmpty()) refusedPaths += path
                    result.text
                } else {
                    substitutor.substitute(text)
                }
            } as JsonObject
        if (refusedPaths.isNotEmpty()) {
            throw McpToolException.InvalidParams("${refusedPaths.joinToString(", ")}: $CLEAR_TEXT_RULE")
        }
        return substituted
    }

    private fun walk(
        element: JsonElement,
        path: String,
        substituteText: (path: String, text: String) -> String,
    ): JsonElement =
        when (element) {
            is JsonObject -> {
                JsonObject(
                    element.mapValues { (key, value) ->
                        walk(value, if (path.isEmpty()) key else "$path.$key", substituteText)
                    },
                )
            }

            is JsonArray -> {
                JsonArray(element.mapIndexed { index, value -> walk(value, "$path[$index]", substituteText) })
            }

            is JsonPrimitive -> {
                if (element.isString) JsonPrimitive(substituteText(path, element.content)) else element
            }
        }
}
