package com.example.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.Window
import android.view.WindowManager

/**
 * Manages keeping the device screen awake while long exports run,
 * and reliably clearing the wake lock when export stops or screen leaves.
 */
object ScreenWakeController {

    fun setKeepScreenOn(view: View?, window: Window?, keepOn: Boolean) {
        view?.keepScreenOn = keepOn
        if (window != null) {
            if (keepOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    fun findActivityWindow(context: Context): Window? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) {
                return ctx.window
            }
            ctx = ctx.baseContext
        }
        return null
    }
}
