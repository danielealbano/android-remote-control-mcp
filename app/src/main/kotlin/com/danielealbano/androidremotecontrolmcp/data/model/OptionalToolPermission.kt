package com.danielealbano.androidremotecontrolmcp.data.model

/** Optional Android permissions that gate MCP tools (whole category) or a single tool parameter (Plan 56). */
enum class OptionalToolPermission {
    CAMERA,
    LOCATION,
    NOTIFICATION_LISTENER,
    MICROPHONE,

    /** READ_CONTACTS and WRITE_CONTACTS, both needed. */
    CONTACTS,

    /** READ_PHONE_STATE, CALL_PHONE, ANSWER_PHONE_CALLS, READ_CALL_LOG and READ_PHONE_NUMBERS, all needed. */
    CALLS,

    SMS,

    /** READ_CALENDAR and WRITE_CALENDAR, both needed. */
    CALENDAR,

    /** Installed-app visibility on Android builds that require a runtime grant. */
    APP_LIST,
}

/** Single source of truth mapping each optional permission to the tools (or params) it gates. */
object OptionalToolPermissions {
    /** Whole-category (tool-level) gates. MICROPHONE intentionally absent — it gates a param only. */
    val TOOLS_BY_PERMISSION: Map<OptionalToolPermission, Set<String>> =
        mapOf(
            OptionalToolPermission.CAMERA to
                setOf(
                    "list_cameras",
                    "list_camera_photo_resolutions",
                    "list_camera_video_resolutions",
                    "take_camera_photo",
                    "save_camera_photo",
                    "save_camera_video",
                ),
            OptionalToolPermission.LOCATION to setOf("get_location"),
            OptionalToolPermission.NOTIFICATION_LISTENER to
                setOf(
                    "notification_list",
                    "notification_open",
                    "notification_dismiss",
                    "notification_snooze",
                    "notification_action",
                    "notification_reply",
                ),
            OptionalToolPermission.CONTACTS to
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
                ),
            OptionalToolPermission.CALLS to
                setOf(
                    "list_phone_accounts",
                    "get_sim_phone_numbers",
                    "get_call_state",
                    "place_call",
                    "answer_call",
                    "reject_call",
                    "end_call",
                    "search_call_log",
                ),
            OptionalToolPermission.APP_LIST to setOf("list_apps"),
            OptionalToolPermission.SMS to setOf("list_sms", "peek_sms", "send_sms"),
            OptionalToolPermission.CALENDAR to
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
                ),
        )

    /** The calls tools that need a device able to place calls (`FEATURE_TELEPHONY_CALLING`). */
    val CALLING_TOOLS: Set<String> =
        setOf(
            "list_phone_accounts",
            "get_sim_phone_numbers",
            "get_call_state",
            "place_call",
            "answer_call",
            "reject_call",
            "end_call",
        )

    /** Whether the device has the hardware required by [toolName]. */
    fun isToolSupported(
        toolName: String,
        callingSupported: Boolean,
        messagingSupported: Boolean = true,
    ): Boolean = (callingSupported || toolName !in CALLING_TOOLS) && (messagingSupported || toolName != "send_sms")

    /** Param-level gates: permission -> (toolName -> paramNames). */
    val PARAMS_BY_PERMISSION: Map<OptionalToolPermission, Map<String, Set<String>>> =
        mapOf(
            OptionalToolPermission.CALLS to mapOf("send_sms" to setOf("account_id")),
            OptionalToolPermission.MICROPHONE to mapOf("save_camera_video" to setOf("audio")),
        )

    /** Tool names whose gating permission is NOT in [granted]. */
    fun toolsMissingPermission(granted: Set<OptionalToolPermission>): Set<String> =
        TOOLS_BY_PERMISSION
            .filterKeys { it !in granted }
            .values
            .flatten()
            .toSet()

    /** Params (toolName -> paramNames) whose gating permission is NOT in [granted]. */
    fun paramsMissingPermission(granted: Set<OptionalToolPermission>): Map<String, Set<String>> {
        val result = mutableMapOf<String, MutableSet<String>>()
        PARAMS_BY_PERMISSION.filterKeys { it !in granted }.values.forEach { toolParams ->
            toolParams.forEach { (tool, params) -> result.getOrPut(tool) { mutableSetOf() }.addAll(params) }
        }
        return result.mapValues { it.value.toSet() }
    }

    /** Reverse index: tool name -> gating permission. */
    private val TOOL_TO_PERMISSION: Map<String, OptionalToolPermission> =
        TOOLS_BY_PERMISSION.entries.flatMap { (perm, tools) -> tools.map { it to perm } }.toMap()

    /** Reverse index: (tool name, param name) -> gating permission. */
    private val PARAM_TO_PERMISSION: Map<Pair<String, String>, OptionalToolPermission> =
        PARAMS_BY_PERMISSION.entries
            .flatMap { (perm, tools) ->
                tools.entries.flatMap { (tool, params) -> params.map { (tool to it) to perm } }
            }.toMap()

    /** The optional permission gating [toolName], or null if the tool is not permission-gated. */
    fun permissionForTool(toolName: String): OptionalToolPermission? = TOOL_TO_PERMISSION[toolName]

    /** The optional permission gating [paramName] of [toolName], or null. */
    fun permissionForParam(
        toolName: String,
        paramName: String,
    ): OptionalToolPermission? = PARAM_TO_PERMISSION[toolName to paramName]

    /** Builds the granted-permission set from individual permission booleans (pure; unit-testable). */
    fun grantedPermissions(
        camera: Boolean,
        microphone: Boolean,
        location: Boolean,
        notificationListener: Boolean,
        contacts: Boolean,
        calls: Boolean,
        calendar: Boolean,
        appList: Boolean,
        sms: Boolean = false,
    ): Set<OptionalToolPermission> =
        buildSet {
            if (camera) add(OptionalToolPermission.CAMERA)
            if (microphone) add(OptionalToolPermission.MICROPHONE)
            if (location) add(OptionalToolPermission.LOCATION)
            if (notificationListener) add(OptionalToolPermission.NOTIFICATION_LISTENER)
            if (contacts) add(OptionalToolPermission.CONTACTS)
            if (calls) add(OptionalToolPermission.CALLS)
            if (calendar) add(OptionalToolPermission.CALENDAR)
            if (appList) add(OptionalToolPermission.APP_LIST)
            if (sms) add(OptionalToolPermission.SMS)
        }

    /**
     * Effective config for registration: stored denylist plus the tools/params whose optional
     * permission is not in [granted], plus [CALLING_TOOLS] when calling is not [callingSupported].
     * The stored [stored] instance is NOT mutated.
     */
    fun effectivePermissions(
        stored: ToolPermissionsConfig,
        granted: Set<OptionalToolPermission>,
        callingSupported: Boolean,
        messagingSupported: Boolean = true,
    ): ToolPermissionsConfig {
        val missingParams = paramsMissingPermission(granted)
        val mergedParams =
            (stored.disabledParams.keys + missingParams.keys).associateWith { tool ->
                stored.disabledParams[tool].orEmpty() + missingParams[tool].orEmpty()
            }
        val unsupported =
            (CALLING_TOOLS + "send_sms").filterNot { isToolSupported(it, callingSupported, messagingSupported) }
        return stored.copy(
            disabledTools = stored.disabledTools + toolsMissingPermission(granted) + unsupported,
            disabledParams = mergedParams,
        )
    }
}
