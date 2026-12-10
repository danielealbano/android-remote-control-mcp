package com.danielealbano.androidremotecontrolmcp.services.intents

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import com.danielealbano.androidremotecontrolmcp.ui.screens.AboutLinks
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Tells the agent why Android refused an intent, from the [SecurityException] it threw: the permission the target
 * requires and whether the app lacks it by mistake (a bug to report), has not been granted it by the user, does not
 * request it, or can never hold it; or that the target is not exported, or the broadcast is reserved to the system.
 *
 * Only fixed texts and a permission Android itself knows reach the agent: the exception's own message, which carries
 * process and uid details, never does.
 */
class IntentDenialExplainer
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        /** The agent's error text for [error], or [fallback] when Android's message names no cause it can explain. */
        fun explain(
            error: SecurityException,
            fallback: String,
        ): String {
            val reason = error.message.orEmpty()
            return when {
                NOT_EXPORTED.containsMatchIn(reason) -> {
                    NOT_EXPORTED_TEXT
                }

                PROTECTED_BROADCAST.containsMatchIn(reason) -> {
                    PROTECTED_BROADCAST_TEXT
                }

                else -> {
                    PERMISSION
                        .find(reason)
                        ?.groupValues
                        ?.get(1)
                        ?.let(::explainPermission) ?: fallback
                }
            }
        }

        // Null for a permission Android does not know, or a case with nothing more to say than the fallback
        private fun explainPermission(permission: String): String? {
            val protection = protectionOf(permission) ?: return null
            val declared = permission in declaredPermissions()
            return when (protection) {
                PermissionInfo.PROTECTION_NORMAL -> {
                    if (declared) null else undeclaredText(permission)
                }

                PermissionInfo.PROTECTION_DANGEROUS -> {
                    when {
                        !declared -> unrequestedText(permission)
                        !granted(permission) -> notGrantedText(permission)
                        else -> null
                    }
                }

                else -> {
                    reservedText(permission)
                }
            }
        }

        private fun protectionOf(permission: String): Int? =
            try {
                context.packageManager.getPermissionInfo(permission, 0).protection
            } catch (e: PackageManager.NameNotFoundException) {
                Logger.w(TAG, "Unknown permission $permission in an intent denial", e)
                null
            }

        private fun declaredPermissions(): Set<String> =
            try {
                context.packageManager
                    .getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                    ).requestedPermissions
                    .orEmpty()
                    .toSet()
            } catch (e: PackageManager.NameNotFoundException) {
                Logger.w(TAG, "Cannot read the permissions this app declares", e)
                emptySet()
            }

        private fun granted(permission: String): Boolean {
            val state = context.checkSelfPermission(permission)
            return state == PackageManager.PERMISSION_GRANTED
        }

        companion object {
            private const val TAG = "MCP:IntentDenial"

            // "... requires <permission>" when starting an activity, "... without permission <permission>" a service
            private val PERMISSION = Regex("""(?:\brequires|\bwithout permission)\s+([A-Za-z]\w*(?:\.\w+)+)""")
            private val NOT_EXPORTED = Regex("""\bnot exported from\b""")
            private val PROTECTED_BROADCAST = Regex("""\bnot allowed to send broadcast\b""")

            internal const val NOT_EXPORTED_TEXT =
                "Permission denied: the target component is not exported, so only its own app can start it"
            internal const val PROTECTED_BROADCAST_TEXT =
                "Permission denied: Android lets only system apps send this broadcast"

            internal fun undeclaredText(permission: String) =
                "Permission denied: the target requires $permission, which Android Remote Control MCP does not " +
                    "declare. This is likely a bug in the app: please report it at ${AboutLinks.ISSUES_URL}"

            internal fun unrequestedText(permission: String) =
                "Permission denied: the target requires $permission, which Android Remote Control MCP does not " +
                    "request. If this intent is needed, ask for it at ${AboutLinks.ISSUES_URL}"

            internal fun notGrantedText(permission: String) =
                "Permission denied: the target requires $permission, which the user has not granted to Android " +
                    "Remote Control MCP. The user can grant it in the app's Settings, Permissions, or in Android's " +
                    "settings for the app"

            internal fun reservedText(permission: String) =
                "Permission denied: the target requires $permission, which Android grants only to system apps or " +
                    "to the app that defines it, so no other app can send this intent"
        }
    }
