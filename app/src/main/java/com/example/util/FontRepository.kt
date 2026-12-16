package com.example.util

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.model.CaptionTemplate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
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

object FontRef {
    const val MONTSERRAT_BLACK = "montserrat_black"
    const val MONTSERRAT_EXTRABOLD = "montserrat_extrabold"
    const val MONTSERRAT_SEMIBOLD_ITALIC = "montserrat_semibold_italic"
    const val POPPINS_SEMIBOLD = "poppins_semibold"
    const val POPPINS_EXTRABOLD = "poppins_extrabold"
    const val POPPINS_BOLD = "poppins_bold"
    const val INTER_SEMIBOLD = "inter_semibold"
    const val INTER_BOLD = "inter_bold"
    const val INTER_EXTRABOLD = "inter_extrabold"
    const val INTER_MEDIUM = "inter_medium"
    const val DM_SANS_MEDIUM = "dm_sans_medium"
    const val DM_SANS_BOLD = "dm_sans_bold"
    const val JETBRAINS_MONO = "jetbrains_mono"
    const val JETBRAINS_MONO_BOLD = "jetbrains_mono_bold"
    const val PLAYFAIR_DISPLAY_BOLD = "playfair_display_bold"
    const val PLAYFAIR_DISPLAY_BOLD_ITALIC = "playfair_display_bold_italic"
    const val ARCHIVO_BLACK_REGULAR = "archivo_black_regular"
    const val PERMANENT_MARKER_REGULAR = "permanent_marker_regular"
    const val BANGERS_REGULAR = "bangers_regular"
    const val BEBAS_NEUE_REGULAR = "bebas_neue_regular"
    const val ANTON_REGULAR = "anton_regular"
    const val BRICOLAGE_GROTESQUE = "bricolage_grotesque"
    const val FREDOKA_SEMIBOLD = "fredoka_semibold"
    const val ROBOTO = "roboto"
}

data class OptionalWeightSpec(
    val fontId: String,
    val displayName: String,
    val category: FontCategory,
    val templateIds: List<String>,
    val fallbackFontId: String,
    val declaredWeight: Int
)

data class FontFileCheckItem(
    val resName: String,
    val fileName: String,
    val resId: Int,
    val displayName: String,
    val declaredWeight: Int,
    val declaredWeightLabel: String,
    val isItalic: Boolean,
    val sizeBytes: Long,
    val checksumSha256: String,
    val loadedSuccessfully: Boolean,
    val loadError: String? = null,
    val identicalTo: List<String> = emptyList()
)

data class TemplateFontWarning(
    val templateId: String,
    val templateName: String,
    val requestedFontId: String,
    val fallbackFontId: String,
    val message: String
)

data class FontSelfCheckResult(
    val checkedAtMs: Long,
    val fontFiles: List<FontFileCheckItem>,
    val templateWarnings: List<TemplateFontWarning>,
    val emojiFontLoaded: Boolean = true,
    val emojiFontError: String? = null
) {
    val duplicateCount: Int get() = fontFiles.count { it.identicalTo.isNotEmpty() }
    val failedLoadCount: Int get() = fontFiles.count { !it.loadedSuccessfully } + (if (emojiFontLoaded) 0 else 1)
    val hasIssues: Boolean get() = duplicateCount > 0 || failedLoadCount > 0 || templateWarnings.isNotEmpty()
}

/**
 * Single source of truth for fonts in Clip Farm.
 * All caption drawing, previews, and editors get typefaces ONLY through resolve().
 * Missing fonts and weights are reported visibly rather than falling back silently.
 */
object FontRepository {

    private const val TAG = "FontRepository"
    private const val PREFS_NAME = "clip_farm_font_prefs"
    private const val KEY_HIDDEN_FONTS = "hidden_fonts"
    private const val KEY_IMPORTED_FONTS = "imported_fonts_json"
    private const val MAX_FONT_FILE_BYTES = 10 * 1024 * 1024L // 10MB limit

    private const val EMOJI_FONT_ASSET_PATH = "fonts/noto_color_emoji.ttf"

    private val typefaceCache = ConcurrentHashMap<String, Typeface>()
    private val reportedMissingKeys = Collections.synchronizedSet(mutableSetOf<String>())
    private val registeredOptionalIds = Collections.synchronizedSet(mutableSetOf<String>())
    @Volatile
    private var cachedEmojiTypeface: Typeface? = null
    @Volatile
    private var emojiAttempted: Boolean = false
    @Volatile
    private var emojiLoadError: String? = null

    private val _activeFontWarnings = MutableStateFlow<List<String>>(emptyList())
    val activeFontWarnings: StateFlow<List<String>> = _activeFontWarnings.asStateFlow()

