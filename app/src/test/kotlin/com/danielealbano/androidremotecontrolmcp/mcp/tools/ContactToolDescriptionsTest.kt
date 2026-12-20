package com.danielealbano.androidremotecontrolmcp.mcp.tools

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ContactToolDescriptions")
class ContactToolDescriptionsTest {
    private val writes =
        mapOf(
            "create_contact" to ContactToolDescriptions.create(PREFIX),
            "update_contact" to ContactToolDescriptions.update(PREFIX),
            "delete_contact" to ContactToolDescriptions.delete(),
            "create_contact_group" to ContactToolDescriptions.createGroup(PREFIX),
            "rename_contact_group" to ContactToolDescriptions.renameGroup(),
            "delete_contact_group" to ContactToolDescriptions.deleteGroup(),
        )

    private fun assertSays(
        description: String,
        sentence: String,
    ) = assertTrue(description.contains(sentence), "Missing \"$sentence\" in: $description")

    @Test
    fun `required sentences`() {
        listOf("delete_contact", "delete_contact_group").forEach {
            assertSays(writes.getValue(it), "set it to true ONLY when the user has explicitly approved this deletion")
        }
        listOf("create_contact", "update_contact", "create_contact_group").forEach {
            assertSays(
                writes.getValue(it),
                "a unique value the agent makes up for each change (for example a UUID), reused only to retry the " +
                    "same call",
            )
        }
        writes.values.forEach {
            assertSays(it, "Values must be in clear text, or placeholders seen earlier in this session")
        }

        val update = writes.getValue("update_contact")
        assertSays(update, CONTACT_TARGET_PART_SENTENCE)
        assertSays(update, "remove_entry (entry_id, from ${PREFIX}get_contact)")
        assertSays(update, "set_starred, and joining or leaving the favorites group, star or unstar the whole contact")
        assertSays(
            writes.getValue("create_contact"),
            "Android may merge the new contact with an existing one, so contact_id can be an existing contact",
        )
        assertSays(ContactToolDescriptions.listGroups(), "member_count counts membership rows, not contacts")

        // The read tools take no values to write
        val reads =
            listOf(
                ContactToolDescriptions.listAccounts(),
                ContactToolDescriptions.search(),
                ContactToolDescriptions.get(PREFIX),
            )
        reads.forEach { assertFalse(it.contains(CONTACT_CLEAR_TEXT_SENTENCE), it) }
    }
}
