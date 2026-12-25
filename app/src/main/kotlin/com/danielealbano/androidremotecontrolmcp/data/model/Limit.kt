package com.danielealbano.androidremotecontrolmcp.data.model

/**
 * A cap the app enforces that is not an existing setting of its own: the app shows it on the Limits screen,
 * where it can be changed from its [defaultValue] or switched to unlimited.
 *
 * [key] is the preference that stores the value and the ADB_CONFIGURE extra that sets it; the boolean
 * `<key>_unlimited` preference and extra switch the limit to unlimited. [min] is the lowest value a finite
 * limit accepts; a finite value has no upper bound, only the unlimited switch lifts the cap.
 */
@Suppress("MagicNumber")
enum class Limit(
    val key: String,
    val defaultValue: Int,
    val min: Int,
) {
    /** Rows or lines per page: `list_files`, `read_file`, contacts, calendar events, call log and SMS list. */
    PAGE_SIZE("page_size_limit", 200, 1),
    CALENDAR_SEARCH_WINDOW_DAYS("calendar_search_window_days", 366, 1),
    SMS_BODY_CHARS("sms_body_max_chars", 1600, 1),
    SMS_WAIT_SECONDS("sms_send_wait_seconds", 60, 0),
    NOTIFICATION_SNOOZE_DAYS("notification_snooze_max_days", 7, 1),
    NOTIFICATION_REPLY_CHARS("notification_reply_max_chars", 10_000, 1),
    TEXT_INPUT_CHARS("text_input_max_chars", 2_000, 1),
    TEXT_SEARCH_CHARS("text_search_max_chars", 10_000, 1),
    TYPING_SPEED_MS("typing_speed_max_ms", 5_000, 1),
    GESTURE_DURATION_SECONDS("gesture_max_duration_seconds", 60, 1),
    GESTURE_PATHS("gesture_max_paths", 10, 1),
    GESTURE_POINTS_PER_PATH("gesture_max_points_per_path", 100, 1),
    SCROLL_VARIANCE_PERCENT("scroll_variance_max_percent", 20, 0),
    SCROLL_TO_NODE_ATTEMPTS("scroll_to_node_max_attempts", 5, 1),
    WAIT_TIMEOUT_SECONDS("wait_timeout_max_seconds", 30, 1),
    NODE_SCREENSHOT_IDS("node_screenshot_max_ids", 100, 1),
    SCREENSHOT_PIXELS("screenshot_max_pixels", 700, 1),
    CAMERA_VIDEO_SECONDS("camera_video_max_seconds", 30, 1),
    CAMERA_INLINE_WIDTH("camera_inline_max_width", 1920, 1),
    CAMERA_INLINE_HEIGHT("camera_inline_max_height", 1080, 1),
    SHELL_SCRIPT_BYTES("shell_script_max_bytes", 100_000, 1),
    SHELL_JUSTIFICATION_CHARS("shell_justification_max_chars", 1_000, 1),
    SHARE_LINK_COUNT("share_link_max_count", 20, 1),
    SHARE_LINK_TOTAL_MB("share_link_max_total_mb", 64, 1),
    SHARE_LINK_TTL_MINUTES("share_link_ttl_minutes", 60, 1),
    SHARED_INBOX_ITEMS("shared_inbox_max_items", 5, 1),
    SHARED_INBOX_TOTAL_MB("shared_inbox_max_total_mb", 50, 1),
    SHARED_INBOX_FILE_MB("shared_inbox_max_file_mb", 10, 1),
    SHARED_INBOX_TTL_MINUTES("shared_inbox_ttl_minutes", 60, 1),
    LOCATION_FRESH_FIX_SECONDS("location_fresh_fix_seconds", 10, 1),
    ;

    /** The boolean preference and ADB_CONFIGURE extra that switch this limit to unlimited. */
    val unlimitedKey: String get() = "${key}_unlimited"

    /** Whether [value] is a valid finite value of this limit. */
    fun isValid(value: Int): Boolean = value >= min
}

/**
 * The [Limit] values read from the settings. A limit missing from [values] keeps its [Limit.defaultValue]; a limit
 * in [unlimited] is unlimited regardless of its stored value, which stays for when the switch is turned off.
 */
data class LimitsConfig(
    val values: Map<Limit, Int> = emptyMap(),
    val unlimited: Set<Limit> = emptySet(),
) {
    /** The value of [limit], or null when it is unlimited. */
    fun limit(limit: Limit): Int? = if (limit in unlimited) null else values[limit] ?: limit.defaultValue

    /** Whether [limit] is unlimited. */
    fun isUnlimited(limit: Limit): Boolean = limit in unlimited
}
