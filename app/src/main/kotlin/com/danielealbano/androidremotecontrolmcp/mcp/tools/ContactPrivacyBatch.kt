package com.danielealbano.androidremotecontrolmcp.mcp.tools

import android.provider.ContactsContract.DisplayNameSources
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.privacy.DetectionContext
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.privacy.detectors.DeterministicDetector
import com.danielealbano.androidremotecontrolmcp.privacy.detectors.EmailDetector
import com.danielealbano.androidremotecontrolmcp.privacy.detectors.PhoneDetector

/**
 * How Privacy Mode treats a returned value: a structured field of [category], free text of [textField] (the detection
 * context), or, when [detected], an e-mail address or phone number when its detector finds all of it, else free text.
 */
internal class ContactValuePrivacy(
    val category: PiiCategory? = null,
    val textField: String? = null,
    val detected: Boolean = false,
)

private fun field(category: PiiCategory) = ContactValuePrivacy(category = category)

private fun text(field: String) = ContactValuePrivacy(textField = field)

private val LABEL = text("label")

/** The R7 table: how each field of each entry kind is treated; the others (types, dates) are returned as is. */
internal val ENTRY_PRIVACY: Map<ContactEntryKind, Map<String, ContactValuePrivacy>> =
    mapOf(
        ContactEntryKind.NAME to
            listOf("display", "given", "middle", "family", "prefix", "suffix")
                .associateWith { field(PiiCategory.NAMES) },
        ContactEntryKind.NICKNAME to mapOf("name" to field(PiiCategory.NAMES)),
        ContactEntryKind.PHONE to
            mapOf(
                "number" to field(PiiCategory.PHONE_NUMBERS),
                "normalized" to field(PiiCategory.PHONE_NUMBERS),
                "label" to LABEL,
            ),
        ContactEntryKind.EMAIL to mapOf("address" to field(PiiCategory.EMAILS), "label" to LABEL),
        ContactEntryKind.ADDRESS to
            listOf("formatted", "street", "pobox", "neighborhood", "city", "region", "postcode", "country")
                .associateWith { field(PiiCategory.ADDRESSES) } + ("label" to LABEL),
        ContactEntryKind.ORGANIZATION to
            mapOf("company" to text("organization"), "title" to text("title"), "department" to text("department")),
        ContactEntryKind.EVENT to mapOf("label" to LABEL),
        ContactEntryKind.WEBSITE to mapOf("url" to text("website"), "label" to LABEL),
        ContactEntryKind.IM to
            mapOf(
                "handle" to ContactValuePrivacy(textField = "im", detected = true),
                "protocol" to text("im_protocol"),
            ),
        ContactEntryKind.RELATION to mapOf("name" to field(PiiCategory.NAMES), "label" to LABEL),
        ContactEntryKind.NOTE to mapOf("text" to text("note")),
    )

/**
 * The values of one contacts tool result that Privacy Mode treats. Each [register] call registers one and returns a
 * getter for its processed value; [resolve] then sends every structured field in ONE `PrivacyToolGate.fields` batch
 * and every free text in ONE `PrivacyToolGate.texts` batch (which fails closed). Null and blank values pass unchanged.
 * Without [privacyEnabled] (Privacy Mode off) every value passes unchanged: nothing is detected or sent to the gate.
 */
internal class ContactPrivacyBatch(
    private val privacyEnabled: Boolean,
) {
    private val fields = mutableListOf<Pair<String?, PiiCategory>>()
    private val texts = mutableListOf<Pair<String?, String>>()
    private var fieldResults: List<String?> = emptyList()
    private var textResults: List<String?> = emptyList()

    fun register(
        value: String?,
        privacy: ContactValuePrivacy?,
    ): () -> String? {
        if (!privacyEnabled || value.isNullOrBlank() || privacy == null) return { value }
        val category = categoryOf(value, privacy)
        val textField = privacy.textField
        return when {
            category != null -> fieldSlot(value, category)
            textField != null -> textSlot(value, textField)
            else -> { -> value }
        }
    }

    /** A contact's display name, treated by where it comes from (`Contacts.DISPLAY_NAME_SOURCE`). */
    fun displayName(
        value: String?,
        source: Int,
    ): () -> String? =
        register(
            value,
            when (source) {
                DisplayNameSources.EMAIL -> field(PiiCategory.EMAILS)
                DisplayNameSources.PHONE -> field(PiiCategory.PHONE_NUMBERS)
                DisplayNameSources.ORGANIZATION -> text("organization")
                else -> field(PiiCategory.NAMES)
            },
        )

    /** An account name: an e-mail address or phone number when its detector finds all of it, else free text. */
    fun accountName(value: String?): () -> String? =
        register(
            value,
            ContactValuePrivacy(textField = "account", detected = true),
        )

    /** A group title, free text. */
    fun groupTitle(value: String?): () -> String? = register(value, text("group"))

    suspend fun resolve(gate: PrivacyToolGate) {
        if (fields.isNotEmpty()) fieldResults = gate.fields(fields)
        if (texts.isNotEmpty()) textResults = gate.texts(texts)
    }

    private fun fieldSlot(
        value: String,
        category: PiiCategory,
    ): () -> String? {
        val index = fields.size
        fields += value to category
        return { fieldResults[index] }
    }

    private fun textSlot(
        value: String,
        textField: String,
    ): () -> String? {
        val index = texts.size
        texts += value to textField
        return { textResults[index] }
    }

    private fun categoryOf(
        value: String?,
        privacy: ContactValuePrivacy,
    ): PiiCategory? =
        when {
            privacy.category != null -> privacy.category
            value == null || !privacy.detected -> null
            detectsAll(EMAIL_DETECTOR, value) -> PiiCategory.EMAILS
            detectsAll(PHONE_DETECTOR, value) -> PiiCategory.PHONE_NUMBERS
            else -> null
        }

    private fun detectsAll(
        detector: DeterministicDetector,
        value: String,
    ): Boolean = detector.detect(value, DetectionContext.EMPTY).any { it.start == 0 && it.end == value.length }

    private companion object {
        val EMAIL_DETECTOR = EmailDetector()
        val PHONE_DETECTOR = PhoneDetector()
    }
}
