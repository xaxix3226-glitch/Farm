package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.ViewModelProvider
import com.example.domain.findclips.FindClipsWorker
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter

class MainActivity : ComponentActivity() {

    private val openFindClipsSignal = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppErrorReporter.init(applicationContext)
        handleLaunchIntent(intent)
        enableEdgeToEdge()
        setContent {
            ClipFarmTheme {
                ClipFarmApp(openFindClipsSignal = openFindClipsSignal.intValue)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        runCatching {
            val viewModel = ViewModelProvider(this)[MainViewModel::class.java]
            viewModel.clipPlayer.pause()
            viewModel.flushPersistenceSync()
        }
    }

    override fun onStop() {
        super.onStop()
        runCatching { ViewModelProvider(this)[MainViewModel::class.java].flushPersistenceSync() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(FindClipsWorker.EXTRA_OPEN_FIND_CLIPS, false) == true) {
            openFindClipsSignal.intValue++
            intent.removeExtra(FindClipsWorker.EXTRA_OPEN_FIND_CLIPS)
        }
    }
}

