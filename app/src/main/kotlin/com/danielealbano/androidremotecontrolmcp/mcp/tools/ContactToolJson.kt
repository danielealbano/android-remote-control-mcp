package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ContactAccount
import com.danielealbano.androidremotecontrolmcp.data.model.ContactDetail
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntry
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroup
import com.danielealbano.androidremotecontrolmcp.data.model.ContactPart
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchPage
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// The fields a search result shows of a phone and an e-mail address
private val SEARCH_PHONE_FIELDS = setOf("number", "normalized", "type")
private val SEARCH_EMAIL_FIELDS = setOf("address", "type")

/**
 * The JSON of the contacts read tools, with Privacy Mode applied per the R7 table: every structured value of one
 * result in ONE `fields` batch and every free text in ONE `texts` batch (see [ContactPrivacyBatch]). With Privacy Mode
 * off (`privacyEnabled` false) every value is returned as read.
 */
internal object ContactToolJson {
    suspend fun accounts(
        accounts: List<ContactAccount>,
        gate: PrivacyToolGate,
        privacyEnabled: Boolean,
    ): JsonObject {
        val batch = ContactPrivacyBatch(privacyEnabled)
        val names = accounts.map { batch.accountName(it.accountName) }
        batch.resolve(gate)
        return buildJsonObject {
            putJsonArray("accounts") {
                accounts.forEachIndexed { index, account ->
                    addJsonObject {
                        put("account_id", account.accountId)
                        put("account_type", account.accountType)
                        put("account_name", names[index]())
                        put("local", account.local)
                        put("writable", account.writable)
                    }
                }
            }
        }
    }

    suspend fun searchPage(
        page: ContactSearchPage,
        gate: PrivacyToolGate,
        privacyEnabled: Boolean,
    ): JsonObject {
        val batch = ContactPrivacyBatch(privacyEnabled)
        val rows =
            page.contacts.map { row ->
                val name = batch.displayName(row.displayName, row.displayNameSource)
                val phones = row.phones.map { entryJson(it, batch, SEARCH_PHONE_FIELDS) }
                val emails = row.emails.map { entryJson(it, batch, SEARCH_EMAIL_FIELDS) }
                val json: () -> JsonObject = {
                    buildJsonObject {
                        put("contact_id", row.contactId)
                        put("display_name", name())
                        put("starred", row.starred)
                        putJsonArray("phones") { phones.forEach { add(it()) } }
                        putJsonArray("emails") { emails.forEach { add(it()) } }
                    }
                }
                json
            }
        batch.resolve(gate)
        return buildJsonObject {
            putJsonArray("contacts") { rows.forEach { add(it()) } }
            put("total", page.total)
            put("offset", page.offset)
            put("has_more", page.hasMore)
        }
    }

    /** `get_contact`'s JSON without the `photo` field, which the tool adds. */
    suspend fun contact(
        detail: ContactDetail,
        gate: PrivacyToolGate,
        privacyEnabled: Boolean,
    ): JsonObject {
        val batch = ContactPrivacyBatch(privacyEnabled)
        val name = batch.displayName(detail.displayName, detail.displayNameSource)
        val parts = detail.parts.map { partJson(it, batch) }
        batch.resolve(gate)
        return buildJsonObject {
            put("contact_id", detail.contactId)
            put("display_name", name())
            put("starred", detail.starred)
            putJsonArray("parts") { parts.forEach { add(it()) } }
        }
    }

    suspend fun groups(
        groups: List<ContactGroup>,
        gate: PrivacyToolGate,
        privacyEnabled: Boolean,
    ): JsonObject {
        val batch = ContactPrivacyBatch(privacyEnabled)
        val titles = groups.map { batch.groupTitle(it.title) }
        batch.resolve(gate)
        return buildJsonObject {
            putJsonArray("groups") {
                groups.forEachIndexed { index, group ->
                    addJsonObject {
                        put("group_id", group.groupId)
                        put("account_id", group.accountId)
                        put("title", titles[index]())
                        put("system", group.system)
                        put("member_count", group.memberCount)
                    }
                }
            }
        }
    }

    /** A part: its name and note as objects (null when it has none), the other kinds as arrays, then its groups. */
    private fun partJson(
        part: ContactPart,
        batch: ContactPrivacyBatch,
    ): () -> JsonObject {
        val byKind = part.entries.groupBy { it.kind }
        val kinds =
            ContactEntryKind.entries.map { kind -> kind to byKind[kind].orEmpty().map { entryJson(it, batch) } }
        val groups = part.groups.map { it.groupId to batch.groupTitle(it.title) }
        return {
            buildJsonObject {
                put("raw_contact_id", part.rawContactId)
                put("account_id", part.accountId)
                put("writable", part.writable)
                kinds.forEach { (kind, entries) ->
                    if (kind.single) {
                        put(kind.key, entries.firstOrNull()?.invoke() ?: JsonNull)
                    } else {
                        putJsonArray(kind.key) { entries.forEach { add(it()) } }
                    }
                }
                putJsonArray("groups") {
                    groups.forEach { (groupId, title) ->
                        addJsonObject {
                            put("group_id", groupId)
                            put("title", title())
                        }
                    }
                }
            }
        }
    }

    /** An entry: its `entry_id` (not for a name, nor in search results, where [only] limits them), then its fields. */
    private fun entryJson(
        entry: ContactEntry,
        batch: ContactPrivacyBatch,
        only: Set<String>? = null,
    ): () -> JsonObject {
        val privacy = ENTRY_PRIVACY[entry.kind].orEmpty()
        val values =
            entry.fields
                .filterKeys { only == null || it in only }
                .mapValues { (name, value) -> batch.register(value, privacy[name]) }
        val withId = only == null && entry.kind != ContactEntryKind.NAME
        return {
            buildJsonObject {
                if (withId) put("entry_id", entry.entryId)
                values.forEach { (name, value) -> put(name, value()) }
            }
        }
    }
}
