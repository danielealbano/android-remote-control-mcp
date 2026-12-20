package com.danielealbano.androidremotecontrolmcp.privacy

import javax.inject.Inject
import javax.inject.Singleton

/** [text] with its resolvable placeholders replaced, and the placeholder tokens that [refused] it. */
data class StrictSubstitution(
    val text: String,
    val refused: List<String>,
)

/**
 * Reverses pseudonymization on tool arguments: replaces every placeholder token resolvable in the
 * [PseudonymStore] with its original value, so an agent can act on `EMAIL#a1b2c` and the tool operates
 * on the real address. Unresolvable placeholder-shaped tokens (evicted, or merely coincidental) are
 * left untouched.
 */
@Singleton
class PlaceholderSubstitutor
    @Inject
    constructor(
        private val pseudonymStore: PseudonymStore,
    ) {
        fun substitute(text: String): String =
            PseudonymStore.PLACEHOLDER_PATTERN.replace(text) { match ->
                pseudonymStore.resolve(match.value) ?: match.value
            }

        /**
         * Like [substitute], for tools that write what they receive: a placeholder that does not resolve refuses the
         * text instead of being written as is. Refused are every `[REDACTED:<TOKEN>]`, every unresolved `[<TOKEN>_n]`,
         * and every unresolved `<TOKEN>#xxxxx` with no letter or digit right before or after it, so a lookalike inside
         * a word (`PAID#a1b2c`) is clear text. Resolved values are never scanned again.
         */
        fun substituteStrict(text: String): StrictSubstitution {
            val refused = mutableListOf<String>()
            val substituted =
                STRICT_PATTERN.replace(text) { match ->
                    val token = match.value
                    val resolved = if (token.startsWith(REDACTED_PREFIX)) null else pseudonymStore.resolve(token)
                    if (resolved == null && isRefused(text, match)) refused += token
                    resolved ?: token
                }
            return StrictSubstitution(substituted, refused)
        }

        private fun isRefused(
            text: String,
            match: MatchResult,
        ): Boolean {
            if (match.value.startsWith("[")) return true
            val start = match.range.first
            val end = match.range.last + 1
            val letterBefore = start > 0 && Character.isLetterOrDigit(text.codePointBefore(start))
            val letterAfter = end < text.length && Character.isLetterOrDigit(text.codePointAt(end))
            return !letterBefore && !letterAfter
        }

        private companion object {
            const val REDACTED_PREFIX = "[REDACTED:"

            val STRICT_PATTERN =
                Regex("${PseudonymStore.REDACTED_PATTERN.pattern}|${PseudonymStore.PLACEHOLDER_PATTERN.pattern}")
        }
    }
