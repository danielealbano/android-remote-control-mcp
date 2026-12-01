package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject

private val CONTACTS_ACCOUNT_ID_SECRET_KEY = stringPreferencesKey("contacts_account_id_secret")
private const val CONTACTS_ACCOUNT_ID_SECRET_BYTES = 32

/** [ContactsSettings] backed by the same Preferences DataStore as [SettingsRepositoryImpl] (which delegates here). */
class ContactsSettingsImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : ContactsSettings {
        override suspend fun getOrCreateContactsAccountIdSecret(): String {
            dataStore.data
                .first()[CONTACTS_ACCOUNT_ID_SECRET_KEY]
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
            dataStore.edit { prefs ->
                if (prefs[CONTACTS_ACCOUNT_ID_SECRET_KEY].isNullOrEmpty()) {
                    val raw = ByteArray(CONTACTS_ACCOUNT_ID_SECRET_BYTES).also { SecureRandom().nextBytes(it) }
                    prefs[CONTACTS_ACCOUNT_ID_SECRET_KEY] = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
                }
            }
            // read-AFTER-edit: key is guaranteed present, so !! is always safe
            return dataStore.data.first()[CONTACTS_ACCOUNT_ID_SECRET_KEY]!!
        }
    }
