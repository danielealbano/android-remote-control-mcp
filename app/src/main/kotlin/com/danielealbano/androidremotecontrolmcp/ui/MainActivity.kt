package com.danielealbano.androidremotecontrolmcp.ui

import android.Manifest
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.danielealbano.androidremotecontrolmcp.services.update.UpdateCheckScheduler
import com.danielealbano.androidremotecontrolmcp.ui.screens.MainScreen
import com.danielealbano.androidremotecontrolmcp.ui.theme.AndroidRemoteControlMcpTheme
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.MainViewModel
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.RecentsUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var cameraPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var microphonePermissionLauncher: ActivityResultLauncher<String>
    private lateinit var locationPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var multiplePermissionsLauncher: ActivityResultLauncher<Array<String>>

    // The device's addresses also change while the app is visible (a VPN toggled from the quick settings, a new
    // Wi-Fi lease): the listener check follows every network while the activity is started. On the main thread,
    // where the view model is used
    private lateinit var networkChanges: NetworkChangeWatcher

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        networkChanges =
            NetworkChangeWatcher(getSystemService(ConnectivityManager::class.java), Handler(Looper.getMainLooper())) {
                viewModel.refreshListenerCheck()
            }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.hideFromRecents.collect { hide ->
                    updateExcludeFromRecents(hide)
                }
            }
        }

        notificationPermissionLauncher =
            registerForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { _ ->
                viewModel.refreshPermissionStatus(this)
            }

        cameraPermissionLauncher =
            registerForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { _ ->
                viewModel.refreshPermissionStatus(this)
            }

        microphonePermissionLauncher =
            registerForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { _ ->
                viewModel.refreshPermissionStatus(this)
            }

        locationPermissionLauncher =
            registerForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { _ ->
                viewModel.refreshPermissionStatus(this)
            }

        multiplePermissionsLauncher =
            registerForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) { _ ->
                viewModel.refreshPermissionStatus(this)
            }

        setContent {
            AndroidRemoteControlMcpTheme {
                MainScreen(
                    onRequestNotificationPermission = ::requestNotificationPermission,
                    onRequestCameraPermission = ::requestCameraPermission,
                    onRequestMicrophonePermission = ::requestMicrophonePermission,
                    onRequestLocationPermission = ::requestLocationPermission,
                    onRequestContactsPermission = ::requestContactsPermission,
                    onRequestCallsPermission = ::requestCallsPermission,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Opportunistic update check each time the app is brought to the foreground (throttled by
        // WorkManager's unique-work policy). Complements the periodic background check.
        UpdateCheckScheduler.checkOnOpen(this)
        networkChanges.start()
    }

    override fun onStop() {
        networkChanges.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionStatus(this)
        // The device's addresses may have changed meanwhile (the Specific IP must be one of them)
        viewModel.refreshListenerCheck()
    }
    // NOTE: No onPause() needed for broadcast receiver since we use StateFlow
    // for server status, which is collected in MainViewModel via viewModelScope.

    /**
     * Requests the POST_NOTIFICATIONS runtime permission.
     */
    private fun requestNotificationPermission() {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * Requests the CAMERA runtime permission.
     */
    private fun requestCameraPermission() {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    /**
     * Requests the RECORD_AUDIO runtime permission.
     */
    private fun requestMicrophonePermission() {
        microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun requestLocationPermission() {
        locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    /**
     * Requests READ_CONTACTS and WRITE_CONTACTS together, which Android shows as one dialog.
     */
    private fun requestContactsPermission() {
        multiplePermissionsLauncher.launch(
            arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS),
        )
    }

    /**
     * Requests the five Calls permissions together; Android shows a Phone dialog and a Call logs dialog.
     */
    private fun requestCallsPermission() {
        multiplePermissionsLauncher.launch(CallsPermissions.CALLS_PERMISSIONS.toTypedArray())
    }

    private fun updateExcludeFromRecents(hide: Boolean) {
        RecentsUtils.setExcludeFromRecents(this, hide)
    }
}
