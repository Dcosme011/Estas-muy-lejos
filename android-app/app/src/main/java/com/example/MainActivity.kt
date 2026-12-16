package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notifications.AppForegroundState
import com.example.notifications.VaultNotificationHelper
import com.example.ui.VaultViewModel
import com.example.ui.screens.MainVaultRoute
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {

    private val viewModel: VaultViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleNotificationIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            MyApplicationTheme(neglectLevel = state.effectiveNeglectLevel) {
                MainVaultRoute(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        AppForegroundState.isForeground.set(true)
        VaultNotificationHelper.cancelAll(applicationContext)
        viewModel.setForegroundVisible(true)
    }

    override fun onPause() {
        super.onPause()
        AppForegroundState.isForeground.set(false)
        viewModel.setForegroundVisible(false)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val targetTab = intent?.getStringExtra(VaultNotificationHelper.EXTRA_TARGET_TAB)
        if (!targetTab.isNullOrBlank()) {
            viewModel.navigateFromNotificationTab(targetTab)
        }
    }
}
