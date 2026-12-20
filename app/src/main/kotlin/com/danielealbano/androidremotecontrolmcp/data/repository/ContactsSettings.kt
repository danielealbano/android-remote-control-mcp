package com.danielealbano.androidremotecontrolmcp.data.repository

/** The contacts tools' persisted state. Part of [SettingsRepository] (which extends this interface). */
interface ContactsSettings {
    /** Returns the per-install base64url secret (32 random bytes) that keys the contacts `account_id`s, made once. */
    suspend fun getOrCreateContactsAccountIdSecret(): String
}
