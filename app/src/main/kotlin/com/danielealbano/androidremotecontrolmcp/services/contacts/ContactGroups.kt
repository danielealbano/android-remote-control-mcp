package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.Groups
import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroup

private val GROUP_COLUMNS =
    listOf(
        Groups._ID,
        Groups.ACCOUNT_TYPE,
        Groups.ACCOUNT_NAME,
        Groups.TITLE,
        Groups.SYSTEM_ID,
        Groups.GROUP_IS_READ_ONLY,
        Groups.DELETED,
        Groups.FAVORITES,
        Groups.AUTO_ADD,
        Groups.SOURCE_ID,
    )

/**
 * A group as the contacts logic checks it; [system] is a `SYSTEM_ID` or `GROUP_IS_READ_ONLY` group, and [synced] has
 * the `SOURCE_ID` its account's sync adapter sets once it has uploaded the group.
 */
internal class GroupInfo(
    val groupId: Long,
    val key: AccountKey,
    val title: String?,
    val system: Boolean,
    val deleted: Boolean,
    val favorites: Boolean,
    val autoAdd: Boolean,
    val synced: Boolean,
)

/** The contact groups (labels): listing, the group tools' writes, and the checks of group memberships. */
internal class ContactGroups(
    private val platform: ContactsPlatform,
    private val accounts: ContactAccounts,
) {
    /** The groups not deleted, of [accountId] only when given; `member_count` counts membership rows. */
    suspend fun list(accountId: String?): List<ContactGroup> {
        val onlyKey = accountId?.let { accounts.resolve(it).key }
        val rows =
            platform
                .rows(ContactsQuery.GroupsSummary, GROUP_COLUMNS + Groups.SUMMARY_COUNT, "${Groups.DELETED}=0")
                .mapNotNull { row -> infoOf(row)?.let { it to (row.int(Groups.SUMMARY_COUNT) ?: 0) } }
                .filter { (info, _) -> onlyKey == null || info.key == onlyKey }
                .sortedBy { (info, _) -> info.groupId }
        val described = accounts.describe(rows.map { (info, _) -> info.key })
        return rows.map { (info, count) ->
            ContactGroup(info.groupId, described.getValue(info.key).accountId, info.title, info.system, count)
        }
    }

    suspend fun create(
        accountId: String,
        title: String,
        markStarted: () -> Boolean,
    ): Long? {
        val account = accounts.resolve(accountId)
        if (!account.account.writable) contactsFailure(ContactsError.ReadOnly(ContactsError.ReadOnlyKind.ACCOUNT))
        val insert =
            ContactWrite(
                ContactWrite.Kind.INSERT,
                ContactWriteTarget.Table(ContactsQuery.Groups),
                mapOf(
                    Groups.ACCOUNT_TYPE to account.key.type,
                    Groups.ACCOUNT_NAME to account.key.name,
                    Groups.TITLE to title,
                ),
            )
        return platform.applyOnce(listOf(insert), markStarted) { ids -> ids.firstOrNull() }
    }

    suspend fun rename(
        groupId: Long,
        title: String,
        markStarted: () -> Boolean,
    ) {
        requireEditable(groupId)
        val update = groupWrite(ContactWrite.Kind.UPDATE, groupId).copy(values = mapOf(Groups.TITLE to title))
        platform.applyOnce(listOf(update), markStarted) { }
    }

    /** Deletes the group: its label goes, its contacts stay. */
    suspend fun delete(
        groupId: Long,
        markStarted: () -> Boolean,
    ) {
        requireEditable(groupId)
        platform.applyOnce(listOf(groupWrite(ContactWrite.Kind.DELETE, groupId)), markStarted) { }
    }

    /** The groups [groupIds] that exist (deleted ones included), by id. */
    suspend fun infos(groupIds: Collection<Long>): Map<Long, GroupInfo> =
        if (groupIds.isEmpty()) {
            emptyMap()
        } else {
            platform
                .rowsIn(ContactsQuery.Groups, GROUP_COLUMNS, Groups._ID, groupIds)
                .mapNotNull(::infoOf)
                .associateBy { it.groupId }
        }

    /**
     * [info] as a group a part of [key] can join: unknown or deleted is `NotFound`, and a group of another account is
     * `Invalid` at [path]. A favorites group is accepted from any account, as joining it means starring the contact.
     */
    fun requireMembershipGroup(
        info: GroupInfo?,
        key: AccountKey,
        path: String,
    ): GroupInfo {
        if (info == null || info.deleted) contactsFailure(ContactsError.NotFound(ContactsError.IdKind.GROUP))
        if (!info.favorites && info.key != key) {
            contactsFailure(ContactsError.Invalid(path, "belongs to another account"))
        }
        return info
    }

    /**
     * Refuses adding a membership of [info] while it is a Google group not uploaded yet (`GroupNotSynced`): Google's
     * sync adapter fails on a contact joining it, then removes the phone's copy of that contact.
     */
    fun requireUploaded(info: GroupInfo) {
        if (info.key.type == GOOGLE_ACCOUNT_TYPE && !info.synced) contactsFailure(ContactsError.GroupNotSynced())
    }

    /** The group [groupId] when a group tool may change it: not deleted, not a system group, of a writable account. */
    private suspend fun requireEditable(groupId: Long) {
        val info = infos(listOf(groupId))[groupId]
        if (info == null || info.deleted) contactsFailure(ContactsError.NotFound(ContactsError.IdKind.GROUP))
        if (info.system) contactsFailure(ContactsError.ReadOnly(ContactsError.ReadOnlyKind.SYSTEM_GROUP))
        if (accounts
                .describe(listOf(info.key))
                .getValue(info.key)
                .writable
                .not()
        ) {
            contactsFailure(ContactsError.ReadOnly(ContactsError.ReadOnlyKind.ACCOUNT))
        }
    }

    private fun groupWrite(
        kind: ContactWrite.Kind,
        groupId: Long,
    ): ContactWrite =
        ContactWrite(
            kind,
            ContactWriteTarget.Table(ContactsQuery.Groups),
            selection = "${Groups._ID}=? AND ${Groups.DELETED}=0",
            selectionArgs = listOf(groupId.toString()),
            expectedCount = 1,
        )

    private fun infoOf(row: ContactRow): GroupInfo? =
        row.long(Groups._ID)?.let { groupId ->
            GroupInfo(
                groupId = groupId,
                key = row.accountKey(),
                title = row.string(Groups.TITLE),
                system = row.string(Groups.SYSTEM_ID) != null || row.flag(Groups.GROUP_IS_READ_ONLY),
                deleted = row.flag(Groups.DELETED),
                favorites = row.flag(Groups.FAVORITES),
                autoAdd = row.flag(Groups.AUTO_ADD),
                synced = row.string(Groups.SOURCE_ID) != null,
            )
        }
}
