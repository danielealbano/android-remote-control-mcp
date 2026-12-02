package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val CLEAR_TEXT_RULE = "unknown placeholder, the value must be in clear text"

/**
 * The arguments of a tool that writes what it receives, with [PlaceholderSubstitutor.substituteStrict] applied to every
 * string at any depth: resolvable placeholders become their values, clear text passes unchanged.
 */
internal object StrictArguments {
    /** [arguments] substituted; an unresolved placeholder throws InvalidParams naming its paths, never a value. */
    fun substitute(
        arguments: JsonObject,
        substitutor: PlaceholderSubstitutor,
    ): JsonObject {
        val refusedPaths = mutableListOf<String>()
        val substituted = walk(arguments, "", substitutor, refusedPaths) as JsonObject
        if (refusedPaths.isNotEmpty()) {
            throw McpToolException.InvalidParams("${refusedPaths.joinToString(", ")}: $CLEAR_TEXT_RULE")
        }
        return substituted
    }

    private fun walk(
        element: JsonElement,
        path: String,
        substitutor: PlaceholderSubstitutor,
        refusedPaths: MutableList<String>,
    ): JsonElement =
        when (element) {
            is JsonObject -> {
                JsonObject(
                    element.mapValues { (key, value) ->
                        walk(value, if (path.isEmpty()) key else "$path.$key", substitutor, refusedPaths)
                    },
                )
            }

            is JsonArray -> {
                JsonArray(
                    element.mapIndexed { index, value -> walk(value, "$path[$index]", substitutor, refusedPaths) },
                )
            }

            is JsonPrimitive -> {
                if (element.isString) {
                    val result = substitutor.substituteStrict(element.content)
                    if (result.refused.isNotEmpty()) refusedPaths += path
                    JsonPrimitive(result.text)
                } else {
                    element
                }
            }
        }
}
