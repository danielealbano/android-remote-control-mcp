package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Reads the contacts tools' arguments without ever putting a value in an error: every error is InvalidParams
 * `<path>: <rule>`. A present key holding JSON null is the wrong type, numbers must be JSON integers (not strings or
 * fractions) and booleans JSON booleans.
 */
internal class ContactArgumentReader(
    private val values: JsonObject,
    private val prefix: String = "",
) {
    /** The path of [name] in this object, for errors. */
    fun pathOf(name: String): String = if (prefix.isEmpty()) name else "$prefix.$name"

    fun requireString(name: String): String = optionalString(name) ?: invalid(pathOf(name), "required")

    fun optionalString(name: String): String? =
        element(name)?.let { value ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalid(pathOf(name), "expected a string")
        }

    /** An id: a JSON integer greater than 0. */
    fun requireId(name: String): Long = idOf(element(name) ?: invalid(pathOf(name), "required"), pathOf(name))

    fun optionalInt(
        name: String,
        default: Int,
    ): Int =
        element(name)?.let { value ->
            integerOf(value)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
                ?: invalid(pathOf(name), "expected an integer")
        } ?: default

    fun optionalBoolean(name: String): Boolean? =
        element(name)?.let { value ->
            (value as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
                ?: invalid(pathOf(name), "expected a boolean")
        }

    /** The array [name], empty when absent. */
    fun optionalArray(name: String): List<JsonElement> =
        element(name)?.let { value -> value as? JsonArray ?: invalid(pathOf(name), "expected an array") }.orEmpty()

    /** The object [name] as a reader of its own, null when absent. */
    fun optionalObject(name: String): ContactArgumentReader? = element(name)?.let { objectAt(it, pathOf(name)) }

    /** The ids of the array [name], each a JSON integer greater than 0. */
    fun optionalIds(name: String): List<Long> =
        optionalArray(name).mapIndexed { index, value ->
            idOf(value, "${pathOf(name)}[$index]")
        }

    /** The objects of the array [name], each as a reader of its own. */
    fun optionalObjects(name: String): List<ContactArgumentReader> =
        optionalArray(name).mapIndexed { index, value -> objectAt(value, "${pathOf(name)}[$index]") }

    /** The present value of [name]; a JSON null is refused as the wrong type. */
    private fun element(name: String): JsonElement? =
        values[name]?.also {
            if (it is JsonNull) invalid(pathOf(name), "must not be null")
        }

    companion object {
        /** Refuses the call: [path] and [rule] only, never a value. */
        fun invalid(
            path: String,
            rule: String,
        ): Nothing = throw McpToolException.InvalidParams("$path: $rule")

        fun objectAt(
            value: JsonElement,
            path: String,
        ): ContactArgumentReader =
            ContactArgumentReader(
                value as? JsonObject ?: invalid(path, "expected an object"),
                path,
            )

        private fun idOf(
            value: JsonElement,
            path: String,
        ): Long = integerOf(value)?.takeIf { it > 0 } ?: invalid(path, "expected an integer greater than 0")

        /** A JSON integer within the Long range; null for strings, fractions, exponents and anything else. */
        private fun integerOf(value: JsonElement): Long? =
            (value as? JsonPrimitive)
                ?.takeUnless { it.isString || value is JsonNull }
                ?.content
                ?.takeIf { content -> content.all { it.isDigit() || it == '-' } }
                ?.toLongOrNull()
    }
}
