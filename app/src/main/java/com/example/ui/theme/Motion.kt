package com.example.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Motion tokens and system "Remove animations" helper.
 * Respects `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`.
 */
object AppMotion {
    const val WIZARD_SLIDE_MS = 200
    const val TAB_CROSSFADE_MS = 160
    const val SHEET_SLIDE_MS = 200

    fun areAnimationsEnabled(context: Context): Boolean {
        return try {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            )
            scale > 0f
        } catch (t: Throwable) {
            com.example.util.AppErrorReporter.report("AppMotion.areAnimationsEnabled", t, com.example.util.AppErrorSeverity.WARNING, showBanner = false)
            true
        }
    }

    @Composable
    fun rememberAnimationsEnabled(): Boolean {
        val context = LocalContext.current
        return remember(context) { areAnimationsEnabled(context) }
    }

    fun wizardEnter(forward: Boolean, animated: Boolean): EnterTransition {
        if (!animated) return EnterTransition.None
        return slideInHorizontally(
            animationSpec = tween(WIZARD_SLIDE_MS),
            initialOffsetX = { fullWidth -> if (forward) fullWidth else -fullWidth }
        ) + fadeIn(animationSpec = tween(WIZARD_SLIDE_MS))
    }

    fun wizardExit(forward: Boolean, animated: Boolean): ExitTransition {
        if (!animated) return ExitTransition.None
        return slideOutHorizontally(
            animationSpec = tween(WIZARD_SLIDE_MS),
            targetOffsetX = { fullWidth -> if (forward) -fullWidth / 3 else fullWidth / 3 }
        ) + fadeOut(animationSpec = tween(WIZARD_SLIDE_MS))
    }
}