    // StateFlow to notify UI when fonts are hidden, restored, imported, or deleted
    private val _fontsUpdateFlow = MutableStateFlow(System.currentTimeMillis())
    val fontsUpdateFlow: StateFlow<Long> = _fontsUpdateFlow.asStateFlow()

    val OPTIONAL_WEIGHT_SPECS: List<OptionalWeightSpec> = emptyList()

    // Built-in Bundled Fonts (OFL)
    val BUNDLED_FONTS: List<FontItem> = listOf(
        // Clean
        FontItem("bricolage_grotesque", "Bricolage Grotesque", FontSource.BUNDLED, FontCategory.CLEAN, "bricolage_grotesque"),
        FontItem("montserrat_extrabold", "Montserrat ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "montserrat_extrabold"),
        FontItem("montserrat_black", "Montserrat Black", FontSource.BUNDLED, FontCategory.CLEAN, "montserrat_black"),
        FontItem("montserrat_semibold_italic", "Montserrat SemiBold Italic", FontSource.BUNDLED, FontCategory.CLEAN, "montserrat_semibold_italic"),
        FontItem("poppins_semibold", "Poppins SemiBold", FontSource.BUNDLED, FontCategory.CLEAN, "poppins_semibold"),
        FontItem("poppins_bold", "Poppins Bold", FontSource.BUNDLED, FontCategory.CLEAN, "poppins_bold"),
        FontItem("poppins_extrabold", "Poppins ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "poppins_extrabold"),
        FontItem("inter_medium", "Inter Medium", FontSource.BUNDLED, FontCategory.CLEAN, "inter_medium"),
        FontItem("inter_semibold", "Inter SemiBold", FontSource.BUNDLED, FontCategory.CLEAN, "inter_semibold"),
        FontItem("inter_bold", "Inter Bold", FontSource.BUNDLED, FontCategory.CLEAN, "inter_bold"),
        FontItem("inter_extrabold", "Inter ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "inter_extrabold"),
        FontItem("dm_sans_medium", "DM Sans Medium", FontSource.BUNDLED, FontCategory.CLEAN, "dm_sans_medium"),
        FontItem("dm_sans_bold", "DM Sans Bold", FontSource.BUNDLED, FontCategory.CLEAN, "dm_sans_bold"),
        FontItem("jetbrains_mono", "JetBrains Mono", FontSource.BUNDLED, FontCategory.CLEAN, "jetbrains_mono"),
        FontItem("jetbrains_mono_bold", "JetBrains Mono Bold", FontSource.BUNDLED, FontCategory.CLEAN, "jetbrains_mono_bold"),
        FontItem("open_sans_bold", "Open Sans Bold", FontSource.BUNDLED, FontCategory.CLEAN, "open_sans_bold"),
        FontItem("roboto", "Roboto Regular", FontSource.BUNDLED, FontCategory.CLEAN, "roboto"),
        FontItem("roboto_bold", "Roboto Bold", FontSource.BUNDLED, FontCategory.CLEAN, "roboto_bold"),
        FontItem("figtree_extrabold", "Figtree ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "figtree_extrabold"),
        FontItem("raleway_extrabold", "Raleway ExtraBold", FontSource.BUNDLED, FontCategory.CLEAN, "raleway_extrabold"),
        FontItem("playfair_display_bold", "Playfair Display Bold", FontSource.BUNDLED, FontCategory.CLEAN, "playfair_display_bold"),
        FontItem("playfair_display_bold_italic", "Playfair Display Bold Italic", FontSource.BUNDLED, FontCategory.CLEAN, "playfair_display_bold_italic"),

        // Impact
        FontItem("bebas_neue_regular", "Bebas Neue", FontSource.BUNDLED, FontCategory.IMPACT, "bebas_neue_regular"),
        FontItem("anton_regular", "Anton", FontSource.BUNDLED, FontCategory.IMPACT, "anton_regular"),
        FontItem("oswald_bold", "Oswald Bold", FontSource.BUNDLED, FontCategory.IMPACT, "oswald_bold"),
        FontItem("barlow_condensed_bold", "Barlow Condensed Bold", FontSource.BUNDLED, FontCategory.IMPACT, "barlow_condensed_bold"),
        FontItem("league_spartan_bold", "League Spartan Bold", FontSource.BUNDLED, FontCategory.IMPACT, "league_spartan_bold"),
        FontItem("archivo_black_regular", "Archivo Black", FontSource.BUNDLED, FontCategory.IMPACT, "archivo_black_regular"),

        // Playful
        FontItem("fredoka_semibold", "Fredoka SemiBold", FontSource.BUNDLED, FontCategory.PLAYFUL, "fredoka_semibold"),
        FontItem("fredoka_bold", "Fredoka Bold", FontSource.BUNDLED, FontCategory.PLAYFUL, "fredoka_bold"),
        FontItem("baloo2_extrabold", "Baloo 2 ExtraBold", FontSource.BUNDLED, FontCategory.PLAYFUL, "baloo2_extrabold"),
        FontItem("lilita_one_regular", "Lilita One", FontSource.BUNDLED, FontCategory.PLAYFUL, "lilita_one_regular"),
        FontItem("luckiest_guy_regular", "Luckiest Guy", FontSource.BUNDLED, FontCategory.PLAYFUL, "luckiest_guy_regular"),
        FontItem("bangers_regular", "Bangers", FontSource.BUNDLED, FontCategory.PLAYFUL, "bangers_regular"),
        FontItem("nunito_extrabold", "Nunito ExtraBold", FontSource.BUNDLED, FontCategory.PLAYFUL, "nunito_extrabold"),
        FontItem("permanent_marker_regular", "Permanent Marker", FontSource.BUNDLED, FontCategory.PLAYFUL, "permanent_marker_regular")
    )

    /**
     * Checks res/font for optional weight files (montserrat_black, poppins_semibold,
     * poppins_extrabold, inter_semibold) and registers any that exist.
     */
    fun registerOptionalWeights(context: Context): List<FontItem> {
        val extras = mutableListOf<FontItem>()
        for (spec in OPTIONAL_WEIGHT_SPECS) {
            val resId = getFontResourceId(context, spec.fontId)
            if (resId != 0) {
                registeredOptionalIds.add(spec.fontId)
                extras.add(
                    FontItem(
                        id = spec.fontId,
                        displayName = spec.displayName,
                        source = FontSource.BUNDLED,
                        category = spec.category,
                        resName = spec.fontId
                    )
                )
            }
        }
        return BUNDLED_FONTS + extras
    }

    /**
     * Resolves the font ID a template should use:
     * If a required font is missing, reports a visible ERROR banner.
     * Missing optional weight files are logged only (never shown as a warning banner).
     */
    fun resolveTemplateFontId(
        context: Context,
        template: CaptionTemplate,
        reportMissing: Boolean = true
    ): String {
        val preferredId = BuiltInTemplates.preferredWeightRef(template)
        val spec = OPTIONAL_WEIGHT_SPECS.find {
            it.fontId.equals(preferredId, ignoreCase = true) || template.id in it.templateIds
        }
        if (spec != null && spec.fontId.equals(preferredId, ignoreCase = true)) {
            val preferredResId = getFontResourceId(context, spec.fontId)
            if (preferredResId != 0 && loadTypefaceUncached(context, spec.fontId) != null) {
                registeredOptionalIds.add(spec.fontId)
                return spec.fontId
            }
            val fallbackId = spec.fallbackFontId.takeIf { isFontAvailable(context, it) } ?: template.fontRef
            if (reportMissing) {
                logOptionalWeightMissingOnce(
                    key = "tpl:${template.id}:${spec.fontId}->$fallbackId",
                    message = "${spec.fontId} missing; using $fallbackId"
                )
            }
            return fallbackId
        }
        if (!isFontAvailable(context, preferredId)) {
            if (reportMissing) {
                reportMissingRequiredFontOnce(
                    key = "tpl:${template.id}:$preferredId->system_default",
                    message = "Required font $preferredId missing for ${template.name}; using system default bold"
                )
            }
        }
        return preferredId
    }

    private fun logOptionalWeightMissingOnce(key: String, message: String) {
        if (reportedMissingKeys.add(key)) {
            Log.w(TAG, message)
        }
    }

    private fun reportMissingRequiredFontOnce(key: String, message: String) {
        if (reportedMissingKeys.add(key)) {
            val current = _activeFontWarnings.value
            if (message !in current) {
                _activeFontWarnings.value = current + message
            }
            AppErrorReporter.report(
                source = TAG,
                userMessage = message,
                severity = AppErrorSeverity.ERROR,
                showBanner = true
            )
        }
    }

    /**
     * Resolves the bundled color emoji typeface from assets/fonts/noto_color_emoji.ttf.
     * Reports visibly via banner + [activeFontWarnings] if loading fails rather than falling back silently.
     */
    fun resolveEmojiTypeface(context: Context): Typeface? {
        cachedEmojiTypeface?.let { return it }
        if (emojiAttempted) return null
        synchronized(this) {
            cachedEmojiTypeface?.let { return it }
            if (emojiAttempted) return null
            emojiAttempted = true
            return try {
                val tf = Typeface.createFromAsset(context.assets, EMOJI_FONT_ASSET_PATH)
                cachedEmojiTypeface = tf
                emojiLoadError = null
                tf
            } catch (t: Throwable) {
                val msg = "Bundled emoji font failed to load ($EMOJI_FONT_ASSET_PATH): ${t.localizedMessage ?: t.javaClass.simpleName}"
                emojiLoadError = msg
                reportMissingRequiredFontOnce("emoji:$EMOJI_FONT_ASSET_PATH", msg)
                null
            }
        }
    }

    fun getEmojiFontLoadStatus(): Pair<Boolean, String?> {
        return (cachedEmojiTypeface != null) to emojiLoadError
    }

    fun clearActiveFontWarnings() {
        _activeFontWarnings.value = emptyList()
    }

    /**
     * Resolves a font ID to a Typeface.
     * Reports missing required fonts visibly as errors; logs missing optional weights only.
     */
    fun resolve(context: Context, fontId: String?): Typeface {
        if (fontId.isNullOrBlank()) {
            return Typeface.DEFAULT_BOLD
        }

        return typefaceCache.getOrPut(fontId) {
            val loaded = loadTypefaceUncached(context, fontId)
            if (loaded != null) {
                loaded
            } else {
                val spec = OPTIONAL_WEIGHT_SPECS.find { it.fontId.equals(fontId, ignoreCase = true) }
                if (spec != null) {
                    logOptionalWeightMissingOnce(
                        key = "resolve:${spec.fontId}->${spec.fallbackFontId}",
                        message = "${spec.fontId} missing; using ${spec.fallbackFontId}"
                    )
                    loadTypefaceUncached(context, spec.fallbackFontId) ?: Typeface.DEFAULT_BOLD
                } else {
                    reportMissingRequiredFontOnce(
                        key = "resolve:$fontId->default",
                        message = "Required font $fontId missing; using system default bold"
                    )
                    Typeface.DEFAULT_BOLD
                }
            }
        }
    }

    /**
     * Resolves a font with an explicit weight (400..900) and italic flag using real font files in each family.
     * Picks the nearest real font file weight (tie goes heavier) and never synthesizes fake bold.
     */
    fun resolveWithWeight(
        context: Context,
        fontId: String?,
        requestedWeight: Int?,
        isItalic: Boolean = false
    ): Typeface {
        return resolveRealWeightFont(context, fontId, requestedWeight, isItalic).first
    }

    /**
     * Resolves a font to `(Typeface, actualResolvedWeight)`.
     * Never uses Paint fake bold; selects the nearest real TTF file in the family (tie goes heavier).
     */
    fun resolveRealWeightFont(
        context: Context,
        fontId: String?,
        requestedWeight: Int?,
        isItalic: Boolean = false
    ): Pair<Typeface, Int> {
        if (fontId.isNullOrBlank()) {
            val base = Typeface.DEFAULT_BOLD
            return base to 700
        }
        val baseWeight = getDefaultWeight(fontId)
        val targetWeight = (requestedWeight ?: baseWeight).coerceIn(100, 900)
        val avail = getAvailableWeights(context, fontId)
        val chosenWeight = if (avail.isNotEmpty()) {
            pickNearestWeight(avail, targetWeight)
        } else {
            baseWeight
        }

        val family = familyKeyForFontId(fontId)
        val cacheKey = "rw:$fontId:$family:$chosenWeight:$isItalic"
        typefaceCache[cacheKey]?.let { return it to chosenWeight }

        // Check PlayfairDisplay real italic TTF when italic & heavy
        if (family == "playfair_display" && isItalic && chosenWeight >= 700) {
            try {
                val tf = ResourcesCompat.getFont(context, R.font.playfair_display_bold_italic)
                if (tf != null) {
                    typefaceCache[cacheKey] = tf
                    return tf to chosenWeight
                }
            } catch (_: Throwable) {
            }
        }

        val familyMap = FAMILY_WEIGHT_RESOURCES[family]
        if (familyMap != null) {
            val resId = familyMap[chosenWeight] ?: familyMap[pickNearestWeight(familyMap.keys.toList(), chosenWeight)]
            if (resId != null && resId != 0) {
                try {
                    val tf = ResourcesCompat.getFont(context, resId)
                    if (tf != null) {
                        typefaceCache[cacheKey] = tf
                        return tf to chosenWeight
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed loading real weight $chosenWeight for $fontId: ${e.message}")
                }
            }
        }

        val resolved = resolve(context, fontId)
        return resolved to chosenWeight
    }

    fun getAvailableWeights(context: Context, fontId: String?): List<Int> {
        if (fontId.isNullOrBlank()) return listOf(700)
        val family = familyKeyForFontId(fontId)
        val familyMap = FAMILY_WEIGHT_RESOURCES[family]
        if (familyMap != null) {
            return familyMap.keys.sorted()
        }
        return listOf(getDefaultWeight(fontId))
    }

    fun getDefaultWeight(fontId: String?): Int {
        if (fontId.isNullOrBlank()) return 700
        return inferDeclaredWeight(fontId).first
    }

    fun pickNearestWeight(availableWeights: List<Int>, requestedWeight: Int): Int {
        if (availableWeights.isEmpty()) return requestedWeight.coerceIn(100, 900)
        var best = availableWeights.first()
        var bestDiff = kotlin.math.abs(best - requestedWeight)
        for (w in availableWeights) {
            val d = kotlin.math.abs(w - requestedWeight)
            if (d < bestDiff || (d == bestDiff && w > best)) {
                best = w
                bestDiff = d
            }
        }
        return best
    }

    fun nextHeavierWeight(context: Context, fontId: String?, currentOrTemplateWeight: Int): Int? {
        val avail = getAvailableWeights(context, fontId)
        val currentReal = pickNearestWeight(avail, currentOrTemplateWeight)
        return avail.firstOrNull { it > currentReal && it <= 900 }
    }

    fun hasHeavierWeight(context: Context, fontId: String?, currentOrTemplateWeight: Int): Boolean {
        return nextHeavierWeight(context, fontId, currentOrTemplateWeight) != null
    }

    fun familyKeyForFontId(fontId: String): String {
        val clean = fontId.lowercase(Locale.US).replace('-', '_')
        return when {
            clean.startsWith("montserrat") -> "montserrat"
            clean.startsWith("poppins") -> "poppins"
            clean.startsWith("inter") -> "inter"
            clean.startsWith("dm_sans") -> "dm_sans"
            clean.startsWith("oswald") -> "oswald"
            clean.startsWith("barlow_condensed") -> "barlow_condensed"
            clean.startsWith("league_spartan") -> "league_spartan"
            clean.startsWith("fredoka") -> "fredoka"
            clean.startsWith("baloo") -> "baloo_2"
            clean.startsWith("open_sans") -> "open_sans"
            clean.startsWith("roboto") -> "roboto"
            clean.startsWith("figtree") -> "figtree"
            clean.startsWith("raleway") -> "raleway"
            clean.startsWith("playfair_display") -> "playfair_display"
            clean.startsWith("nunito") -> "nunito"
            clean.startsWith("jetbrains_mono") -> "jetbrains_mono"
            clean.startsWith("bebas_neue") -> "bebas_neue"
            clean.startsWith("anton") -> "anton"
            clean.startsWith("archivo_black") -> "archivo_black"
            clean.startsWith("lilita_one") -> "lilita_one"
            clean.startsWith("luckiest_guy") -> "luckiest_guy"
            clean.startsWith("bangers") -> "bangers"
            clean.startsWith("bricolage_grotesque") -> "bricolage_grotesque"
            clean.startsWith("permanent_marker") -> "permanent_marker"
            else -> clean
        }
    }

    private val FAMILY_WEIGHT_RESOURCES: Map<String, Map<Int, Int>> = mapOf(
        "montserrat" to mapOf(400 to R.font.montserrat, 800 to R.font.montserrat_extrabold),
        "poppins" to mapOf(400 to R.font.poppins, 700 to R.font.poppins_bold),
        "inter" to mapOf(400 to R.font.inter, 500 to R.font.inter_medium, 700 to R.font.inter_bold),
        "dm_sans" to mapOf(400 to R.font.dm_sans, 700 to R.font.dm_sans_bold),
        "oswald" to mapOf(400 to R.font.oswald, 700 to R.font.oswald_bold),
        "barlow_condensed" to mapOf(400 to R.font.barlow_condensed, 700 to R.font.barlow_condensed_bold),
        "league_spartan" to mapOf(400 to R.font.league_spartan, 700 to R.font.league_spartan_bold),
        "fredoka" to mapOf(400 to R.font.fredoka, 700 to R.font.fredoka_bold),
        "baloo_2" to mapOf(400 to R.font.baloo_2, 800 to R.font.baloo2_extrabold),
        "open_sans" to mapOf(400 to R.font.open_sans, 700 to R.font.open_sans_bold),
        "roboto" to mapOf(400 to R.font.roboto, 700 to R.font.roboto_bold),
        "figtree" to mapOf(400 to R.font.figtree, 800 to R.font.figtree_extrabold),
        "raleway" to mapOf(400 to R.font.raleway, 800 to R.font.raleway_extrabold),
        "playfair_display" to mapOf(400 to R.font.playfair_display, 700 to R.font.playfair_display_bold),
        "nunito" to mapOf(400 to R.font.nunito, 800 to R.font.nunito_extrabold),
        "jetbrains_mono" to mapOf(400 to R.font.jetbrains_mono),
        "bebas_neue" to mapOf(400 to R.font.bebas_neue_regular),
        "anton" to mapOf(400 to R.font.anton_regular),
        "archivo_black" to mapOf(900 to R.font.archivo_black_regular),
        "lilita_one" to mapOf(400 to R.font.lilita_one_regular),
        "luckiest_guy" to mapOf(400 to R.font.luckiest_guy_regular),
        "bangers" to mapOf(400 to R.font.bangers_regular),
        "bricolage_grotesque" to mapOf(400 to R.font.bricolage_grotesque),
        "permanent_marker" to mapOf(400 to R.font.permanent_marker_regular)
    )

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
                    AppErrorReporter.report("FontRepository.loadImportedFont", e, AppErrorSeverity.ERROR, showBanner = true)
                }
            }
        }

        // 2. Check bundled fonts (including any registered optional weights)
        val bundled = (BUNDLED_FONTS + OPTIONAL_WEIGHT_SPECS.map {
            FontItem(it.fontId, it.displayName, FontSource.BUNDLED, it.category, it.fontId)
        }).find { it.id.equals(fontId, ignoreCase = true) }
        val targetResName = bundled?.resName ?: fontId

        val resId = getFontResourceId(context, targetResName)
        if (resId != 0) {
            try {
                val tf = ResourcesCompat.getFont(context, resId)
                if (tf != null) return tf
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load font resource $resId for $fontId: ${e.message}")
                AppErrorReporter.report("FontRepository.loadBundledFont", e, "Failed to load font $fontId: ${e.localizedMessage}", AppErrorSeverity.ERROR, showBanner = true)
            }
        }

        return null
    }

    private fun getFontResourceId(context: Context, resName: String): Int {
        val cleanName = resName.lowercase(Locale.US).replace('-', '_')

        // Direct compile-time mapping for known bundled fonts & real weight files
        when (cleanName) {
            "montserrat_extrabold", "montserrat_black" -> return R.font.montserrat_extrabold
            "montserrat_semibold_italic", "montserrat" -> return R.font.montserrat
            "poppins_bold", "poppins_semibold", "poppins_extrabold" -> return R.font.poppins_bold
            "poppins" -> return R.font.poppins
            "inter_bold", "inter_semibold", "inter_extrabold" -> return R.font.inter_bold
            "inter_medium" -> return R.font.inter_medium
            "inter" -> return R.font.inter
            "dm_sans_bold" -> return R.font.dm_sans_bold
            "dm_sans_medium", "dm_sans" -> return R.font.dm_sans
            "jetbrains_mono", "jetbrains_mono_bold" -> return R.font.jetbrains_mono
            "bebas_neue_regular", "bebas_neue" -> return R.font.bebas_neue_regular
            "anton_regular", "anton" -> return R.font.anton_regular
            "oswald_bold" -> return R.font.oswald_bold
            "oswald" -> return R.font.oswald
            "barlow_condensed_bold" -> return R.font.barlow_condensed_bold
            "barlow_condensed" -> return R.font.barlow_condensed
            "league_spartan_bold" -> return R.font.league_spartan_bold
            "league_spartan" -> return R.font.league_spartan
            "archivo_black_regular", "archivo_black" -> return R.font.archivo_black_regular
            "fredoka_semibold", "fredoka" -> return R.font.fredoka
            "fredoka_bold" -> return R.font.fredoka_bold
            "baloo2_extrabold" -> return R.font.baloo2_extrabold
            "baloo_2" -> return R.font.baloo_2
            "lilita_one_regular", "lilita_one" -> return R.font.lilita_one_regular
            "luckiest_guy_regular", "luckiest_guy" -> return R.font.luckiest_guy_regular
            "bangers_regular", "bangers" -> return R.font.bangers_regular
            "open_sans_bold" -> return R.font.open_sans_bold
            "open_sans" -> return R.font.open_sans
            "roboto_bold" -> return R.font.roboto_bold
            "roboto" -> return R.font.roboto
            "figtree_extrabold" -> return R.font.figtree_extrabold
            "figtree" -> return R.font.figtree
            "raleway_extrabold" -> return R.font.raleway_extrabold
            "raleway" -> return R.font.raleway
            "playfair_display_bold" -> return R.font.playfair_display_bold
            "playfair_display" -> return R.font.playfair_display
            "playfair_display_bold_italic" -> return R.font.playfair_display_bold_italic
            "bricolage_grotesque", "bricolage_grotesque_bold" -> return R.font.bricolage_grotesque
            "nunito_extrabold" -> return R.font.nunito_extrabold
            "nunito" -> return R.font.nunito
            "permanent_marker_regular", "permanent_marker" -> return R.font.permanent_marker_regular
        }

        // Dynamic resource identifier fallback
        try {
            val id = context.resources.getIdentifier(cleanName, "font", context.packageName)
            if (id != 0) return id
        } catch (e: Exception) {
            AppErrorReporter.report("FontRepository.getFontResourceId", e, AppErrorSeverity.WARNING, showBanner = true)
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
     * Audits every font in res/font plus template weight requirements.
     * Reports missing weights, load failures, and identical checksums to Diagnostics & banner.
     */
    fun runFontSelfCheck(context: Context, reportWarnings: Boolean = true): FontSelfCheckResult {
        registerOptionalWeights(context)

        val fontFields = try {
            R.font::class.java.fields.sortedBy { it.name }
        } catch (t: Throwable) {
            AppErrorReporter.report("FontCheck", t, "Failed enumerating res/font entries", AppErrorSeverity.ERROR, showBanner = true)
            emptyList()
        }

        val rawItems = mutableListOf<FontFileCheckItem>()
        for (field in fontFields) {
            val resName = field.name
            val resId = try {
                field.getInt(null)
            } catch (t: Throwable) {
                AppErrorReporter.report("FontCheck.readFieldId", t, "Failed reading resource ID for $resName", AppErrorSeverity.ERROR, showBanner = true)
                0
            }
            if (resId == 0) continue

            var sizeBytes = 0L
            var checksum = ""
            var readError: String? = null
            try {
                context.resources.openRawResource(resId).use { stream ->
                    val bytes = stream.readBytes()
                    sizeBytes = bytes.size.toLong()
                    checksum = sha256Hex(bytes)
                }
            } catch (t: Throwable) {
                readError = t.localizedMessage ?: t.javaClass.simpleName
                AppErrorReporter.report("FontCheck.openRawFont", t, "Failed reading $resName.ttf: $readError", AppErrorSeverity.ERROR, showBanner = true)
            }

            var loadedOk = false
            var loadError: String? = readError
            if (readError == null) {
                try {
                    val tf = ResourcesCompat.getFont(context, resId)
                    if (tf != null) {
                        loadedOk = true
                    } else {
                        loadError = "ResourcesCompat.getFont returned null"
                    }
                } catch (t: Throwable) {
                    loadError = t.localizedMessage ?: t.javaClass.simpleName
                    AppErrorReporter.report("FontCheck.loadTypeface", t, "Failed loading $resName.ttf: $loadError", AppErrorSeverity.ERROR, showBanner = true)
                }
            }

            val (weight, weightLabel, isItalic) = inferDeclaredWeight(resName)
            val displayName = getDisplayName(context, resName)

            rawItems.add(
                FontFileCheckItem(
                    resName = resName,
                    fileName = "$resName.ttf",
                    resId = resId,
                    displayName = displayName,
                    declaredWeight = weight,
                    declaredWeightLabel = weightLabel,
                    isItalic = isItalic,
                    sizeBytes = sizeBytes,
                    checksumSha256 = checksum,
                    loadedSuccessfully = loadedOk,
                    loadError = loadError
                )
            )
        }

        // Flag identical checksums
        val groupsByChecksum = rawItems
            .filter { it.checksumSha256.isNotBlank() }
            .groupBy { it.checksumSha256 }

        val finalItems = rawItems.map { item ->
            val dupes = groupsByChecksum[item.checksumSha256]
                ?.filter { it.resName != item.resName }
                ?.map { it.fileName }
                ?: emptyList()
            item.copy(identicalTo = dupes)
        }

        // Log missing optional weights only (no visible warning banner)
        for (spec in OPTIONAL_WEIGHT_SPECS) {
            val existsAndLoads = getFontResourceId(context, spec.fontId) != 0 &&
                loadTypefaceUncached(context, spec.fontId) != null
            if (!existsAndLoads) {
                logOptionalWeightMissingOnce(
                    key = "selfcheck:${spec.fontId}",
                    message = "${spec.fontId} missing; using ${spec.fallbackFontId}"
                )
            }
        }

        // Check ALL built-in template required fonts
        val templateWarnings = mutableListOf<TemplateFontWarning>()
        val seenWarningKeys = mutableSetOf<String>()

        for (tpl in BuiltInTemplates.ALL_TEMPLATES) {
            if (!isFontAvailable(context, tpl.fontRef)) {
                val msg = "Required font ${tpl.fontRef} missing for ${tpl.name}; using system default bold"
                val key = "${tpl.id}:${tpl.fontRef}"
                if (seenWarningKeys.add(key)) {
                    templateWarnings.add(
                        TemplateFontWarning(
                            templateId = tpl.id,
                            templateName = tpl.name,
                            requestedFontId = tpl.fontRef,
                            fallbackFontId = "system_default",
                            message = msg
                        )
                    )
                }
            }
        }

        if (reportWarnings) {
            if (templateWarnings.isNotEmpty()) {
                val distinctMessages = templateWarnings.map { it.message }.distinct()
                AppErrorReporter.report(
                    source = "FontCheck",
                    userMessage = distinctMessages.joinToString("; "),
                    severity = AppErrorSeverity.ERROR,
                    showBanner = true
                )
            }
            val failed = finalItems.filter { !it.loadedSuccessfully }
            if (failed.isNotEmpty()) {
                AppErrorReporter.report(
                    source = "FontCheck",
                    userMessage = "Font load failure: ${failed.joinToString(", ") { "${it.fileName} (${it.loadError})" }}",
                    severity = AppErrorSeverity.ERROR,
                    showBanner = true
                )
            }
            val dupGroups = groupsByChecksum.values.filter { it.size > 1 }
            if (dupGroups.isNotEmpty()) {
                val summary = dupGroups.joinToString("; ") { grp ->
                    grp.joinToString(" == ") { it.fileName }
                }
                Log.w(TAG, "Identical checksum fonts in res/font (${dupGroups.size} group(s)): $summary")
            }
            if (templateWarnings.isEmpty() && failed.isEmpty()) {
                AppErrorReporter.resolve("FontCheck")
                AppErrorReporter.resolve(TAG)
            }
        }

        val emojiTf = resolveEmojiTypeface(context)
        val (emojiOk, emojiErr) = getEmojiFontLoadStatus()
        if (reportWarnings && emojiTf == null && !emojiErr.isNullOrBlank()) {
            AppErrorReporter.report(
                source = "FontCheck",
                userMessage = emojiErr,
                severity = AppErrorSeverity.ERROR,
                showBanner = true
            )
        }

        return FontSelfCheckResult(
            checkedAtMs = System.currentTimeMillis(),
            fontFiles = finalItems,
            templateWarnings = templateWarnings,
            emojiFontLoaded = emojiOk,
            emojiFontError = emojiErr
        )
    }

    internal fun inferDeclaredWeight(resName: String): Triple<Int, String, Boolean> {
        val lower = resName.lowercase(Locale.US)
        val isItalic = lower.contains("_italic") || lower.endsWith("italic")
        val (weight, label) = when {
            lower.contains("black") && !lower.contains("archivo_black") -> 900 to "Black (900)"
            lower.contains("archivo_black") -> 900 to "Black (900)"
            lower.contains("extrabold") -> 800 to "ExtraBold (800)"
            lower.contains("semibold") -> 600 to "SemiBold (600)"
            lower.contains("bold") -> 700 to "Bold (700)"
            lower.contains("medium") -> 500 to "Medium (500)"
            else -> 400 to "Regular (400)"
        }
        val fullLabel = if (isItalic) "$label Italic" else label
        return Triple(weight, fullLabel, isItalic)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            val i = b.toInt() and 0xFF
            if (i < 16) hex.append('0')
            hex.append(Integer.toHexString(i))
        }
        return hex.toString()
    }

    /**
     * Returns human-readable display name for a fontId.
     */
    fun getDisplayName(context: Context, fontId: String?): String {
        if (fontId.isNullOrBlank()) return "Default Font"
        val bundled = BUNDLED_FONTS.find { it.id.equals(fontId, ignoreCase = true) }
        if (bundled != null) return bundled.displayName
        val optional = OPTIONAL_WEIGHT_SPECS.find { it.fontId.equals(fontId, ignoreCase = true) }
        if (optional != null) return optional.displayName
        val imported = getImportedFonts(context).find { it.id == fontId }
        if (imported != null) return imported.displayName
        return fontId.replace('_', ' ').split(" ").joinToString(" ") { w ->
            w.replaceFirstChar { it.uppercase() }
        }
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
     * Includes optional weights if present in res/font.
     * Skips fonts whose TTF is missing from device without crashing.
     */
    fun getFilteredFonts(
        context: Context,
        category: FontCategory,
        includeHidden: Boolean = false
    ): List<FontItem> {
        val hiddenIds = getHiddenFontIds(context)
        val registeredBundled = registerOptionalWeights(context)
        val availableBundled = registeredBundled.filter {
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
            AppErrorReporter.report("FontRepository.getImportedFonts", e, AppErrorSeverity.WARNING, showBanner = true)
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
                AppErrorReporter.report("FontRepository.validateImportedFont", e, AppErrorSeverity.WARNING, showBanner = true)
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
            AppErrorReporter.resolve("FontRepository.importFont")
            AppErrorReporter.resolve("FontRepository.validateImportedFont")
            Result.success(fontItem)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import font: ${e.message}", e)
            AppErrorReporter.report("FontRepository.importFont", e, AppErrorSeverity.WARNING, showBanner = true)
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
            AppErrorReporter.report("FontRepository.deleteImportedFont", e, AppErrorSeverity.WARNING, showBanner = true)
            false
        }
    }

    private fun String.capitalizeWords(): String {
        return split(" ").joinToString(" ") { it.replaceFirstChar { char -> char.uppercase() } }
    }
}
