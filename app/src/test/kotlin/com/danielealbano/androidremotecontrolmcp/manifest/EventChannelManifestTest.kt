package com.danielealbano.androidremotecontrolmcp.manifest

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Guards the Event Channel service declaration and the Calls declarations of the main manifest: the channel runs as
 * `location` when it may and as `specialUse` otherwise (see `channelServiceType`), so both types and the special-use
 * subtype MUST be declared. Parses the checked-in manifest directly, like [BatteryPermissionManifestTest].
 */
@DisplayName("Event channel and Calls manifest declarations")
class EventChannelManifestTest {
    private val manifest: Document =
        DocumentBuilderFactory
            .newInstance()
            .apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            .newDocumentBuilder()
            .parse(listOf(File(MAIN_MANIFEST), File("app", MAIN_MANIFEST)).first { it.isFile })

    @Test
    fun `channel service declares location and special use with its subtype`() {
        val service = elements("service").single { it.getAttribute("android:name") == CHANNEL_SERVICE }
        assertEquals("location|specialUse", service.getAttribute("android:foregroundServiceType"))

        val properties = service.getElementsByTagName("property")
        val subtype =
            (0 until properties.length)
                .map { properties.item(it) as Element }
                .single { it.getAttribute("android:name") == "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" }
        assertEquals("Event channel pushing device events to the MCP client", subtype.getAttribute("android:value"))
    }

    @Test
    fun `telephony is an optional feature`() {
        val telephony =
            elements("uses-feature").single { it.getAttribute("android:name") == "android.hardware.telephony" }
        assertEquals("false", telephony.getAttribute("android:required"))
    }

    @Test
    fun `the five calls permissions are declared`() {
        val declared = elements("uses-permission").map { it.getAttribute("android:name") }.toSet()
        CALLS_PERMISSIONS.forEach { assertTrue(it in declared, it) }
    }

    private fun elements(tag: String): List<Element> {
        val nodes = manifest.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private companion object {
        const val MAIN_MANIFEST = "src/main/AndroidManifest.xml"
        const val CHANNEL_SERVICE = ".services.channel.EventChannelService"
        val CALLS_PERMISSIONS =
            listOf(
                "android.permission.READ_PHONE_STATE",
                "android.permission.CALL_PHONE",
                "android.permission.ANSWER_PHONE_CALLS",
                "android.permission.READ_CALL_LOG",
                "android.permission.READ_PHONE_NUMBERS",
            )
    }
}
