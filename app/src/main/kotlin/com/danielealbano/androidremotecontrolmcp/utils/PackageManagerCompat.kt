package com.danielealbano.androidremotecontrolmcp.utils

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build

/**
 * [PackageManager] lookups across API levels. Android 13 (API 33) added `ResolveInfoFlags`,
 * `PackageInfoFlags` and `ApplicationInfoFlags` overloads of `queryIntentActivities`,
 * `resolveActivity`, `getPackageInfo`, `getApplicationInfo` and `getPackageUid`; Android 12 and
 * below take the older int flags overloads, which are deprecated from API 33.
 *
 * The `sdkInt` parameter defaults to [Build.VERSION.SDK_INT] and exists so JVM tests can run both
 * branches (`Build.VERSION.SDK_INT` is 0 on the JVM); Android lint cannot see the branch through the
 * parameter, and both branches are covered by `PackageManagerCompatTest`.
 */
@Suppress("DEPRECATION")
@SuppressLint("NewApi")
internal fun PackageManager.queryIntentActivitiesCompat(
    intent: Intent,
    flags: Int,
    sdkInt: Int = Build.VERSION.SDK_INT,
): List<ResolveInfo> =
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
    } else {
        queryIntentActivities(intent, flags)
    }

/** [PackageManager.resolveActivity] across API levels; see [queryIntentActivitiesCompat]. */
@Suppress("DEPRECATION")
@SuppressLint("NewApi")
internal fun PackageManager.resolveActivityCompat(
    intent: Intent,
    flags: Int,
    sdkInt: Int = Build.VERSION.SDK_INT,
): ResolveInfo? =
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        resolveActivity(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
    } else {
        resolveActivity(intent, flags)
    }

/** [PackageManager.getPackageInfo] across API levels; see [queryIntentActivitiesCompat]. */
@Suppress("DEPRECATION")
@SuppressLint("NewApi")
internal fun PackageManager.getPackageInfoCompat(
    packageName: String,
    flags: Int,
    sdkInt: Int = Build.VERSION.SDK_INT,
): PackageInfo =
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
        getPackageInfo(packageName, flags)
    }

/** [PackageManager.getApplicationInfo] across API levels; see [queryIntentActivitiesCompat]. */
@Suppress("DEPRECATION")
@SuppressLint("NewApi")
internal fun PackageManager.getApplicationInfoCompat(
    packageName: String,
    flags: Int,
    sdkInt: Int = Build.VERSION.SDK_INT,
): ApplicationInfo =
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(flags.toLong()))
    } else {
        getApplicationInfo(packageName, flags)
    }

/** [PackageManager.getPackageUid] across API levels; see [queryIntentActivitiesCompat]. */
@Suppress("DEPRECATION")
@SuppressLint("NewApi")
internal fun PackageManager.getPackageUidCompat(
    packageName: String,
    flags: Int,
    sdkInt: Int = Build.VERSION.SDK_INT,
): Int =
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        getPackageUid(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
        getPackageUid(packageName, flags)
    }
