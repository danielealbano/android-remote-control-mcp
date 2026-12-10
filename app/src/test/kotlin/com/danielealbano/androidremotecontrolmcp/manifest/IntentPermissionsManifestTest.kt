package com.danielealbano.androidremotecontrolmcp.manifest

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Guards the permissions the intent tools need from the app itself. The clock app starts its set alarm and set timer
 * activities only for an app that declares `com.android.alarm.permission.SET_ALARM`, a normal permission Android grants
 * at install with no prompt, so without the declaration `android_send_intent` is refused for every alarm and timer.
 * The test parses the checked-in manifest directly, so a lost declaration fails the build.
 */
@DisplayName("Intent permissions")
class IntentPermissionsManifestTest {
    @Test
    fun `the main manifest declares SET_ALARM for the alarm and timer intents`() {
        assertTrue(SET_ALARM in usesPermissionsIn(MAIN_MANIFEST)) {
            "$SET_ALARM must be declared in $MAIN_MANIFEST: the clock app refuses alarm and timer intents without it."
        }
    }

    /** The `android:name` of every `<uses-permission>` of the manifest. */
    private fun usesPermissionsIn(relativePath: String): Set<String> {
        // Unit tests run with the module directory as working directory; fall back to the repository root
        val manifest =
            listOf(File(relativePath), File("app", relativePath)).firstOrNull { it.isFile }
                ?: error("$relativePath not found from ${File(".").absolutePath}")
        val document =
            DocumentBuilderFactory
                .newInstance()
                .apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                .newDocumentBuilder()
                .parse(manifest)
        val nodes = document.getElementsByTagName("uses-permission")
        return (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("android:name") }.toSet()
    }

    private companion object {
        const val MAIN_MANIFEST = "src/main/AndroidManifest.xml"
        const val SET_ALARM = "com.android.alarm.permission.SET_ALARM"
    }
}
