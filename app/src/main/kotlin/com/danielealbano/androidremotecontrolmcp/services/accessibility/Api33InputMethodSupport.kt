package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * API 33+ bridge for the natural-typing input method.
 *
 * `InputMethod` and the AccessibilityService's `onCreateInputMethod()` hook exist from Android 13
 * (API 33) only: the typing tools read the focused field through the `AccessibilityInputConnection`
 * this class's [McpInputMethod] exposes. [Api33InputMethodSupport] is referenced from
 * [McpAccessibilityService] only behind API level checks, so Android 12 never loads this class and
 * the legacy [LegacyTypeInputController] drives the same tools through AccessibilityNodeInfo instead.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
object Api33InputMethodSupport {
    @Volatile
    var inputMethod: McpInputMethod? = null
        private set

    /** Creates the service's input method, remembers it and returns it to the framework. */
    fun createAndAttach(service: AccessibilityService): InputMethod {
        val method = McpInputMethod(service)
        inputMethod = method
        return method
    }

    /** Drops the reference when the accessibility service is destroyed. */
    fun clear() {
        inputMethod = null
    }

    class McpInputMethod(
        service: AccessibilityService,
    ) : InputMethod(service)
}
