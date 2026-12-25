package com.danielealbano.androidremotecontrolmcp.data.model

import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermissions.grantedPermissions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("OptionalToolPermissions")
class OptionalToolPermissionTest {
    private val cameraTools =
        setOf(
            "list_cameras",
            "list_camera_photo_resolutions",
            "list_camera_video_resolutions",
            "take_camera_photo",
            "save_camera_photo",
            "save_camera_video",
        )
    private val notificationTools =
        setOf(
            "notification_list",
            "notification_open",
            "notification_dismiss",
            "notification_snooze",
            "notification_action",
            "notification_reply",
        )
    private val contactTools =
        setOf(
            "list_contact_accounts",
            "search_contacts",
            "get_contact",
            "create_contact",
            "update_contact",
            "delete_contact",
            "list_contact_groups",
            "create_contact_group",
            "rename_contact_group",
            "delete_contact_group",
        )
    private val callingTools =
        setOf(
            "list_phone_accounts",
            "get_sim_phone_numbers",
            "get_call_state",
            "place_call",
            "answer_call",
            "reject_call",
            "end_call",
        )
    private val callTools = callingTools + "search_call_log"
    private val calendarTools =
        setOf(
            "list_calendars",
            "create_calendar",
            "update_calendar",
            "delete_calendar",
            "search_calendar_events",
            "get_calendar_event",
            "create_calendar_event",
            "update_calendar_event",
            "delete_calendar_event",
            "respond_to_calendar_event",
        )
    private val all: Set<OptionalToolPermission> = OptionalToolPermission.entries.toSet()

    @Test
    fun `toolsMissingPermission returns all gated tools when none granted`() {
        val missing = OptionalToolPermissions.toolsMissingPermission(emptySet())
        assertEquals(
            cameraTools + setOf("get_location") + notificationTools + contactTools + callTools +
                calendarTools + "list_apps" + setOf("list_sms", "peek_sms", "send_sms"),
            missing,
        )
        assertEquals(45, missing.size)
    }

    @Test
    fun `toolsMissingPermission returns empty when all granted`() {
        assertTrue(OptionalToolPermissions.toolsMissingPermission(all).isEmpty())
    }

