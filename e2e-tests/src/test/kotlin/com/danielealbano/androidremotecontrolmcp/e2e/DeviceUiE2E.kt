package com.danielealbano.androidremotecontrolmcp.e2e

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

object DeviceUiE2E {
    private const val DUMP_PATH = "/sdcard/e2e_device_ui.xml"
    private const val WAIT_MS = 20_000L
    private const val POLL_MS = 500L
    private const val SWIPE_MS = "300"
    private val BOUNDS = Regex("bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]\"")
    private val SIZE = Regex("(\\d+)x(\\d+)")
    private val TEXT = Regex(" text=\"([^\"]*)\"")
    private const val MAX_SCROLLS = 6
    private const val SCROLL_FROM_PERCENT = 60
    private const val SCROLL_TO_PERCENT = 40
    private const val SCROLL_MS = "600"

    fun expandNotifications() {
        AndroidContainerSetup.execAdb("shell", "cmd", "statusbar", "expand-notifications")
    }

    fun collapseNotifications() {
        AndroidContainerSetup.execAdb("shell", "cmd", "statusbar", "collapse")
    }

    fun tapWhenVisible(text: String) {
        val bounds = awaitVisible(text)
        val x = "${(bounds[0] + bounds[2]) / 2}"
        val y = "${(bounds[1] + bounds[3]) / 2}"
        AndroidContainerSetup.execAdb("shell", "input", "tap", x, y)
    }

    /**
     * Swipes the notification showing [text] away until the notification tagged [tag] is no longer posted. One swipe
     * can miss while the shade is still settling, so it is repeated until the dismissal lands or [WAIT_MS] runs out.
     */
    fun swipeAwayNotification(
        text: String,
        tag: String,
    ) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (isNotificationPosted(tag) && System.currentTimeMillis() < deadline) {
            val bounds = findBounds(text)
            if (bounds == null) {
                expandNotifications()
            } else {
                val y = "${(bounds[1] + bounds[3]) / 2}"
                val end = "${screenWidth() - 1}"
                AndroidContainerSetup.execAdb("shell", "input", "swipe", "${bounds[0] + 1}", y, end, y, SWIPE_MS)
            }
            Thread.sleep(POLL_MS)
        }
        check(!isNotificationPosted(tag)) { "The notification tagged '$tag' was still posted after ${WAIT_MS}ms" }
    }

    fun awaitNotificationPosted(tag: String) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!isNotificationPosted(tag) && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        check(isNotificationPosted(tag)) { "No notification tagged '$tag' within ${WAIT_MS}ms" }
    }

    private fun isNotificationPosted(tag: String): Boolean =
        AndroidContainerSetup.execAdb("shell", "cmd", "notification", "list").contains("|$tag|")

    private fun screenWidth(): Int {
        val size = AndroidContainerSetup.execAdb("shell", "wm", "size")
        val match = checkNotNull(SIZE.findAll(size).lastOrNull()) { "Unexpected 'wm size' output: $size" }
        return match.groupValues[1].toInt()
    }

    fun awaitVisible(text: String): List<Int> {
        val deadline = System.currentTimeMillis() + WAIT_MS
        var bounds = findBounds(text)
        while (bounds == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_MS)
            bounds = findBounds(text)
        }
        return checkNotNull(bounds) { "'$text' did not appear on screen within ${WAIT_MS}ms" }
    }

    private fun findBounds(text: String): List<Int>? {
        val pattern = Regex("<node[^>]*(?:text|content-desc)=\"${Regex.escape(text)}\"[^>]*>", RegexOption.IGNORE_CASE)
        val node = dump()?.let { pattern.find(it)?.value }
        return node?.let {
            BOUNDS
                .find(it)
                ?.groupValues
                ?.drop(1)
                ?.map(String::toInt)
        }
    }

    /**
     * The value of [attribute] of the row labelled [label], scrolling down a little at a time until the row shows, as
     * uiautomator dumps only what is on screen. Compose exposes the label of a switch row as a child node of the row,
     * and the row holds the state of the switch (checked, enabled).
     */
    fun scrollToRowAttribute(
        label: String,
        attribute: String,
    ): String {
        var shown = ""
        repeat(MAX_SCROLLS + 1) { scroll ->
            if (scroll > 0) scrollDown()
            val xml = dump() ?: return@repeat
            rowLabelled(xml, label)?.let { return it.getAttribute(attribute) }
            shown =
                TEXT
                    .findAll(xml)
                    .map { it.groupValues[1] }
                    .filter(String::isNotEmpty)
                    .joinToString(" | ")
        }
        error("No row labelled '$label' after $MAX_SCROLLS scrolls; on screen: $shown")
    }

    /** Scrolls the screen down by a fifth of its height, slowly enough not to fling. */
    private fun scrollDown() {
        val size = AndroidContainerSetup.execAdb("shell", "wm", "size")
        val match = checkNotNull(SIZE.findAll(size).lastOrNull()) { "Unexpected 'wm size' output: $size" }
        val x = "${match.groupValues[1].toInt() / 2}"
        val height = match.groupValues[2].toInt()
        val from = "${height * SCROLL_FROM_PERCENT / 100}"
        val to = "${height * SCROLL_TO_PERCENT / 100}"
        AndroidContainerSetup.execAdb("shell", "input", "swipe", x, from, x, to, SCROLL_MS)
        Thread.sleep(POLL_MS)
    }

    private fun rowLabelled(
        xml: String,
        label: String,
    ): Element? =
        runCatching {
            val factory = DocumentBuilderFactory.newInstance()
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            val nodes = factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).getElementsByTagName("node")
            (0 until nodes.length)
                .map { nodes.item(it) as Element }
                .firstOrNull { it.getAttribute("text") == label }
                ?.parentNode as? Element
        }.getOrNull()

    private fun dump(): String? =
        runCatching {
            AndroidContainerSetup.execAdb("shell", "uiautomator", "dump", DUMP_PATH)
            AndroidContainerSetup.execAdb("shell", "cat", DUMP_PATH)
        }.getOrNull()
}
