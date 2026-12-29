package com.danielealbano.androidremotecontrolmcp.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.danielealbano.androidremotecontrolmcp.ui.screens.ApprovalScreen
import com.danielealbano.androidremotecontrolmcp.ui.theme.AndroidRemoteControlMcpTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Hosts the on-device OAuth approval screen; launched from the approval notification. */
@AndroidEntryPoint
class ApprovalActivity : ComponentActivity() {
    @Inject
    lateinit var appScreens: AppScreens

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Going back from here to the main screen is no opening of the app (Auto-start on app open)
        appScreens.track(lifecycle) { isChangingConfigurations }
        setContent {
            AndroidRemoteControlMcpTheme {
                ApprovalScreen(onAllHandled = ::finish)
            }
        }
    }
}
