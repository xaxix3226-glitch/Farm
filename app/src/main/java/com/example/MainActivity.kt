package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.ClipFarmApp
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppErrorReporter.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            ClipFarmTheme {
                ClipFarmApp()
            }
        }
    }
}
