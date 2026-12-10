package com.danielealbano.androidremotecontrolmcp.services.intents

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import com.danielealbano.androidremotecontrolmcp.ui.screens.AboutLinks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("IntentDenialExplainer")
class IntentDenialExplainerTest {
    private val packageManager = mockk<PackageManager>()
    private val context = mockk<Context>()
    private val explainer = IntentDenialExplainer(context)

    @BeforeEach
    fun setUp() {
        every { context.packageManager } returns packageManager
        every { context.packageName } returns APP
        // PackageInfoFlags.of() is a stub returning null in JVM unit tests, so the flags matcher accepts null
        every { packageManager.getPackageInfo(APP, any<PackageManager.PackageInfoFlags>()) } returns
            PackageInfo().apply { requestedPermissions = arrayOf(DECLARED_NORMAL, DECLARED_RUNTIME) }
        every { packageManager.getPermissionInfo(any(), 0) } throws PackageManager.NameNotFoundException()
        permission(ALARM, PermissionInfo.PROTECTION_NORMAL)
        permission(DECLARED_NORMAL, PermissionInfo.PROTECTION_NORMAL)
        permission(DECLARED_RUNTIME, PermissionInfo.PROTECTION_DANGEROUS)
        permission(UNDECLARED_RUNTIME, PermissionInfo.PROTECTION_DANGEROUS)
        permission(SIGNATURE, PermissionInfo.PROTECTION_SIGNATURE)
        every { context.checkSelfPermission(DECLARED_RUNTIME) } returns PackageManager.PERMISSION_DENIED
    }

    @Test
    fun `a normal permission the app does not declare is a bug to report, named without Android's details`() {
        val text = explainer.explain(SecurityException(activityDenial(ALARM)), FALLBACK)

        assertEquals(IntentDenialExplainer.undeclaredText(ALARM), text)
        assertTrue(text.contains(AboutLinks.ISSUES_URL))
        assertFalse(text.contains("pid="))
    }

    @Test
    fun `a runtime permission the app declares but the user has not granted is to be granted`() {
        assertEquals(
            IntentDenialExplainer.notGrantedText(DECLARED_RUNTIME),
            explainer.explain(SecurityException(activityDenial(DECLARED_RUNTIME)), FALLBACK),
        )
    }

    @Test
    fun `a runtime permission the app does not request is a request to make`() {
        assertEquals(
            IntentDenialExplainer.unrequestedText(UNDECLARED_RUNTIME),
            explainer.explain(SecurityException(activityDenial(UNDECLARED_RUNTIME)), FALLBACK),
        )
    }

    @Test
    fun `a signature permission, named by a service denial, can never be held`() {
        val denial = "Not allowed to start service Intent { act=x cmp=a/.Sync } without permission $SIGNATURE"

        assertEquals(
            IntentDenialExplainer.reservedText(SIGNATURE),
            explainer.explain(SecurityException(denial), FALLBACK),
        )
    }

    @Test
    fun `a component that is not exported, and a broadcast only the system may send, have their own text`() {
        val notExported =
            "Permission Denial: starting Intent { cmp=a/.Internal } from ProcessRecord{1a2b 12345:$APP/u0a123} " +
                "(pid=12345, uid=10123) not exported from uid 10045"
        val protected =
            "Permission Denial: not allowed to send broadcast android.intent.action.BOOT_COMPLETED from pid=1"

        assertEquals(
            IntentDenialExplainer.NOT_EXPORTED_TEXT,
            explainer.explain(SecurityException(notExported), FALLBACK),
        )
        assertEquals(
            IntentDenialExplainer.PROTECTED_BROADCAST_TEXT,
            explainer.explain(SecurityException(protected), FALLBACK),
        )
    }

    @Test
    fun `a permission already held, unknown to Android, or no permission at all gives the fallback`() {
        every { context.checkSelfPermission(DECLARED_RUNTIME) } returns PackageManager.PERMISSION_GRANTED

        listOf(
            activityDenial(DECLARED_NORMAL),
            activityDenial(DECLARED_RUNTIME),
            activityDenial("com.example.permission.UNKNOWN"),
            "Internal android.app.ActivityThread detail",
            null,
        ).forEach { assertEquals(FALLBACK, explainer.explain(SecurityException(it), FALLBACK), it) }
    }

    private fun permission(
        name: String,
        protectionLevel: Int,
    ) {
        every { packageManager.getPermissionInfo(name, 0) } returns
            mockk<PermissionInfo> { every { protection } returns protectionLevel }
    }

    private fun activityDenial(permission: String) =
        "Permission Denial: starting Intent { act=android.intent.action.SET_ALARM flg=0x10000000 " +
            "cmp=com.google.android.deskclock/com.android.deskclock.HandleSetApiCalls (has extras) } " +
            "from ProcessRecord{1a2b 12345:$APP/u0a123} (pid=12345, uid=10123) requires $permission"

    private companion object {
        const val APP = "com.danielealbano.androidremotecontrolmcp"
        const val FALLBACK = "Permission denied: not allowed to start component"
        const val ALARM = "com.android.alarm.permission.SET_ALARM"
        const val DECLARED_NORMAL = "android.permission.KILL_BACKGROUND_PROCESSES"
        const val DECLARED_RUNTIME = "android.permission.CALL_PHONE"
        const val UNDECLARED_RUNTIME = "android.permission.READ_SMS"
        const val SIGNATURE = "android.permission.BIND_JOB_SERVICE"
    }
}
