package com.danielealbano.androidremotecontrolmcp.data.model

import com.danielealbano.androidremotecontrolmcp.services.notifications.NotificationActionData
import com.danielealbano.androidremotecontrolmcp.services.notifications.NotificationData
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant

@DisplayName("ChannelEventFactory")
class ChannelEventFactoryTest {
    private val sampleNotification =
        NotificationData(
            notificationId = "abc12345",
            packageName = "com.example.app",
            appName = "Example App",
            title = "Test Title",
            text = "Test message body",
            bigText = null,
            subText = "Sub text",
            timestamp = 1712345678000L,
            isOngoing = false,
            isClearable = true,
            category = "msg",
            groupKey = "group1",
            actions =
                listOf(
                    NotificationActionData(
                        actionId = "act1",
                        index = 0,
                        title = "Reply",
                        acceptsText = true,
                    ),
                ),
        )

    @Nested
    @DisplayName("notification events")
    inner class NotificationEvents {
        @Test
        fun `notification event has correct type`() {
            val event = ChannelEventFactory.notification(sampleNotification, "posted")
            assertEquals("notification", event.type)
        }

        @Test
        fun `notification event includes all fields`() {
            val event = ChannelEventFactory.notification(sampleNotification, "posted")
            val data = event.data.jsonObject
            assertEquals("posted", data["eventType"]?.jsonPrimitive?.content)
            assertEquals("abc12345", data["notificationId"]?.jsonPrimitive?.content)
            assertEquals("com.example.app", data["packageName"]?.jsonPrimitive?.content)
            assertEquals("Example App", data["appName"]?.jsonPrimitive?.content)
            assertEquals("Test Title", data["title"]?.jsonPrimitive?.content)
            assertEquals("Test message body", data["text"]?.jsonPrimitive?.content)
            assertEquals("Sub text", data["subText"]?.jsonPrimitive?.content)
            assertEquals("msg", data["category"]?.jsonPrimitive?.content)
            assertEquals("group1", data["groupKey"]?.jsonPrimitive?.content)
        }

        @Test
        fun `notification event includes actions array`() {
            val event = ChannelEventFactory.notification(sampleNotification, "posted")
            val data = event.data.jsonObject
            val actions = data["actions"]?.jsonArray
            assertNotNull(actions)
            assertEquals(1, actions!!.size)
            val action = actions[0].jsonObject
            assertEquals("act1", action["actionId"]?.jsonPrimitive?.content)
            assertEquals(0, action["index"]?.jsonPrimitive?.content?.toInt())
            assertEquals("Reply", action["title"]?.jsonPrimitive?.content)
            assertEquals("true", action["acceptsText"]?.jsonPrimitive?.content)
        }
    }

    @Nested
    @DisplayName("wifi events")
    inner class WifiEvents {
        @Test
        fun `wifi event has correct type and data`() {
            val event = ChannelEventFactory.wifi("MyNetwork", "connected", "00:11:22:33:44:55")
            assertEquals("wifi", event.type)
            val data = event.data.jsonObject
            assertEquals("MyNetwork", data["ssid"]?.jsonPrimitive?.content)
            assertEquals("connected", data["eventType"]?.jsonPrimitive?.content)
            assertEquals("00:11:22:33:44:55", data["bssid"]?.jsonPrimitive?.content)
        }
    }

    @Nested
    @DisplayName("call events")
    inner class CallEvents {
        private val party = CallParty("+15555550100", CallContact(7, "Ann Lee"))
        private val account = SimAccount(1, 0, "Home", "Carrier A", true, "1", "pkg/Service")
        private val row = CallLogEntry(3, "+15555550100", CallType.REJECTED, 0L, 0L, account)

        @Test
        fun `call events`() {
            listOf("ringing", "started", "ended", "missed").forEach { eventType ->
                val event = ChannelEventFactory.call(eventType, "incoming", party, account, row)
                assertEquals("call", event.type)
                val data = event.data.jsonObject
                assertEquals(eventType, data["eventType"]?.jsonPrimitive?.content)
                assertEquals("incoming", data["direction"]?.jsonPrimitive?.content)
                assertEquals("+15555550100", data["number"]?.jsonPrimitive?.content)
                assertEquals("1", data["accountId"]?.jsonPrimitive?.content)
                assertEquals("0", data["simSlot"]?.jsonPrimitive?.content)
                val contact = data.getValue("contact").jsonObject
                assertEquals("7", contact["contactId"]?.jsonPrimitive?.content)
                assertEquals("Ann Lee", contact["displayName"]?.jsonPrimitive?.content)
                val withRow = eventType == "ended" || eventType == "missed"
                assertEquals(withRow, "callType" in data, eventType)
                assertEquals(withRow, "durationSeconds" in data, eventType)
            }
            val ended = ChannelEventFactory.call("ended", null, party, null, row).data.jsonObject
            assertEquals("rejected", ended["callType"]?.jsonPrimitive?.content)

            // No row found: the keys are there, null
            val noRow = ChannelEventFactory.call("missed", null, CallParty(null, null), null, null).data.jsonObject
            assertEquals(JsonNull, noRow["callType"])
            assertEquals(JsonNull, noRow["durationSeconds"])
            assertEquals(JsonNull, noRow["direction"])
            assertEquals(JsonNull, noRow["contact"])
        }
    }

    @Nested
    @DisplayName("timestamp")
    inner class Timestamp {
        @Test
        fun `timestamp is ISO 8601 format`() {
            val event = ChannelEventFactory.wifi("test", "discovered", null)
            // Should not throw — valid ISO 8601
            val parsed = Instant.parse(event.timestamp)
            assertTrue(parsed.isBefore(Instant.now().plusSeconds(1)))
        }
    }
}
