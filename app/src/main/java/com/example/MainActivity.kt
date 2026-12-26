package com.example

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.core.AppContainer
import com.example.core.configureAppCheck
import com.example.services.SananForegroundService
import com.example.ui.SananApp
import com.example.ui.SananViewModel
import com.example.ui.theme.SananTheme

class MainActivity : ComponentActivity() {

    private lateinit var appContainer: AppContainer
    private lateinit var viewModel: SananViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // CRITICAL: Configure App Check with launch intent BEFORE Compose UI, ViewModels, or Firebase calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        appContainer = (application as SananApplication).container
        viewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SananViewModel(application, appContainer) as T
                }
            }
        )[SananViewModel::class.java]

        handleWakeIntent(intent)

        setContent {
            SananTheme {
                SananApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        appContainer.controller.isUiVisible = true
    }

    override fun onResume() {
        super.onResume()
        viewModel.restoreBackgroundListening()
    }

    override fun onStop() {
        appContainer.controller.isUiVisible = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(false)
            setTurnScreenOn(false)
        }
        super.onStop()
    }

    private fun handleWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(SananForegroundService.EXTRA_WAKE_VOICE, false) == true) {
            intent.removeExtra(SananForegroundService.EXTRA_WAKE_VOICE)
            // Only a wake request may appear over the lock screen, never a normal launch.
            enableLockScreenDisplay()
            viewModel.triggerLockScreenWakeListen()
        }
    }

    private fun enableLockScreenDisplay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }
}
