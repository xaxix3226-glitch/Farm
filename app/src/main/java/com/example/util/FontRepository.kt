package com.example.util

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import androidx.core.content.res.ResourcesCompat
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

enum class FontSource {
    BUNDLED,
    IMPORTED
}

enum class FontCategory(val label: String) {
    ALL("All"),
    CLEAN("Clean"),
    IMPACT("Impact"),
    PLAYFUL("Playful"),
    MY_FONTS("My Fonts")
}

data class FontItem(
    val id: String,
    val displayName: String,
    val source: FontSource,
    val category: FontCategory,
    val resName: String? = null,
    val filePath: String? = null
)

/**
 * Single source of truth for fonts in Clip Farm.
 * All caption drawing, previews, and editors get typefaces ONLY through resolve().
 * Resolving never crashes and always falls back to Typeface.DEFAULT_BOLD.
 */
object FontRepository {

    private const val TAG = "FontRepository"
    private const val PREFS_NAME = "clip_farm_font_prefs"
    private const val KEY_HIDDEN_FONTS = "hidden_fonts"
    private const val KEY_IMPORTED_FONTS = "imported_fonts_json"
    private const val MAX_FONT_FILE_BYTES = 10 * 1024 * 1024L // 10MB limit

    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    // StateFlow to notify UI when fonts are hidden, restored, imported, or deleted
    private val _fontsUpdateFlow = MutableStateFlow(System.currentTimeMillis())
    val fontsUpdateFlow: StateFlow<Long> = _fontsUpdateFlow.asStateFlow()

