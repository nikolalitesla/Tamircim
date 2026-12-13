package com.tamircim.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.tamircim.app.ui.TamircimApp
import com.tamircim.app.ui.theme.TamircimTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TamircimTheme {
                TamircimApp()
            }
        }
    }
}
