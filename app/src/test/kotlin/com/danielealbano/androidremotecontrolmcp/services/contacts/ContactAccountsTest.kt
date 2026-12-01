package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactAccount
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Base64

@DisplayName("ContactAccounts")
class ContactAccountsTest {
    private val platform = FakeContactsPlatform()
    private val google = AccountKey("com.google", "a@example.com")
    private val telegram = AccountKey("org.telegram.messenger", "123")
    private val nullKey = AccountKey(null, null)

    private val typeSlashName: suspend (AccountKey) -> String = { "${it.type}/${it.name}" }

    private fun accounts(idOf: suspend (AccountKey) -> String = typeSlashName) = ContactAccounts(platform, idOf)

    private fun rawContacts(vararg keys: AccountKey) =
        platform.on(ContactsQuery.RawContacts) {
            keys.map { row("account_type" to it.type, "account_name" to it.name) }
        }

    private fun secret(seed: Int): String =
        Base64
            .getUrlEncoder()
            .withoutPadding()
            .encodeToString(ByteArray(32) { (it + seed).toByte() })

    private fun keyOf(account: ContactAccount) = AccountKey(account.accountType, account.accountName)

    @Test
    fun `listing sources`() =
        runTest {
            val local = AccountKey("com.local.phone", "Phone")
            platform.local = local
            platform.syncTypes = setOf("com.google")
            platform.accountKeys = listOf(google, AccountKey("com.whatsapp", "WhatsApp"))
            rawContacts(nullKey, telegram, google, local)

            val listed = accounts().list()

            assertEquals(listOf(local, nullKey, google, telegram), listed.map(::keyOf))
            assertEquals(listOf(true, true, false, false), listed.map { it.local })
            assertEquals("deleted=0", platform.queries.single { it.target == ContactsQuery.RawContacts }.selection)

            // The null/null account Android reports is listed once, and only with contacts when it differs
            platform.local = nullKey
            rawContacts(telegram)
            assertEquals(listOf(nullKey, google, telegram), accounts().list().map(::keyOf))
        }

    @Test
    fun `writability rule`() =
        runTest {
            val types = listOf("com.google", "com.android.exchange", "com.osp.app.signin", "org.telegram.messenger")
            val edit = AccountKey("com.example.edit", "e")
            val alternateFirst = AccountKey("com.example.alternate", "a")
            val broken = AccountKey("com.example.broken", "b")
            val noSync = AccountKey("com.example.nosync", "n")
            val noAuthenticator = AccountKey("com.example.noauth", "x")
            val withEditSchema = ContactsXml("ContactsAccountType", listOf("EditSchema"))
            val telegramXml = ContactsXml("ContactsAccountType", listOf("ContactsDataKind"))
            val examples = listOf("com.example.edit", "com.example.alternate", "com.example.broken")
            platform.syncTypes = (types + examples + "com.example.noauth").toSet()
            platform.authenticatorList =
                (types + examples + "com.example.nosync").map { AccountAuthenticator(it, "$it.pkg") }
            platform.xmlByPackage =
                mapOf(
                    "org.telegram.messenger.pkg" to listOf(telegramXml),
                    "com.example.edit.pkg" to listOf(withEditSchema, ContactsXml("ContactsAccountType", emptyList())),
                    "com.example.alternate.pkg" to listOf(ContactsXml("ContactsSource", emptyList()), withEditSchema),
                    "com.example.broken.pkg" to listOf(null, ContactsXml("ContactsSource", listOf("EditSchema"))),
                    "com.example.nosync.pkg" to listOf(withEditSchema),
                )
            val keys = types.map { AccountKey(it, "n") } + listOf(edit, alternateFirst, broken, noSync, noAuthenticator)

            val writable = accounts().describe(keys + nullKey).mapValues { it.value.writable }

            assertEquals(
                listOf(true, true, true, false, true, false, true, false, false, true),
                (keys + nullKey).map { writable.getValue(it) },
            )

            // Samsung with a contacts XML follows the EditSchema rule
            platform.xmlByPackage =
                mapOf("com.osp.app.signin.pkg" to listOf(ContactsXml("ContactsAccountType", emptyList())))
            val samsung = AccountKey("com.osp.app.signin", "s")
            assertEquals(false, accounts().describe(listOf(samsung)).getValue(samsung).writable)

            // A part with a DATA_SET is read-only, even in a writable account
            platform.on(ContactsQuery.Contacts(7)) { listOf(row("_id" to 7L)) }
            platform.on(ContactsQuery.RawContactsEntity) {
                listOf(
                    row("_id" to 1L, "account_type" to "com.google", "account_name" to "n", "data_set" to "plus"),
                    row("_id" to 2L, "account_type" to "com.google", "account_name" to "n", "data_set" to null),
                )
            }
            val parts = ContactReader(platform, accounts()).read(7, includePhoto = false).parts
            assertEquals(listOf(false, true), parts.map { it.writable })
        }

    @Test
    fun `account id`() =
        runTest {
            val id = accountIdOf(secret(1), google)

            assertTrue(Regex("[0-9a-f]{8}").matches(id))
            assertEquals(id, accountIdOf(secret(1), google))
            assertNotEquals(id, accountIdOf(secret(2), google))

            platform.accountKeys = listOf(google, telegram)
            platform.syncTypes = setOf("com.google", "org.telegram.messenger")
            val resolved = accounts { accountIdOf(secret(1), it) }.resolve(id)
            assertEquals(google, resolved.key)
            assertEquals(id, resolved.account.accountId)

            val unknown = runCatching { accounts { accountIdOf(secret(1), it) }.resolve("00000000") }.exceptionOrNull()
            assertEquals(
                ContactsError.IdKind.ACCOUNT,
                assertInstanceOf(ContactsError.NotFound::class.java, unknown).kind,
            )
            val collision = runCatching { accounts { "same" }.resolve("same") }.exceptionOrNull()
            assertEquals("account_id", assertInstanceOf(ContactsError.Invalid::class.java, collision).path)
        }
}
