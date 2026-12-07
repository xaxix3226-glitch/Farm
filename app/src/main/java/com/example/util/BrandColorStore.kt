package com.example.util

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/**
 * Persists up to 12 Brand Colors on the device so they appear in every caption colour row.
 */
object BrandColorStore {
    private const val PREFS_NAME = "clip_farm_brand_colors"
    private const val KEY_COLORS = "brand_colors_json"
    const val MAX_BRAND_COLORS = 12

    private val _brandColors = MutableStateFlow<List<Long>>(emptyList())
    val brandColors: StateFlow<List<Long>> = _brandColors.asStateFlow()

    @Volatile
    private var loaded = false

    fun getColors(context: Context): List<Long> {
        if (!loaded) {
            reload(context)
        }
        return _brandColors.value
    }

    fun reload(context: Context): List<Long> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_COLORS, null)
        val parsed = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { i -> arr.getLong(i) }.take(MAX_BRAND_COLORS)
            }.getOrDefault(emptyList())
        }
        loaded = true
        _brandColors.value = parsed
        return parsed
    }

    fun addColor(context: Context, argb: Long): Boolean {
        val normalized = (argb and 0x00FFFFFFL) or 0xFF000000L
        val current = getColors(context).toMutableList()
        if (current.any { (it and 0x00FFFFFFL) == (normalized and 0x00FFFFFFL) }) {
            return true
        }
        if (current.size >= MAX_BRAND_COLORS) {
            return false
        }
        current.add(normalized)
        save(context, current)
        return true
    }

    fun removeColor(context: Context, argb: Long) {
        val targetRgb = argb and 0x00FFFFFFL
        val updated = getColors(context).filterNot { (it and 0x00FFFFFFL) == targetRgb }
        save(context, updated)
    }

    private fun save(context: Context, colors: List<Long>) {
        val trimmed = colors.take(MAX_BRAND_COLORS)
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_COLORS, arr.toString())
            .apply()
        loaded = true
        _brandColors.value = trimmed
    }
}
