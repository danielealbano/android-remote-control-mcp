package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroupRef
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ContactReader")
class ContactReaderTest {
    private val platform = FakeContactsPlatform()
    private val reader = ContactReader(platform, ContactAccounts(platform) { "${it.type}/${it.name}" })

    private fun data(
        id: Long,
        mimeType: String,
        vararg values: Pair<String, Any?>,
    ) = row(
        "_id" to 1L,
        "account_type" to null,
        "account_name" to null,
        "data_id" to id,
        "mimetype" to mimeType,
        *values,
    )

    private fun contact(id: Long = 7L) {
        platform.on(ContactsQuery.Contacts(id)) {
            listOf(row("_id" to id, "display_name" to "Ann Lee", "display_name_source" to 40L, "starred" to 1L))
        }
    }

    @Test
    fun `entry kinds`() =
        runTest {
            contact()
            platform.on(ContactsQuery.RawContactsEntity) {
                listOf(
                    data(2, "vnd.android.cursor.item/name", "data1" to "Ann Lee", "data2" to "Ann", "data3" to "Lee"),
                    data(1, "vnd.android.cursor.item/name", "data1" to "Older", "data2" to "Old"),
                    data(3, "vnd.android.cursor.item/nickname", "data1" to "Annie"),
                    data(4, "vnd.android.cursor.item/phone_v2", "data1" to "555", "data2" to "2", "data4" to "+1555"),
                    data(5, "vnd.android.cursor.item/phone_v2", "data1" to "556", "data2" to "0", "data3" to "boat"),
                    data(6, "vnd.android.cursor.item/email_v2", "data1" to "a@example.com", "data2" to "99"),
                    data(7, "vnd.android.cursor.item/postal-address_v2", "data1" to "1 Main St", "data7" to "Town"),
                    data(8, "vnd.android.cursor.item/organization", "data1" to "Acme", "data4" to "CEO"),
                    data(9, "vnd.android.cursor.item/contact_event", "data1" to "--05-17", "data2" to "3"),
                    data(10, "vnd.android.cursor.item/website", "data1" to "https://example.com", "data2" to "2"),
                    data(11, "vnd.android.cursor.item/im", "data1" to "ann", "data5" to "-1", "data6" to "Signal"),
                    data(12, "vnd.android.cursor.item/im", "data1" to "ann2", "data5" to "3"),
                    data(13, "vnd.android.cursor.item/im", "data1" to "ann3", "data5" to "42"),
                    data(14, "vnd.android.cursor.item/im", "data1" to "ann4"),
                    data(15, "vnd.android.cursor.item/relation", "data1" to "Bo", "data2" to "14"),
                    data(16, "vnd.android.cursor.item/note", "data1" to "second note"),
                    data(15_000, "vnd.android.cursor.item/note", "data1" to "later note"),
                    data(17, "vnd.android.cursor.item/sip_address", "data1" to "sip:ann@example.com"),
                    data(18, "vnd.android.cursor.item/group_membership", "data1" to "5"),
                )
            }
            platform.on(ContactsQuery.Groups) { listOf(row("_id" to 5L, "title" to "Friends")).whereIn("_id", it) }

            val detail = reader.read(7, includePhoto = false)
            val part = detail.parts.single()
            val byKind = part.entries.groupBy { it.kind }

            assertEquals("Ann Lee", detail.displayName)
            assertEquals(true, detail.starred)
            assertEquals(listOf(1L), byKind.getValue(ContactEntryKind.NAME).map { it.entryId })
            assertEquals("Older", byKind.getValue(ContactEntryKind.NAME).single().fields["display"])
            assertEquals(listOf(16L), byKind.getValue(ContactEntryKind.NOTE).map { it.entryId })
            assertEquals("Annie", byKind.getValue(ContactEntryKind.NICKNAME).single().fields["name"])
            assertEquals(
                listOf(mapOf("normalized" to "+1555", "number" to "555", "type" to "mobile", "label" to null)),
                byKind.getValue(ContactEntryKind.PHONE).take(1).map { it.fields },
            )
            val customPhone = byKind.getValue(ContactEntryKind.PHONE)[1].fields
            assertEquals("custom" to "boat", customPhone["type"] to customPhone["label"])
            assertEquals("type_99", byKind.getValue(ContactEntryKind.EMAIL).single().fields["type"])
            assertEquals("Town", byKind.getValue(ContactEntryKind.ADDRESS).single().fields["city"])
            assertEquals("1 Main St", byKind.getValue(ContactEntryKind.ADDRESS).single().fields["formatted"])
            assertEquals("CEO", byKind.getValue(ContactEntryKind.ORGANIZATION).single().fields["title"])
            assertEquals("birthday", byKind.getValue(ContactEntryKind.EVENT).single().fields["type"])
            assertEquals("blog", byKind.getValue(ContactEntryKind.WEBSITE).single().fields["type"])
            assertEquals(
                listOf("Signal", "skype", "protocol_42", null),
                byKind.getValue(ContactEntryKind.IM).map { it.fields["protocol"] },
            )
            assertEquals("spouse", byKind.getValue(ContactEntryKind.RELATION).single().fields["type"])
            // One name and one note (the lowest ids) plus every other entry; the SIP row is skipped
            assertEquals(15, part.entries.size)
            assertEquals(listOf(ContactGroupRef(5, "Friends")), part.groups)
            assertEquals("null/null", part.accountId)
        }

    @Test
    fun `photo and not found`() =
        runTest {
            contact()
            val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 2)

            platform.photo = jpeg
            assertEquals("image/jpeg", reader.read(7, includePhoto = true).photo?.mimeType)
            platform.photo = png
            assertEquals("image/png", reader.read(7, includePhoto = true).photo?.mimeType)
            platform.photo = "GIF89a".toByteArray()
            assertNull(reader.read(7, includePhoto = true).photo)
            platform.photo = null
            assertNull(reader.read(7, includePhoto = true).photo)
            assertEquals(4, platform.photoRequests.size)
            platform.photo = jpeg
            assertNull(reader.read(7, includePhoto = false).photo)
            assertEquals(4, platform.photoRequests.size)

            val missing = runCatching { reader.read(8, includePhoto = false) }.exceptionOrNull()
            val notFound = assertInstanceOf(ContactsError.NotFound::class.java, missing)
            assertEquals(ContactsError.IdKind.CONTACT, notFound.kind)
        }
}
