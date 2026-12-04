package com.danielealbano.androidremotecontrolmcp.data.model

/** A contacts account as the contacts tools list it: [accountId] is the only way tools name it. */
data class ContactAccount(
    val accountId: String,
    val accountType: String?,
    val accountName: String?,
    val local: Boolean,
    val writable: Boolean,
)

/**
 * The kinds of entries a contact part holds and that the tools read and write. [key] is their JSON name; name and
 * note are [single] (one object per part), the others arrays.
 */
enum class ContactEntryKind(
    val key: String,
    val single: Boolean = false,
) {
    NAME("name", single = true),
    NICKNAME("nicknames"),
    PHONE("phones"),
    EMAIL("emails"),
    ADDRESS("addresses"),
    ORGANIZATION("organizations"),
    EVENT("events"),
    WEBSITE("websites"),
    IM("ims"),
    RELATION("relations"),
    NOTE("note", single = true),
}

/** One entry of a part: its data row id and its fields by JSON name (`type` holds the type name). */
data class ContactEntry(
    val kind: ContactEntryKind,
    val entryId: Long,
    val fields: Map<String, String?>,
)

/** A group the part is a member of. */
data class ContactGroupRef(
    val groupId: Long,
    val title: String?,
)

/** One raw contact of a contact: an account's part of it. */
data class ContactPart(
    val rawContactId: Long,
    val accountId: String,
    val writable: Boolean,
    val entries: List<ContactEntry>,
    val groups: List<ContactGroupRef>,
)

/** A contact photo's bytes and their MIME type (`image/jpeg` or `image/png`). */
class ContactPhoto(
    val bytes: ByteArray,
    val mimeType: String,
)

/** A contact with all its parts; [photo] is null when it was not asked for or there is none. */
data class ContactDetail(
    val contactId: Long,
    val displayName: String?,
    val displayNameSource: Int,
    val starred: Boolean,
    val parts: List<ContactPart>,
    val photo: ContactPhoto?,
)

/** One search result: its phones and e-mail addresses are [ContactEntryKind.PHONE] and [ContactEntryKind.EMAIL]. */
data class ContactSearchRow(
    val contactId: Long,
    val displayName: String?,
    val displayNameSource: Int,
    val starred: Boolean,
    val phones: List<ContactEntry>,
    val emails: List<ContactEntry>,
)

/** A page of search results out of [total] matches. */
data class ContactSearchPage(
    val contacts: List<ContactSearchRow>,
    val total: Int,
    val offset: Int,
    val hasMore: Boolean,
)

/** The contact a phone number belongs to, with its display name and `Contacts.DISPLAY_NAME_SOURCE`. */
data class ContactMatch(
    val contactId: Long,
    val displayName: String?,
    val displayNameSource: Int,
)

/** An entry to write: its validated fields by JSON name (`type` holds a type name). */
data class NewEntry(
    val kind: ContactEntryKind,
    val fields: Map<String, String>,
)

/** A contact to create in [accountId]; [starred] is null when not given. */
data class NewContact(
    val accountId: String,
    val entries: List<NewEntry>,
    val starred: Boolean?,
    val groupIds: List<Long>,
)

/** A created contact: an id is null when it could not be read back after the change. */
data class CreatedContact(
    val contactId: Long?,
    val rawContactId: Long?,
)

/**
 * An updated contact: [contactId] is null when it could not be read back after the change, [rawContactId] is the target
 * part when one was used, and [addedEntryIds] the new data rows of the add operations, in operation order.
 */
data class UpdatedContact(
    val contactId: Long?,
    val rawContactId: Long?,
    val addedEntryIds: List<Long>,
)

/** A contact group (label) of an account; [memberCount] counts membership rows, not contacts. */
data class ContactGroup(
    val groupId: Long,
    val accountId: String,
    val title: String?,
    val system: Boolean,
    val memberCount: Int,
)

/** Handles each [ContactOperation] kind, so code acts on an operation without a `when` over all of them. */
interface ContactOperationVisitor<R> {
    fun addEntry(operation: ContactOperation.AddEntry): R

    fun removeEntry(operation: ContactOperation.RemoveEntry): R

    fun setName(operation: ContactOperation.SetName): R

    fun setNote(operation: ContactOperation.SetNote): R

    fun setStarred(operation: ContactOperation.SetStarred): R

    fun addToGroup(operation: ContactOperation.AddToGroup): R

    fun removeFromGroup(operation: ContactOperation.RemoveFromGroup): R
}

/** One `update_contact` operation: one subclass per `op`. */
sealed class ContactOperation {
    abstract fun <R> accept(visitor: ContactOperationVisitor<R>): R

    /** An `add_<kind>` operation adding [entry] to the target part. */
    sealed class AddEntry(
        val entry: NewEntry,
    ) : ContactOperation() {
        override fun <R> accept(visitor: ContactOperationVisitor<R>): R = visitor.addEntry(this)

        override fun equals(other: Any?): Boolean =
            other is AddEntry &&
                other::class == this::class &&
                other.entry == entry

        override fun hashCode(): Int = 31 * this::class.hashCode() + entry.hashCode()
    }

    class AddPhone(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddEmail(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddAddress(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddNickname(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddOrganization(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddEvent(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddWebsite(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddIm(
        entry: NewEntry,
    ) : AddEntry(entry)

    class AddRelation(
        entry: NewEntry,
    ) : AddEntry(entry)

    data class RemoveEntry(
        val entryId: Long,
    ) : ContactOperation() {
        override fun <R> accept(visitor: ContactOperationVisitor<R>): R = visitor.removeEntry(this)
    }

    data class SetName(
        val name: NewEntry,
    ) : ContactOperation() {
        override fun <R> accept(visitor: ContactOperationVisitor<R>): R = visitor.setName(this)
    }

    data class SetNote(
        val text: String,
    ) : ContactOperation() {
        override fun <R> accept(visitor: ContactOperationVisitor<R>): R = visitor.setNote(this)
    }

    data class SetStarred(
        val starred: Boolean,
    ) : ContactOperation() {
        override fun <R> accept(visitor: ContactOperationVisitor<R>): R = visitor.setStarred(this)
    }

    data class AddToGroup(
        val groupId: Long,
    ) : ContactOperation() {
        override fun <R> accept(visitor: ContactOperationVisitor<R>): R = visitor.addToGroup(this)
    }

    data class RemoveFromGroup(
        val groupId: Long,
    ) : ContactOperation() {
        override fun <R> accept(visitor: ContactOperationVisitor<R>): R = visitor.removeFromGroup(this)
    }
}
