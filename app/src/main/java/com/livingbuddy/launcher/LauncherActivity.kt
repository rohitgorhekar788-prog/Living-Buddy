package com.livingbuddy.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

class LauncherActivity : ComponentActivity() {
    private val vm: LauncherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // A launcher never closes; Back just dismisses overlays.
                when {
                    vm.panelOpen -> vm.panelOpen = false
                    vm.chatTarget != null -> vm.chatTarget = null
                    vm.menuTarget != null -> vm.menuTarget = null
                }
            }
        })
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                LauncherScreen(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshApps()
        vm.setHomeVisible(true)      // buddies appear / resume
    }

    override fun onPause() {
        vm.setHomeVisible(false)     // buddies disappear, render loop stops, speech stops
        super.onPause()
    }
}
