package com.danielealbano.androidremotecontrolmcp.services.calls

import android.provider.ContactsContract.DisplayNameSources
import com.danielealbano.androidremotecontrolmcp.data.model.CallContact
import com.danielealbano.androidremotecontrolmcp.data.model.CallParty
import com.danielealbano.androidremotecontrolmcp.data.model.ContactMatch
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ContactPrivacyBatch
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ContactValuePrivacy
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsError
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsManager
import javax.inject.Inject
import javax.inject.Singleton

private val NUMBER_PRIVACY = ContactValuePrivacy(category = PiiCategory.PHONE_NUMBERS)

/**
 * The parties of calls, for the calls tools and the call events: each number with the contact it belongs to (when the
 * Contacts permission is granted), after Privacy Mode. Numbers are `PHONE_NUMBERS` fields and contact names follow
 * the contacts display-name rule; with Privacy Mode off nothing is processed.
 */
@Singleton
class CallPartyResolver
    @Inject
    constructor(
        private val contactsManager: ContactsManager,
        private val privacyModeManager: PrivacyModeManager,
        private val privacyToolGate: PrivacyToolGate,
    ) {
        /**
         * One party per number of [numbers], in order. With [omitModelNames], a name that needs the model while it is
         * not ready (an organization-source name) is left out instead of failing with
         * [McpToolException.PrivacyModeUnavailable]; no contact is looked up again.
         */
        suspend fun resolve(
            numbers: List<String?>,
            omitModelNames: Boolean,
        ): List<CallParty> {
            val matches = lookup(numbers)
            val privacyEnabled = privacyModeManager.currentConfig().enabled
            return try {
                processed(numbers, matches, privacyEnabled, keepModelNames = true)
            } catch (e: McpToolException.PrivacyModeUnavailable) {
                if (!omitModelNames) throw e
                processed(numbers, matches, privacyEnabled, keepModelNames = false)
            }
        }

        // One lookup per distinct number; a missing Contacts permission means no contacts at all
        private suspend fun lookup(numbers: List<String?>): Map<String, ContactMatch> {
            val matches = HashMap<String, ContactMatch>()
            var permitted = true
            for (number in numbers.filterNotNull().distinct()) {
                if (!permitted) break
                val result = contactsManager.findByNumber(number)
                permitted = result.exceptionOrNull() !is ContactsError.PermissionDenied
                result.getOrNull()?.let { matches[number] = it }
            }
            return if (permitted) matches else emptyMap()
        }

        private suspend fun processed(
            numbers: List<String?>,
            matches: Map<String, ContactMatch>,
            privacyEnabled: Boolean,
            keepModelNames: Boolean,
        ): List<CallParty> {
            val batch = ContactPrivacyBatch(privacyEnabled)
            val slots =
                numbers.map { number ->
                    val match = number?.let(matches::get)
                    val name =
                        match
                            ?.takeIf { keepModelNames || it.displayNameSource != DisplayNameSources.ORGANIZATION }
                            ?.let { batch.displayName(it.displayName, it.displayNameSource) }
                    Triple(batch.register(number, NUMBER_PRIVACY), match, name)
                }
            batch.resolve(privacyToolGate)
            return slots.map { (number, match, name) ->
                CallParty(number(), match?.let { CallContact(it.contactId, name?.invoke()) })
            }
        }
    }
