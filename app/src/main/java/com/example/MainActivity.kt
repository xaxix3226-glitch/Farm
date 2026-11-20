package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.export.QueueWorker
import com.example.ui.ClipFarmApp
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.configureAppCheck

class MainActivity : ComponentActivity() {
    private var openQueueRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppErrorReporter.init(applicationContext)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        openQueueRequested = intent?.getBooleanExtra(QueueWorker.EXTRA_OPEN_QUEUE, false) == true
        setContent {
            ClipFarmTheme {
                ClipFarmApp(openQueueOnLaunch = openQueueRequested)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
        if (intent.getBooleanExtra(QueueWorker.EXTRA_OPEN_QUEUE, false)) {
            openQueueRequested = true
        }
    }
}
