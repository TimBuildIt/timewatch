package com.timewatch.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.timewatch.app.ui.MainScreen
import com.timewatch.app.ui.theme.TimewatchTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TimewatchApp).container
        setContent {
            TimewatchTheme {
                MainScreen(messages = container.messages)
            }
        }
    }
}