    @Test
    fun `missing camera hides only the 6 camera tools`() {
        val missing = OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.CAMERA)
        assertEquals(cameraTools, missing)
    }

    @Test
    fun `missing location hides only get_location`() {
        val missing = OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.LOCATION)
        assertEquals(setOf("get_location"), missing)
    }

    @Test
    fun `missing notification listener hides only the 6 notification tools`() {
        val missing =
            OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.NOTIFICATION_LISTENER)
        assertEquals(notificationTools, missing)
    }

    @Test
    fun `MICROPHONE gates no tools`() {
        // Removing only MICROPHONE from the granted set must hide nothing at the tool level.
        val missing =
            OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.MICROPHONE)
        assertTrue(missing.isEmpty(), "MICROPHONE must not gate any tool")
        assertFalse(
            OptionalToolPermissions.TOOLS_BY_PERMISSION.containsKey(OptionalToolPermission.MICROPHONE),
            "MICROPHONE must be absent from TOOLS_BY_PERMISSION",
        )
    }

    @Test
    fun `contacts gates exactly the ten tools`() {
        val missing = OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.CONTACTS)

        assertEquals(contactTools, missing)
        assertEquals(contactTools, OptionalToolPermissions.TOOLS_BY_PERMISSION[OptionalToolPermission.CONTACTS])
        contactTools.forEach {
            assertEquals(OptionalToolPermission.CONTACTS, OptionalToolPermissions.permissionForTool(it))
        }
        assertTrue(OptionalToolPermission.CONTACTS in granted(contacts = true))
        assertFalse(OptionalToolPermission.CONTACTS in granted(camera = true, location = true))
    }

    @Test
    fun `calls gates exactly the eight tools`() {
        val missing = OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.CALLS)

        assertEquals(callTools, missing)
        assertEquals(callTools, OptionalToolPermissions.TOOLS_BY_PERMISSION[OptionalToolPermission.CALLS])
        callTools.forEach { assertEquals(OptionalToolPermission.CALLS, OptionalToolPermissions.permissionForTool(it)) }
        assertTrue(OptionalToolPermission.CALLS in granted(calls = true))
        assertFalse(OptionalToolPermission.CALLS in granted(contacts = true))
    }

    @Test
    fun `calendar gates exactly the ten tools`() {
        val missing = OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.CALENDAR)

        assertEquals(calendarTools, missing)
        assertEquals(calendarTools, OptionalToolPermissions.TOOLS_BY_PERMISSION[OptionalToolPermission.CALENDAR])
        calendarTools.forEach {
            assertEquals(OptionalToolPermission.CALENDAR, OptionalToolPermissions.permissionForTool(it))
        }
        assertEquals(setOf(OptionalToolPermission.CALENDAR), granted(calendar = true))
        assertFalse(OptionalToolPermission.CALENDAR in granted(contacts = true, calls = true))
    }

    @Test
    fun `no calling feature hides the seven calling tools`() {
        val nothingDisabled = ToolPermissionsConfig(disabledTools = emptySet())
        val unsupported = OptionalToolPermissions.effectivePermissions(nothingDisabled, all, false)
        val supported = OptionalToolPermissions.effectivePermissions(nothingDisabled, all, true)

        assertEquals(callingTools, OptionalToolPermissions.CALLING_TOOLS)
        assertEquals(callingTools, unsupported.disabledTools)
        assertTrue(unsupported.isToolEnabled("search_call_log"))
        assertTrue(supported.disabledTools.isEmpty())
        assertFalse(OptionalToolPermissions.isToolSupported("place_call", callingSupported = false))
        assertTrue(OptionalToolPermissions.isToolSupported("search_call_log", callingSupported = false))
        assertTrue(OptionalToolPermissions.isToolSupported("place_call", callingSupported = true))
    }

    @Test
    fun `tool names are unique across permissions`() {
        val flattened = OptionalToolPermissions.TOOLS_BY_PERMISSION.values.flatten()
        assertEquals(flattened.size, flattened.toSet().size, "No tool name may appear under two permissions")
    }

    @Test
    fun `paramsMissingPermission returns audio when mic missing`() {
        val missing = OptionalToolPermissions.paramsMissingPermission(all - OptionalToolPermission.MICROPHONE)
        assertEquals(mapOf("save_camera_video" to setOf("audio")), missing)
    }

    @Test
    fun `paramsMissingPermission empty when mic granted`() {
        assertTrue(OptionalToolPermissions.paramsMissingPermission(all).isEmpty())
    }

    @Test
    fun `permissionForTool maps known tools and null otherwise`() {
        assertNull(OptionalToolPermissions.permissionForTool("tap"))
        assertEquals(OptionalToolPermission.CAMERA, OptionalToolPermissions.permissionForTool("take_camera_photo"))
        assertEquals(OptionalToolPermission.LOCATION, OptionalToolPermissions.permissionForTool("get_location"))
        assertEquals(
            OptionalToolPermission.NOTIFICATION_LISTENER,
            OptionalToolPermissions.permissionForTool("notification_list"),
        )
    }

    @Test
    fun `permissionForParam maps audio and null otherwise`() {
        assertEquals(
            OptionalToolPermission.MICROPHONE,
            OptionalToolPermissions.permissionForParam("save_camera_video", "audio"),
        )
        assertNull(OptionalToolPermissions.permissionForParam("save_camera_video", "resolution"))
    }

    private fun granted(
        camera: Boolean = false,
        microphone: Boolean = false,
        location: Boolean = false,
        notificationListener: Boolean = false,
        contacts: Boolean = false,
        calls: Boolean = false,
        calendar: Boolean = false,
        appList: Boolean = false,
        sms: Boolean = false,
    ): Set<OptionalToolPermission> =
        grantedPermissions(
            camera = camera,
            microphone = microphone,
            location = location,
            notificationListener = notificationListener,
            contacts = contacts,
            calls = calls,
            calendar = calendar,
            appList = appList,
            sms = sms,
        )

    @Test
    fun `grantedPermissions maps booleans to enum set`() {
        assertEquals(setOf(OptionalToolPermission.CAMERA), granted(camera = true))
        assertEquals(setOf(OptionalToolPermission.MICROPHONE), granted(microphone = true))
        assertEquals(setOf(OptionalToolPermission.LOCATION), granted(location = true))
        assertEquals(setOf(OptionalToolPermission.NOTIFICATION_LISTENER), granted(notificationListener = true))
        assertEquals(setOf(OptionalToolPermission.CONTACTS), granted(contacts = true))
        assertEquals(setOf(OptionalToolPermission.CALLS), granted(calls = true))
        assertEquals(
            all,
            granted(
                camera = true,
                microphone = true,
                location = true,
                notificationListener = true,
                contacts = true,
                calls = true,
                calendar = true,
                appList = true,
                sms = true,
            ),
        )
        assertTrue(granted().isEmpty())
    }

    @Test
    fun `app list permission gates only list_apps`() {
        val allowed = granted(appList = true)
        assertEquals(setOf(OptionalToolPermission.APP_LIST), allowed)
        assertEquals(setOf("list_apps"), OptionalToolPermissions.toolsMissingPermission(all - allowed))
        assertNull(OptionalToolPermissions.permissionForTool("open_app"))
        assertNull(OptionalToolPermissions.permissionForTool("close_app"))
    }

    @Test
    fun `effectivePermissions unions disabled tools and merges params`() {
        val stored =
            ToolPermissionsConfig(
                disabledTools = setOf("tap"),
                disabledParams = mapOf("get_screen_state" to setOf("include_screenshot")),
            )
        val granted = all - OptionalToolPermission.CAMERA - OptionalToolPermission.MICROPHONE

        val effective = OptionalToolPermissions.effectivePermissions(stored, granted, callingSupported = true)

        assertTrue(effective.disabledTools.contains("tap"))
        assertTrue(effective.disabledTools.containsAll(cameraTools))
        assertEquals(setOf("include_screenshot"), effective.disabledParams["get_screen_state"])
        assertEquals(setOf("audio"), effective.disabledParams["save_camera_video"])
    }

    @Test
    fun `effectivePermissions does not mutate stored`() {
        val stored =
            ToolPermissionsConfig(
                disabledTools = setOf("tap"),
                disabledParams = mapOf("get_screen_state" to setOf("include_screenshot")),
            )

        OptionalToolPermissions.effectivePermissions(stored, emptySet(), callingSupported = true)

        assertEquals(setOf("tap"), stored.disabledTools)
        assertEquals(mapOf("get_screen_state" to setOf("include_screenshot")), stored.disabledParams)
    }

    @Test
    fun `Calls gates only the SIM selector and messaging support gates only sending`() {
        val grants = all - OptionalToolPermission.CALLS
        val available = OptionalToolPermissions.effectivePermissions(ToolPermissionsConfig(), grants, true, true)
        assertTrue(available.isToolEnabled("send_sms"))
        assertFalse(available.isParamEnabled("send_sms", "account_id"))
        val tablet = OptionalToolPermissions.effectivePermissions(ToolPermissionsConfig(), all, false, false)
        assertFalse(tablet.isToolEnabled("send_sms"))
        assertTrue(tablet.isToolEnabled("list_sms"))
        assertTrue(tablet.isToolEnabled("peek_sms"))
    }
}
