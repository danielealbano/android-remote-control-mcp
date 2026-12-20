package com.danielealbano.androidremotecontrolmcp.mcp.tools

import androidx.annotation.StringRes
import com.danielealbano.androidremotecontrolmcp.R

// The MCP tools as Settings, MCP Tools lists them, with their names in the user's language, which the tool-call
// overlay describes using a separate action text

internal data class ParamEntry(
    val paramName: String,
    @StringRes val displayName: Int,
)

internal data class ToolEntry(
    val toolName: String,
    @StringRes val displayName: Int,
    @StringRes val actionText: Int,
    val params: List<ParamEntry> = emptyList(),
)

internal data class ToolCategory(
    @StringRes val header: Int,
    val tools: List<ToolEntry>,
)

/** The name Settings, MCP Tools shows for the tool [toolName], or null for a tool it does not list. */
@StringRes
internal fun toolDisplayNameRes(toolName: String): Int? = TOOL_DISPLAY_NAMES[toolName]

/** The action shown in the banner for a registered tool. */
@StringRes
internal fun toolActionTextRes(toolName: String): Int? = TOOL_ACTION_TEXTS[toolName]

private val TOOL_ACTION_TEXTS: Map<String, Int> by lazy {
    ALL_TOOL_CATEGORIES.flatMap { it.tools }.associate { it.toolName to it.actionText }
}

private val TOOL_DISPLAY_NAMES: Map<String, Int> by lazy {
    ALL_TOOL_CATEGORIES.flatMap { it.tools }.associate { it.toolName to it.displayName }
}

