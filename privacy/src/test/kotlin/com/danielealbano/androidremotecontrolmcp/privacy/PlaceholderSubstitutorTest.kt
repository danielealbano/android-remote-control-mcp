package com.danielealbano.androidremotecontrolmcp.privacy

import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("PlaceholderSubstitutor")
class PlaceholderSubstitutorTest {
    private val store = PseudonymStore()
    private val substitutor = PlaceholderSubstitutor(store)

    @Test
    fun `substitutes known placeholders both formats`() {
        val hashed = store.placeholderFor("john@example.com", PiiCategory.EMAILS, PlaceholderFormat.HASHED)
        val numbered = store.placeholderFor("Jane Doe", PiiCategory.NAMES, PlaceholderFormat.NUMBERED)

        assertEquals("john@example.com", substitutor.substitute(hashed))
        assertEquals("email Jane Doe now", substitutor.substitute("email $numbered now"))
    }

    @Test
    fun `leaves unknown or unmatched text untouched`() {
        assertEquals("just plain text", substitutor.substitute("just plain text"))
        // Placeholder-shaped but never issued -> left as-is.
        assertEquals("EMAIL#zzzzz stays", substitutor.substitute("EMAIL#zzzzz stays"))
    }

    @Test
    fun `substituteStrict replaces resolvable placeholders`() {
        val hashed = store.placeholderFor("john@example.com", PiiCategory.EMAILS, PlaceholderFormat.HASHED)
        val numbered = store.placeholderFor("Jane Doe", PiiCategory.NAMES, PlaceholderFormat.NUMBERED)
        // A value shaped like a placeholder that never resolves: it is not scanned again once it replaced its token
        val lookalike = store.placeholderFor("[NAME_9]", PiiCategory.NAMES, PlaceholderFormat.HASHED)

        assertEquals(
            StrictSubstitution("mail john@example.com to Jane Doe", emptyList()),
            substitutor.substituteStrict("mail $hashed to $numbered"),
        )
        // Unbounded on the right, still resolved as substitute does
        assertEquals(StrictSubstitution("john@example.com1", emptyList()), substitutor.substituteStrict("${hashed}1"))
        assertEquals(StrictSubstitution("is [NAME_9]", emptyList()), substitutor.substituteStrict("is $lookalike"))
    }

    @Test
    fun `substituteStrict refuses unresolved tokens`() {
        assertEquals(listOf("[NAME_1]"), substitutor.substituteStrict("[NAME_1]").refused)
        assertEquals(listOf("[REDACTED:PHONE]"), substitutor.substituteStrict("[REDACTED:PHONE]").refused)
        assertEquals(
            StrictSubstitution("call [REDACTED:PHONE] now", listOf("[REDACTED:PHONE]")),
            substitutor.substituteStrict("call [REDACTED:PHONE] now"),
        )
        assertEquals(listOf("ID#a1b2c"), substitutor.substituteStrict("id: ID#a1b2c.").refused)
        assertEquals(StrictSubstitution("PAID#a1b2c", emptyList()), substitutor.substituteStrict("PAID#a1b2c"))
        assertEquals(
            StrictSubstitution("just clear text", emptyList()),
            substitutor.substituteStrict("just clear text"),
        )
    }
}
