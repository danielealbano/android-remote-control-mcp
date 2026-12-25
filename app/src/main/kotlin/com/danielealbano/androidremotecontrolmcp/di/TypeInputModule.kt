package com.danielealbano.androidremotecontrolmcp.di

import android.os.Build
import androidx.annotation.RequiresApi
import com.danielealbano.androidremotecontrolmcp.services.accessibility.AccessibilityServiceProvider
import com.danielealbano.androidremotecontrolmcp.services.accessibility.LegacyTypeInputController
import com.danielealbano.androidremotecontrolmcp.services.accessibility.TypeInputController
import com.danielealbano.androidremotecontrolmcp.services.accessibility.TypeInputControllerImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Picks the [TypeInputController] the running Android version supports: the AccessibilityService
 * InputConnection on Android 13+, the AccessibilityNodeInfo fallback on Android 12 and below.
 */
@Module
@InstallIn(SingletonComponent::class)
object TypeInputModule {
    @Provides
    @Singleton
    fun provideTypeInputController(accessibilityServiceProvider: AccessibilityServiceProvider): TypeInputController =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            api33TypeInputController()
        } else {
            LegacyTypeInputController(accessibilityServiceProvider)
        }

    /**
     * Kept in its own [RequiresApi] function, defined in the API 33+ branch of
     * [provideTypeInputController], so Android 12 never reaches the class.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun api33TypeInputController(): TypeInputController = TypeInputControllerImpl()
}