internal val ALL_TOOL_CATEGORIES: List<ToolCategory> =
    listOf(
        ToolCategory(
            R.string.mcp_tools_category_screen,
            listOf(
                ToolEntry(
                    "get_screen_state",
                    R.string.mcp_tool_get_screen_state,
                    R.string.tool_call_action_read_screen,
                    listOf(ParamEntry("include_screenshot", R.string.mcp_tool_param_include_screenshot)),
                ),
                ToolEntry(
                    "get_node_screenshots",
                    R.string.mcp_tool_get_node_screenshots,
                    R.string.tool_call_action_screenshot,
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_system,
            listOf(
                ToolEntry("press_back", R.string.mcp_tool_press_back, R.string.tool_call_action_press_back),
                ToolEntry("press_home", R.string.mcp_tool_press_home, R.string.tool_call_action_press_home),
                ToolEntry("press_recents", R.string.mcp_tool_press_recents, R.string.tool_call_action_press_recents),
                ToolEntry(
                    "open_notifications",
                    R.string.mcp_tool_open_notifications,
                    R.string.tool_call_action_open_notifications,
                ),
                ToolEntry(
                    "open_quick_settings",
                    R.string.mcp_tool_open_quick_settings,
                    R.string.tool_call_action_open_quick_settings,
                ),
                ToolEntry("lock_screen", R.string.mcp_tool_lock_screen, R.string.tool_call_action_lock_screen),
                ToolEntry("wake_screen", R.string.mcp_tool_wake_screen, R.string.tool_call_action_wake_screen),
                ToolEntry(
                    "dismiss_keyboard",
                    R.string.mcp_tool_dismiss_keyboard,
                    R.string.tool_call_action_dismiss_keyboard,
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_touch,
            listOf(
                ToolEntry("tap", R.string.mcp_tool_tap, R.string.tool_call_action_tap),
                ToolEntry("long_press", R.string.mcp_tool_long_press, R.string.tool_call_action_long_press),
                ToolEntry("double_tap", R.string.mcp_tool_double_tap, R.string.tool_call_action_double_tap),
                ToolEntry("swipe", R.string.mcp_tool_swipe, R.string.tool_call_action_swipe),
                ToolEntry("scroll", R.string.mcp_tool_scroll, R.string.tool_call_action_scroll),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_gestures,
            listOf(
                ToolEntry("pinch", R.string.mcp_tool_pinch, R.string.tool_call_action_pinch),
                ToolEntry("custom_gesture", R.string.mcp_tool_custom_gesture, R.string.tool_call_action_custom_gesture),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_node_actions,
            listOf(
                ToolEntry("find_nodes", R.string.mcp_tool_find_nodes, R.string.tool_call_action_find_nodes),
                ToolEntry("click_node", R.string.mcp_tool_click_node, R.string.tool_call_action_click_node),
                ToolEntry(
                    "long_click_node",
                    R.string.mcp_tool_long_click_node,
                    R.string.tool_call_action_long_click_node,
                ),
                ToolEntry(
                    "perform_node_action",
                    R.string.mcp_tool_perform_node_action,
                    R.string.tool_call_action_perform_node_action,
                ),
                ToolEntry("tap_node", R.string.mcp_tool_tap_node, R.string.tool_call_action_tap),
                ToolEntry("scroll_to_node", R.string.mcp_tool_scroll_to_node, R.string.tool_call_action_scroll_to_node),
                ToolEntry("scroll_node", R.string.mcp_tool_scroll_node, R.string.tool_call_action_scroll_node),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_text_input,
            listOf(
                ToolEntry(
                    "type_append_text",
                    R.string.mcp_tool_type_append_text,
                    R.string.tool_call_action_type_append_text,
                ),
                ToolEntry(
                    "type_insert_text",
                    R.string.mcp_tool_type_insert_text,
                    R.string.tool_call_action_type_insert_text,
                ),
                ToolEntry(
                    "type_replace_text",
                    R.string.mcp_tool_type_replace_text,
                    R.string.tool_call_action_type_replace_text,
                ),
                ToolEntry(
                    "type_clear_text",
                    R.string.mcp_tool_type_clear_text,
                    R.string.tool_call_action_type_clear_text,
                ),
                ToolEntry("press_key", R.string.mcp_tool_press_key, R.string.tool_call_action_press_key),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_utility,
            listOf(
                ToolEntry("get_clipboard", R.string.mcp_tool_get_clipboard, R.string.tool_call_action_get_clipboard),
                ToolEntry("set_clipboard", R.string.mcp_tool_set_clipboard, R.string.tool_call_action_set_clipboard),
                ToolEntry("wait_for_node", R.string.mcp_tool_wait_for_node, R.string.tool_call_action_wait_for_node),
                ToolEntry("wait_for_idle", R.string.mcp_tool_wait_for_idle, R.string.tool_call_action_wait_for_idle),
                ToolEntry(
                    "get_node_details",
                    R.string.mcp_tool_get_node_details,
                    R.string.tool_call_action_get_node_details,
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_file_operations,
            listOf(
                ToolEntry(
                    "list_storage_locations",
                    R.string.mcp_tool_list_storage_locations,
                    R.string.tool_call_action_list_storage_locations,
                ),
                ToolEntry("list_files", R.string.mcp_tool_list_files, R.string.tool_call_action_list_files),
                ToolEntry("read_file", R.string.mcp_tool_read_file, R.string.tool_call_action_read_file),
                ToolEntry("write_file", R.string.mcp_tool_write_file, R.string.tool_call_action_write_file),
                ToolEntry("append_file", R.string.mcp_tool_append_file, R.string.tool_call_action_append_file),
                ToolEntry("file_replace", R.string.mcp_tool_file_replace, R.string.tool_call_action_file_replace),
                ToolEntry(
                    "download_from_url",
                    R.string.mcp_tool_download_from_url,
                    R.string.tool_call_action_download_from_url,
                ),
                ToolEntry("delete_file", R.string.mcp_tool_delete_file, R.string.tool_call_action_delete_file),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_app_management,
            listOf(
                ToolEntry("open_app", R.string.mcp_tool_open_app, R.string.tool_call_action_open_app),
                ToolEntry("list_apps", R.string.mcp_tool_list_apps, R.string.tool_call_action_list_apps),
                ToolEntry("close_app", R.string.mcp_tool_close_app, R.string.tool_call_action_close_app),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_camera,
            listOf(
                ToolEntry("list_cameras", R.string.mcp_tool_list_cameras, R.string.tool_call_action_list_cameras),
                ToolEntry(
                    "list_camera_photo_resolutions",
                    R.string.mcp_tool_list_camera_photo_resolutions,
                    R.string.tool_call_action_list_camera_photo_resolutions,
                ),
                ToolEntry(
                    "list_camera_video_resolutions",
                    R.string.mcp_tool_list_camera_video_resolutions,
                    R.string.tool_call_action_list_camera_video_resolutions,
                ),
                ToolEntry(
                    "take_camera_photo",
                    R.string.mcp_tool_take_camera_photo,
                    R.string.tool_call_action_take_camera_photo,
                ),
                ToolEntry(
                    "save_camera_photo",
                    R.string.mcp_tool_save_camera_photo,
                    R.string.tool_call_action_save_camera_photo,
                ),
                ToolEntry(
                    "save_camera_video",
                    R.string.mcp_tool_save_camera_video,
                    R.string.tool_call_action_save_camera_video,
                    listOf(ParamEntry("audio", R.string.mcp_tool_param_audio)),
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_intent,
            listOf(
                ToolEntry("send_intent", R.string.mcp_tool_send_intent, R.string.tool_call_action_send_intent),
                ToolEntry("open_uri", R.string.mcp_tool_open_uri, R.string.tool_call_action_open_uri),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_notifications,
            listOf(
                ToolEntry(
                    "notification_list",
                    R.string.mcp_tool_notification_list,
                    R.string.tool_call_action_notification_list,
                ),
                ToolEntry(
                    "notification_open",
                    R.string.mcp_tool_notification_open,
                    R.string.tool_call_action_notification_open,
                ),
                ToolEntry(
                    "notification_dismiss",
                    R.string.mcp_tool_notification_dismiss,
                    R.string.tool_call_action_notification_dismiss,
                ),
                ToolEntry(
                    "notification_snooze",
                    R.string.mcp_tool_notification_snooze,
                    R.string.tool_call_action_notification_snooze,
                ),
                ToolEntry(
                    "notification_action",
                    R.string.mcp_tool_notification_action,
                    R.string.tool_call_action_notification_action,
                ),
                ToolEntry(
                    "notification_reply",
                    R.string.mcp_tool_notification_reply,
                    R.string.tool_call_action_notification_reply,
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_location,
            listOf(
                ToolEntry(
                    "get_location",
                    R.string.mcp_tool_get_location,
                    R.string.tool_call_action_get_location,
                    listOf(ParamEntry("fresh_fix", R.string.mcp_tool_param_fresh_fix)),
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_sharing,
            listOf(
                ToolEntry(
                    "get_shared_content",
                    R.string.mcp_tool_get_shared_content,
                    R.string.tool_call_action_get_shared_content,
                ),
                ToolEntry(
                    "share_file_via_web",
                    R.string.mcp_tool_share_file_via_web,
                    R.string.tool_call_action_share_file_via_web,
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_shell,
            listOf(
                ToolEntry("shell_exec", R.string.mcp_tool_shell_exec, R.string.tool_call_action_shell_exec),
                ToolEntry("shell_start", R.string.mcp_tool_shell_start, R.string.tool_call_action_shell_start),
                ToolEntry("shell_output", R.string.mcp_tool_shell_output, R.string.tool_call_action_shell_output),
                ToolEntry("shell_kill", R.string.mcp_tool_shell_kill, R.string.tool_call_action_shell_kill),
                ToolEntry("shell_list", R.string.mcp_tool_shell_list, R.string.tool_call_action_shell_list),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_contacts,
            listOf(
                ToolEntry(
                    "list_contact_accounts",
                    R.string.mcp_tool_list_contact_accounts,
                    R.string.tool_call_action_list_contact_accounts,
                ),
                ToolEntry(
                    "search_contacts",
                    R.string.mcp_tool_search_contacts,
                    R.string.tool_call_action_search_contacts,
                ),
                ToolEntry("get_contact", R.string.mcp_tool_get_contact, R.string.tool_call_action_get_contact),
                ToolEntry("create_contact", R.string.mcp_tool_create_contact, R.string.tool_call_action_create_contact),
                ToolEntry("update_contact", R.string.mcp_tool_update_contact, R.string.tool_call_action_update_contact),
                ToolEntry("delete_contact", R.string.mcp_tool_delete_contact, R.string.tool_call_action_delete_contact),
                ToolEntry(
                    "list_contact_groups",
                    R.string.mcp_tool_list_contact_groups,
                    R.string.tool_call_action_list_contact_groups,
                ),
                ToolEntry(
                    "create_contact_group",
                    R.string.mcp_tool_create_contact_group,
                    R.string.tool_call_action_create_contact_group,
                ),
                ToolEntry(
                    "rename_contact_group",
                    R.string.mcp_tool_rename_contact_group,
                    R.string.tool_call_action_rename_contact_group,
                ),
                ToolEntry(
                    "delete_contact_group",
                    R.string.mcp_tool_delete_contact_group,
                    R.string.tool_call_action_delete_contact_group,
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_calls,
            listOf(
                ToolEntry(
                    "list_phone_accounts",
                    R.string.mcp_tool_list_phone_accounts,
                    R.string.tool_call_action_list_phone_accounts,
                ),
                ToolEntry(
                    "get_sim_phone_numbers",
                    R.string.mcp_tool_get_sim_phone_numbers,
                    R.string.tool_call_action_get_sim_phone_numbers,
                ),
                ToolEntry("get_call_state", R.string.mcp_tool_get_call_state, R.string.tool_call_action_get_call_state),
                ToolEntry("place_call", R.string.mcp_tool_place_call, R.string.tool_call_action_place_call),
                ToolEntry("answer_call", R.string.mcp_tool_answer_call, R.string.tool_call_action_answer_call),
                ToolEntry("reject_call", R.string.mcp_tool_reject_call, R.string.tool_call_action_reject_call),
                ToolEntry("end_call", R.string.mcp_tool_end_call, R.string.tool_call_action_end_call),
                ToolEntry(
                    "search_call_log",
                    R.string.mcp_tool_search_call_log,
                    R.string.tool_call_action_search_call_log,
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_sms,
            listOf(
                ToolEntry("list_sms", R.string.mcp_tool_list_sms, R.string.tool_call_action_list_sms),
                ToolEntry("peek_sms", R.string.mcp_tool_peek_sms, R.string.tool_call_action_peek_sms),
                ToolEntry(
                    "send_sms",
                    R.string.mcp_tool_send_sms,
                    R.string.tool_call_action_send_sms,
                    listOf(ParamEntry("account_id", R.string.mcp_tool_param_sms_account)),
                ),
            ),
        ),
        ToolCategory(
            R.string.mcp_tools_category_calendar,
            listOf(
                ToolEntry("list_calendars", R.string.mcp_tool_list_calendars, R.string.tool_call_action_list_calendars),
                ToolEntry(
                    "create_calendar",
                    R.string.mcp_tool_create_calendar,
                    R.string.tool_call_action_create_calendar,
                ),
                ToolEntry(
                    "update_calendar",
                    R.string.mcp_tool_update_calendar,
                    R.string.tool_call_action_update_calendar,
                ),
                ToolEntry(
                    "delete_calendar",
                    R.string.mcp_tool_delete_calendar,
                    R.string.tool_call_action_delete_calendar,
                ),
                ToolEntry(
                    "search_calendar_events",
                    R.string.mcp_tool_search_calendar_events,
                    R.string.tool_call_action_search_calendar_events,
                ),
                ToolEntry(
                    "get_calendar_event",
                    R.string.mcp_tool_get_calendar_event,
                    R.string.tool_call_action_get_calendar_event,
                ),
                ToolEntry(
                    "create_calendar_event",
                    R.string.mcp_tool_create_calendar_event,
                    R.string.tool_call_action_create_calendar_event,
                ),
                ToolEntry(
                    "update_calendar_event",
                    R.string.mcp_tool_update_calendar_event,
                    R.string.tool_call_action_update_calendar_event,
                ),
                ToolEntry(
                    "delete_calendar_event",
                    R.string.mcp_tool_delete_calendar_event,
                    R.string.tool_call_action_delete_calendar_event,
                ),
                ToolEntry(
                    "respond_to_calendar_event",
                    R.string.mcp_tool_respond_to_calendar_event,
                    R.string.tool_call_action_respond_to_calendar_event,
                ),
            ),
        ),
    )
