package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.RawContacts
import com.danielealbano.androidremotecontrolmcp.data.model.ContactAccount
import com.danielealbano.androidremotecontrolmcp.data.repository.ContactsSettings
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val ACCOUNT_ID_HEX_LENGTH = 8
private const val HMAC_SHA256 = "HmacSHA256"

/** Google's account type. */
internal const val GOOGLE_ACCOUNT_TYPE = "com.google"

private const val SAMSUNG_TYPE = "com.osp.app.signin"
private val EXCHANGE_TYPES =
    setOf("com.android.exchange", "com.google.android.exchange", "com.google.android.gm.exchange")
private val CONTACTS_XML_ROOTS = setOf("ContactsAccountType", "ContactsSource")
private const val EDIT_SCHEMA = "EditSchema"

/** The `account_id` of [key]: the first 8 hex characters of HMAC-SHA256, keyed with [secret], over type NUL name. */
internal fun accountIdOf(
    secret: String,
    key: AccountKey,
): String {
    val mac = Mac.getInstance(HMAC_SHA256)
    mac.init(SecretKeySpec(Base64.getUrlDecoder().decode(secret), HMAC_SHA256))
    val digest = mac.doFinal("${key.type.orEmpty()}\u0000${key.name.orEmpty()}".toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }.take(ACCOUNT_ID_HEX_LENGTH)
}

/** An account an `account_id` names: its key and what the tools list for it. */
internal class ResolvedAccount(
    val key: AccountKey,
    val account: ContactAccount,
)

/**
 * The contacts accounts and their `account_id`s. Writability follows the stock Contacts app (`AccountTypeProvider`):
 * a non-local type is writable only with an authenticator and a contacts sync adapter, and then only Google, the three
 * Exchange types, Samsung without contacts XML and a type whose contacts XML has an `EditSchema` under its root. A type
 * with no authenticator is read-only, as no sync adapter would upload its changes. Local accounts are always writable.
 */
internal class ContactAccounts internal constructor(
    private val platform: ContactsPlatform,
    private val idOf: suspend (AccountKey) -> String,
) {
    constructor(
        platform: ContactsPlatform,
        settings: ContactsSettings,
    ) : this(platform, { key -> accountIdOf(settings.getOrCreateContactsAccountIdSecret(), key) })

    /**
     * Every account: the local one Android reports, the null/null one when it differs and holds contacts, the
     * `AccountManager` accounts with a contacts sync adapter, then every other account holding contacts.
     */
    suspend fun list(): List<ContactAccount> = describe(allKeys()).values.toList()

    /** The account [accountId] names: unknown is `NotFound`, an id matching several accounts is `Invalid`. */
    suspend fun resolve(accountId: String): ResolvedAccount {
        val matches = describe(allKeys()).filterValues { it.accountId == accountId }
        if (matches.size > 1) contactsFailure(ContactsError.Invalid("account_id", "matches more than one account"))
        val match =
            matches.entries.firstOrNull() ?: contactsFailure(ContactsError.NotFound(ContactsError.IdKind.ACCOUNT))
        return ResolvedAccount(match.key, match.value)
    }

    /** What the tools list for each of [keys], in their order. */
    suspend fun describe(keys: Collection<AccountKey>): Map<AccountKey, ContactAccount> {
        val local = platform.localAccount()
        val rule = WritabilityRule(platform)
        return keys.distinct().associateWith { key ->
            val isLocal = key == local || (key.type == null && key.name == null)
            ContactAccount(idOf(key), key.type, key.name, isLocal, isLocal || rule.isWritable(key))
        }
    }

    private suspend fun allKeys(): List<AccountKey> {
        val syncTypes = platform.contactsSyncAccountTypes()
        val rawContactKeys =
            platform
                .rows(
                    ContactsQuery.RawContacts,
                    listOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
                    "${RawContacts.DELETED}=0",
                ).map { it.accountKey() }
        val nullKey = AccountKey(null, null)
        return buildList {
            add(platform.localAccount())
            if (nullKey in rawContactKeys) add(nullKey)
            addAll(platform.accounts().filter { it.type in syncTypes })
            addAll(rawContactKeys)
        }.distinct()
    }
}

/** The writability rule for non-local accounts, reading each package's contacts XML once. */
private class WritabilityRule(
    private val platform: ContactsPlatform,
) {
    private var authenticators: Map<String, String>? = null
    private var syncTypes: Set<String>? = null
    private val contactsXmlByPackage = HashMap<String, ContactsXml?>()

    suspend fun isWritable(key: AccountKey): Boolean {
        val type = key.type
        val packageName = type?.let { authenticators()[it] }
        return type != null && packageName != null && type in syncTypes() && isWritableType(type, packageName)
    }

    private suspend fun isWritableType(
        type: String,
        packageName: String,
    ): Boolean {
        if (type == GOOGLE_ACCOUNT_TYPE || type in EXCHANGE_TYPES) return true
        val xml = contactsXml(packageName)
        return (type == SAMSUNG_TYPE && xml == null) ||
            (xml != null && xml.rootTag in CONTACTS_XML_ROOTS && EDIT_SCHEMA in xml.childTags)
    }

    /** The first contacts XML candidate found for [packageName]; one that does not parse counts as missing. */
    private suspend fun contactsXml(packageName: String): ContactsXml? =
        if (packageName in contactsXmlByPackage) {
            contactsXmlByPackage[packageName]
        } else {
            platform.contactsXmlCandidates(packageName).firstOrNull { it != null }.also {
                contactsXmlByPackage[packageName] = it
            }
        }

    private suspend fun authenticators(): Map<String, String> =
        authenticators ?: platform
            .authenticators()
            .reversed()
            .associate { it.type to it.packageName }
            .also { authenticators = it }

    private suspend fun syncTypes(): Set<String> =
        syncTypes
            ?: platform.contactsSyncAccountTypes().also { syncTypes = it }
}
