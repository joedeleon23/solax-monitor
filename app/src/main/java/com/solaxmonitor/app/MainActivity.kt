package com.solaxmonitor.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.solaxmonitor.app.ui.SolaxMonitorApp
import com.solaxmonitor.app.ui.theme.SolaxMonitorTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SolaxMonitorTheme {
                SolaxMonitorApp()
            }
        }
    }
}