    // 15 Built-in Bundled Fonts (OFL)
    val BUNDLED_FONTS: List<FontItem> = listOf(
        // Clean (9)
        FontItem("montserrat_extrabold", "Montserrat ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "montserrat_extrabold"),
        FontItem("poppins_bold", "Poppins Bold", FontSource.BUNDLED, FontCategory.CLEAN, "poppins_bold"),
        FontItem("inter_bold", "Inter Bold", FontSource.BUNDLED, FontCategory.CLEAN, "inter_bold"),
        FontItem("inter_medium", "Inter Medium", FontSource.BUNDLED, FontCategory.CLEAN, "inter_medium"),
        FontItem("dm_sans_bold", "DM Sans Bold", FontSource.BUNDLED, FontCategory.CLEAN, "dm_sans_bold"),
        FontItem("open_sans_bold", "Open Sans Bold", FontSource.BUNDLED, FontCategory.CLEAN, "open_sans_bold"),
        FontItem("roboto_bold", "Roboto Bold", FontSource.BUNDLED, FontCategory.CLEAN, "roboto_bold"),
        FontItem("figtree_extrabold", "Figtree ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "figtree_extrabold"),
        FontItem("raleway_extrabold", "Raleway ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "raleway_extrabold"),
        FontItem("playfair_display_bold", "Playfair Display Bold", FontSource.BUNDLED, FontCategory.CLEAN, "playfair_display_bold"),
        FontItem("playfair_display_bold_italic", "Playfair Display Bold Italic", FontSource.BUNDLED, FontCategory.CLEAN, "playfair_display_bold_italic"),

        // Impact (6)
        FontItem("bebas_neue_regular", "Bebas Neue", FontSource.BUNDLED, FontCategory.IMPACT, "bebas_neue_regular"),
        FontItem("anton_regular", "Anton", FontSource.BUNDLED, FontCategory.IMPACT, "anton_regular"),
        FontItem("oswald_bold", "Oswald Bold", FontSource.BUNDLED, FontCategory.IMPACT, "oswald_bold"),
        FontItem("barlow_condensed_bold", "Barlow Condensed Bold", FontSource.BUNDLED, FontCategory.IMPACT, "barlow_condensed_bold"),
        FontItem("league_spartan_bold", "League Spartan Bold", FontSource.BUNDLED, FontCategory.IMPACT, "league_spartan_bold"),
        FontItem("archivo_black_regular", "Archivo Black", FontSource.BUNDLED, FontCategory.IMPACT, "archivo_black_regular"),

        // Playful (7)
        FontItem("fredoka_bold", "Fredoka Bold", FontSource.BUNDLED, FontCategory.PLAYFUL, "fredoka_bold"),
        FontItem("baloo2_extrabold", "Baloo 2 ExtraBold", FontSource.BUNDLED, FontCategory.PLAYFUL, "baloo2_extrabold"),
        FontItem("lilita_one_regular", "Lilita One", FontSource.BUNDLED, FontCategory.PLAYFUL, "lilita_one_regular"),
        FontItem("luckiest_guy_regular", "Luckiest Guy", FontSource.BUNDLED, FontCategory.PLAYFUL, "luckiest_guy_regular"),
        FontItem("bangers_regular", "Bangers", FontSource.BUNDLED, FontCategory.PLAYFUL, "bangers_regular"),
        FontItem("nunito_extrabold", "Nunito ExtraBold", FontSource.BUNDLED, FontCategory.PLAYFUL, "nunito_extrabold"),
        FontItem("permanent_marker_regular", "Permanent Marker", FontSource.BUNDLED, FontCategory.PLAYFUL, "permanent_marker_regular")
    )

    /**
     * Resolves a font ID to a Typeface.
     * Always returns a usable Typeface (Typeface.DEFAULT_BOLD fallback). Never crashes.
     */
    fun resolve(context: Context, fontId: String?): Typeface {
        if (fontId.isNullOrBlank()) {
            return Typeface.DEFAULT_BOLD
        }

        return typefaceCache.getOrPut(fontId) {
            loadTypefaceUncached(context, fontId) ?: Typeface.DEFAULT_BOLD
        }
    }

    private fun loadTypefaceUncached(context: Context, fontId: String): Typeface? {
        // 1. Check imported fonts
        val importedFont = getImportedFonts(context).find { it.id == fontId }
        if (importedFont != null && importedFont.filePath != null) {
            val file = File(importedFont.filePath)
            if (file.exists() && file.canRead()) {
                try {
                    val tf = Typeface.createFromFile(file)
                    if (tf != null) return tf
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to load imported font $fontId: ${e.message}")
                    AppErrorReporter.report("FontRepository.loadImportedFont", e, AppErrorSeverity.WARNING, showBanner = false)
                }
            }
        }

        // 2. Check bundled fonts
        val bundled = BUNDLED_FONTS.find { it.id.equals(fontId, ignoreCase = true) }
        val targetResName = bundled?.resName ?: fontId

        val resId = getFontResourceId(context, targetResName)
        if (resId != 0) {
            try {
                val tf = ResourcesCompat.getFont(context, resId)
                if (tf != null) return tf
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load font resource $resId for $fontId: ${e.message}")
                AppErrorReporter.report("FontRepository.loadBundledFont", e, AppErrorSeverity.WARNING, showBanner = false)
            }
        }

        return null
    }

    private fun getFontResourceId(context: Context, resName: String): Int {
        val cleanName = resName.lowercase().replace('-', '_')

        // Direct compile-time mapping for known bundled fonts
        when (cleanName) {
            "montserrat_extrabold", "montserrat" -> return R.font.montserrat_extrabold
            "poppins_bold", "poppins" -> return R.font.poppins_bold
            "inter_bold", "inter" -> return R.font.inter_bold
            "dm_sans_bold", "dm_sans" -> return R.font.dm_sans_bold
            "bebas_neue_regular", "bebas_neue" -> return R.font.bebas_neue_regular
            "anton_regular", "anton" -> return R.font.anton_regular
            "oswald_bold", "oswald" -> return R.font.oswald_bold
            "barlow_condensed_bold", "barlow_condensed" -> return R.font.barlow_condensed_bold
            "league_spartan_bold", "league_spartan" -> return R.font.league_spartan_bold
            "archivo_black_regular", "archivo_black" -> return R.font.archivo_black_regular
            "fredoka_bold", "fredoka" -> return R.font.fredoka_bold
            "baloo2_extrabold", "baloo_2" -> return R.font.baloo2_extrabold
            "lilita_one_regular", "lilita_one" -> return R.font.lilita_one_regular
            "luckiest_guy_regular", "luckiest_guy" -> return R.font.luckiest_guy_regular
            "bangers_regular", "bangers" -> return R.font.bangers_regular
            "open_sans_bold", "open_sans" -> return R.font.open_sans_bold
            "roboto_bold", "roboto" -> return R.font.roboto_bold
            "figtree_extrabold", "figtree" -> return R.font.figtree_extrabold
            "raleway_extrabold", "raleway" -> return R.font.raleway_extrabold
            "playfair_display_bold", "playfair_display" -> return R.font.playfair_display_bold
            "playfair_display_bold_italic" -> return R.font.playfair_display_bold_italic
            "inter_medium" -> return R.font.inter_medium
            "nunito_extrabold", "nunito" -> return R.font.nunito_extrabold
            "permanent_marker_regular", "permanent_marker" -> return R.font.permanent_marker_regular
        }

        // Dynamic resource identifier fallback
        try {
            val id = context.resources.getIdentifier(cleanName, "font", context.packageName)
            if (id != 0) return id
        } catch (e: Exception) {
            AppErrorReporter.report("FontRepository.getFontResourceId", e, AppErrorSeverity.WARNING, showBanner = false)
        }

        return 0
    }

    /**
     * Checks if a font is available and can be loaded.
     */
    fun isFontAvailable(context: Context, fontId: String?): Boolean {
        if (fontId.isNullOrBlank()) return true
        val tf = loadTypefaceUncached(context, fontId)
        return tf != null
    }

    /**
     * Returns human-readable display name for a fontId.
     */
    fun getDisplayName(context: Context, fontId: String?): String {
        if (fontId.isNullOrBlank()) return "Default Font"
        val bundled = BUNDLED_FONTS.find { it.id.equals(fontId, ignoreCase = true) }
        if (bundled != null) return bundled.displayName
        val imported = getImportedFonts(context).find { it.id == fontId }
        if (imported != null) return imported.displayName
        return fontId.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    /**
     * Hash for cache and render invalidation.
     */
    fun getFontHash(context: Context, fontId: String?): String {
        if (fontId.isNullOrBlank()) return "default"
        val imported = getImportedFonts(context).find { it.id == fontId }
        if (imported != null && imported.filePath != null) {
            val file = File(importedFontFilePath(context, fontId))
            if (file.exists()) {
                return "imported_${fontId}_${file.lastModified()}_${file.length()}"
            } else {
                return "missing_imported_$fontId"
            }
        }
        val isAvail = isFontAvailable(context, fontId)
        return if (isAvail) "bundled_$fontId" else "missing_bundled_$fontId"
    }

    // --- CATEGORY FILTERING & LISTINGS ---

    /**
     * Returns fonts filtered by category instantly.
     * Skips fonts whose TTF is missing from device without crashing.
     * When category == ALL, returns all unhidden fonts (or all fonts if includeHidden=true).
     * When category == MY_FONTS, returns imported fonts.
     * Otherwise returns fonts in that category.
     */
    fun getFilteredFonts(
        context: Context,
        category: FontCategory,
        includeHidden: Boolean = false
    ): List<FontItem> {
        val hiddenIds = getHiddenFontIds(context)
        val availableBundled = BUNDLED_FONTS.filter {
            isFontAvailable(context, it.id) && (includeHidden || it.id !in hiddenIds)
        }
        val imported = getImportedFonts(context).filter {
            isFontAvailable(context, it.id)
        }

        return when (category) {
            FontCategory.ALL -> availableBundled + imported
            FontCategory.CLEAN -> availableBundled.filter { it.category == FontCategory.CLEAN }
            FontCategory.IMPACT -> availableBundled.filter { it.category == FontCategory.IMPACT }
            FontCategory.PLAYFUL -> availableBundled.filter { it.category == FontCategory.PLAYFUL }
            FontCategory.MY_FONTS -> imported
        }
    }

    fun getFontCount(context: Context, category: FontCategory): Int {
        return getFilteredFonts(context, category, includeHidden = false).size
    }

    // --- HIDDEN FONTS MANAGEMENT ---

    fun getHiddenFontIds(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_HIDDEN_FONTS, emptySet()) ?: emptySet()
    }

    fun getHiddenFonts(context: Context): List<FontItem> {
        val hiddenIds = getHiddenFontIds(context)
        return BUNDLED_FONTS.filter { it.id in hiddenIds }
    }

    fun isFontHidden(context: Context, fontId: String): Boolean {
        return fontId in getHiddenFontIds(context)
    }

    fun hideFont(context: Context, fontId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_HIDDEN_FONTS, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.add(fontId)
        prefs.edit().putStringSet(KEY_HIDDEN_FONTS, current).apply()
        _fontsUpdateFlow.value = System.currentTimeMillis()
    }

    fun unhideFont(context: Context, fontId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_HIDDEN_FONTS, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.remove(fontId)
        prefs.edit().putStringSet(KEY_HIDDEN_FONTS, current).apply()
        _fontsUpdateFlow.value = System.currentTimeMillis()
    }

    fun restoreAllHiddenFonts(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_HIDDEN_FONTS).apply()
        _fontsUpdateFlow.value = System.currentTimeMillis()
    }

    // --- IMPORTED FONTS MANAGEMENT ---

    private fun getFontsDir(context: Context): File {
        val dir = File(context.filesDir, "fonts")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun importedFontFilePath(context: Context, fontId: String): String {
        return File(getFontsDir(context), "$fontId.ttf").absolutePath
    }

    fun getImportedFonts(context: Context): List<FontItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_IMPORTED_FONTS, null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonStr)
            val list = mutableListOf<FontItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.getString("id")
                val name = obj.getString("displayName")
                val path = obj.optString("filePath", importedFontFilePath(context, id))
                list.add(
                    FontItem(
                        id = id,
                        displayName = name,
                        source = FontSource.IMPORTED,
                        category = FontCategory.MY_FONTS,
                        filePath = path
                    )
                )
            }
            list
        } catch (e: Exception) {
            Log.e(TAG, "Error reading imported fonts: ${e.message}")
            AppErrorReporter.report("FontRepository.getImportedFonts", e, AppErrorSeverity.WARNING, showBanner = false)
            emptyList()
        }
    }

    private fun saveImportedFonts(context: Context, list: List<FontItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val array = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("displayName", item.displayName)
            obj.put("filePath", item.filePath)
            array.put(obj)
        }
        prefs.edit().putString(KEY_IMPORTED_FONTS, array.toString()).apply()
        _fontsUpdateFlow.value = System.currentTimeMillis()
    }

    /**
     * Imports a .ttf or .otf font from Uri into app-local storage.
     * Validates file size (<= 10MB) and font integrity.
     */
    fun importFont(context: Context, uri: Uri, customDisplayName: String? = null): Result<FontItem> {
        return try {
            val resolver = context.contentResolver
            val inputStream = resolver.openInputStream(uri)
                ?: return Result.failure(Exception("Cannot open file from Uri"))

            // Verify size and copy to temp file first
            val tempFile = File.createTempFile("font_import_temp", ".ttf", context.cacheDir)
            inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8192)
                    var totalBytes = 0L
                    var bytes: Int
                    while (input.read(buffer).also { bytes = it } >= 0) {
                        totalBytes += bytes
                        if (totalBytes > MAX_FONT_FILE_BYTES) {
                            tempFile.delete()
                            return Result.failure(Exception("Font file is too large (max 10MB)"))
                        }
                        output.write(buffer, 0, bytes)
                    }
                }
            }

            // Validate that Android can load the font
            val testTypeface = try {
                Typeface.createFromFile(tempFile)
            } catch (e: Exception) {
                AppErrorReporter.report("FontRepository.validateImportedFont", e, AppErrorSeverity.WARNING, showBanner = false)
                tempFile.delete()
                return Result.failure(Exception("Invalid font format: ${e.message}"))
            }

            if (testTypeface == null) {
                tempFile.delete()
                return Result.failure(Exception("Could not parse font file"))
            }

            // Derive display name
            val fileName = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?: "Imported Font"
            val displayName = customDisplayName?.trim()?.ifEmpty { null }
                ?: fileName.replace('_', ' ').replace('-', ' ').capitalizeWords()

            val id = "imported_" + System.currentTimeMillis() + "_" + (100..999).random()
            val targetFile = File(getFontsDir(context), "$id.ttf")
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()

            val fontItem = FontItem(
                id = id,
                displayName = displayName,
                source = FontSource.IMPORTED,
                category = FontCategory.MY_FONTS,
                filePath = targetFile.absolutePath
            )

            val currentList = getImportedFonts(context).toMutableList()
            currentList.add(fontItem)
            saveImportedFonts(context, currentList)

            typefaceCache[id] = testTypeface
            Result.success(fontItem)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import font: ${e.message}", e)
            AppErrorReporter.report("FontRepository.importFont", e, AppErrorSeverity.WARNING, showBanner = false)
            Result.failure(e)
        }
    }

    /**
     * Deletes an imported font permanently.
     */
    fun deleteImportedFont(context: Context, fontId: String): Boolean {
        return try {
            val list = getImportedFonts(context).toMutableList()
            val item = list.find { it.id == fontId }
            if (item != null) {
                list.remove(item)
                saveImportedFonts(context, list)
                if (item.filePath != null) {
                    val file = File(item.filePath)
                    if (file.exists()) file.delete()
                }
                typefaceCache.remove(fontId)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting imported font $fontId: ${e.message}")
            AppErrorReporter.report("FontRepository.deleteImportedFont", e, AppErrorSeverity.WARNING, showBanner = false)
            false
        }
    }

    private fun String.capitalizeWords(): String {
        return split(" ").joinToString(" ") { it.replaceFirstChar { char -> char.uppercase() } }
    }
}
