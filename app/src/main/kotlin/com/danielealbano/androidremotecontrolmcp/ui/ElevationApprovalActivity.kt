package com.danielealbano.androidremotecontrolmcp.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.danielealbano.androidremotecontrolmcp.services.shell.approval.ElevationApprovalIntents
import com.danielealbano.androidremotecontrolmcp.ui.screens.ElevationApprovalScreen
import com.danielealbano.androidremotecontrolmcp.ui.theme.AndroidRemoteControlMcpTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class ElevationApprovalActivity : ComponentActivity() {
    @Inject
    lateinit var appScreens: AppScreens

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Going back from here to the main screen is no opening of the app (Auto-start on app open)
        appScreens.track(lifecycle) { isChangingConfigurations }
        val requestId = intent.getIntExtra(ElevationApprovalIntents.EXTRA_REQUEST_ID, 0)
        setContent {
            AndroidRemoteControlMcpTheme {
                ElevationApprovalScreen(requestId = requestId, onDone = ::finish)
            }
        }
    }
}
