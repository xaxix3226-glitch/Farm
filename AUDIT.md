# Clip Farm Architectural & Functional Audit

**Date**: November 2026  
**Status**: STABLE & VERIFIED (66/66 Unit Tests Passing, Compile Succeeded)  
**Target Platform**: Android (Jetpack Compose, Media3 Transformer, ExoPlayer, Inter Font System)

---

## 1. Executive Summary

This audit verifies the stabilization, design system compliance, and math parity of Clip Farm across all screens, data models, rendering pipelines, and user flows:
- **Import** $\to$ **Clip** $\to$ **Captions** $\to$ **Layout** $\to$ **Zoom** $\to$ **Output** $\to$ **Work it out** $\to$ **Studio** $\to$ **Export** $\to$ **Review** $\to$ **Fix** $\to$ **Update video**.
- Complete pure mathematical parity between the live ExoPlayer preview and the AndroidX Media3 Transformer offline export.
- Clean upgrade of the Layout stage with `VideoWindow` (height, vertical position, 8-handle crop edges, corner radius, drag pan, pinch scale) and `Background` (Blur, Solid Color, Two-Point Gradient, Gallery Image with safe downscale).
- 100% test pass rate across 66 automated JUnit tests plus an in-app interactive **Self-Test & Diagnostics** screen.

---

## 2. Screens and Routes Catalog

| Screen / Stage | Route / State | Role & Responsibilities | Layout Constraint Audit |
| :--- | :--- | :--- | :--- |
| **Import** | `WizardStep.IMPORT` (`"import"`) | Media selection via system photo picker, recent media grid, aspect ratio toggle (9:16 default). | Fixed layout. No page scrolling. Bottom nav bar sticky. |
| **Clip** | `WizardStep.CLIP` (`"clip"`) | Multi-clip segmentation, range bars, in/out timestamp adjustment, active clip picker, clip removal. | Preview $\ge 40\%$ height, bottom control panel $\le 38\%$. |
| **Captions** | `WizardStep.CAPTIONS` (`"captions"`) | Global caption toggle, Whisper transcription quality (Fast / Accurate / Best), custom words chip dictionary, sync offset slider. | Preview $\ge 40\%$ height, simplified single panel below. |
| **Layout** | `WizardStep.LAYOUT` (`"layout"`) | Video window control (Height 30–100%, Position Y with Center snap, interactive 8-handle Crop overlay, Corners 0–32dp, Reset); Background selector (Blur, Color swatches/hex, Gradient angle, Image picker with safe downscaling); Layout recipes; Apply to all clips. | Preview $\ge 40\%$ height, panel $\le 38\%$. Panel scrolls internally when needed. |
| **Zoom** | `WizardStep.ZOOM` (`"zoom"`) | Zoom intensity, auto zoom planner toggle, manual moment timeline, focus positioning. | Preview $\ge 40\%$ height, zoom strip below, panel $\le 38\%$. |
| **Output** | `WizardStep.OUTPUT` (`"output"`) | Resolution selector (720p, 1080p, 4K), frame rate (30/60 fps), burn-in captions toggle, zoom output toggle, "Work it out" preparation action. | Clean card layout. Bottom nav "Work it out" button. |
| **Caption Studio** | `job.inStudioStage == true` | Complete post-preparation creative workspace: top clip switcher chip row, live preview ($\ge 45\%$), zoom strip, 9 bottom tabs (Template, Text, Highlight, Outline & Shadow, Box, Animation, Position, Words, Zoom), undo/redo, "Apply to all clips" switch, "Export" trigger. | Preview $\ge 45\%$ height, tab panel $\le 38\%$ height. Single fixed screen. |
| **Review Player** | `job.inReviewStage == true` (`reviewActiveClipId != null`) | True playback of the rendered MP4 file on disk, "Fix" button (returns to Studio), "Update video" (re-renders single clip), system video share sheet. | Fullscreen immersive preview with top bar & bottom actions. |
| **Review Grid** | `job.inReviewStage == true` (`reviewActiveClipId == null`) | Thumbnail gallery of all rendered clips with statuses, durations, and batch operations. | Grid layout with fixed navigation bars. |
| **Fix Editor** | `job.reviewOpenFixEditor == true` | Quick modal overlay for adjusting caption styling, wording, or timing directly from the review player. | Modal bottom sheet over preview. |
| **Self-Test** | `viewModel.isSelfTestOpen == true` | Embedded diagnostic test runner verifying pure mathematical functions in-app with pass/fail and execution timing. Hidden entry via tapping app title in top step bar. | Fixed header with scrollable test suite results list. |

---

## 3. Data Model & State Architecture

All domain models reside in `com.example.domain.model` and are serializable via `kotlinx.serialization.json.Json` with backward compatibility for legacy saved jobs:

1. **`VideoWindow`**:
   - `heightPct: Float = 56f` (clamped 30..100)
   - `positionY: Float = 0.5f` (clamped 0..1, vertical centering with snap)
   - `cropLeft: Float = 0f`, `cropTop: Float = 0f`, `cropRight: Float = 0f`, `cropBottom: Float = 0f` (each clamped 0..0.4 of source dimension)
   - `cornerRadiusDp: Float = 16f` (clamped 0..32dp)
   - `panX: Float = 0.5f`, `panY: Float = 0.5f`
   - `scale: Float = 1.0f` ($\ge 1.0f$)
2. **`Background`**:
   - `Background.Blur(strength: Float)` (0..1)
   - `Background.Color(argb: Long)`
   - `Background.Gradient(colorA: Long, colorB: Long, angleDeg: Float)`
   - `Background.Image(uriString: String, blur: Float)` (Internal sandbox storage copy, max $1080 \times 1920$, fallback to Blur if missing)
3. **`Layout`**:
   - `Layout.Fill(window: VideoWindow, ...)`: Resolves to window with 100% height.
   - `Layout.Fit(window: VideoWindow, background: Background, ...)`: Supports `resolvedWindow()` to migrate legacy `videoHeightFraction`, `videoPositionFraction`, `foregroundScale`, and `cropEdges`.
   - `Layout.Split(ratio: Float, regionA: NormRect, regionB: NormRect, dividerPx: Int, dividerColor: Long)`: Preserved without regression.
4. **`Recipe`**:
   - Reusable layout preset (`id`, `name`, `videoWindow`, `background`, `createdAt`) saved to the job and persisted across sessions.
5. **`CaptionStyleOverrides` & `CaptionTemplate`**:
   - Full hierarchy supporting 17 built-in templates (`CREATOR_CLEAN`, `SINGLE_WORD_CALM`, `SINGLE_WORD_BOLD`, `TYPOGRAPHIC`, etc.) plus custom user templates.
   - Per-word styling (`WordStyle` with font, color, active highlight, `isKey` keyword override).

---

## 4. Shared Pure Functions & Parity Audit

To ensure **Preview $\equiv$ Export**, zero mathematical logic is duplicated. The same pure Kotlin functions compute all geometry, animation, and typography for both the live ExoPlayer Compose canvas and the Media3 Transformer headless GL pipeline:

| Pure Function | Location | Preview Invocation | Export Invocation | Parity Status |
| :--- | :--- | :--- | :--- | :--- |
| `layoutRects()` & `computeWindowLayer()` | `com.example.util.LayoutGeometry.kt` | `LayoutGlEffect` (ExoPlayer custom GL effect) | `LayoutGlEffect` (Transformer GL effect) | **Identical**: Computes source crop, destination window, cover aspect math, and corner radius mask. |
| `cropRect()` | `com.example.util.LayoutGeometry.kt` | `VideoPlayerView` / `LayoutGlEffect` | `LayoutGlEffect` | **Identical**: Clamps source coordinates strictly inside source bounds. |
| `zoomStateAt()` | `com.example.domain.zoom.ZoomMath.kt` | `ZoomGlEffect` | `ZoomGlEffect` | **Identical**: Smooth logarithmic scale interpolation and boundary-clamped focus coordinates. |
| `CaptionGrouper.group()` | `com.example.domain.caption.CaptionGrouper.kt` | `CaptionCanvas` (in Compose) | `CaptionGlEffect` (bitmap rasterizer) | **Identical**: Deterministic word chunking, weak-word avoidance, orphan merging, and SINGLE_WORD mode. |
| `drawCaptions()` | `com.example.domain.caption.CaptionRenderer.kt` | `CaptionCanvas` on Compose Canvas | `CaptionGlEffect` on Android Canvas | **Identical**: Resolves hierarchical styles (Word override $\to$ Style override $\to$ Template) and draws text, boxes, outlines, and shadows. |
| `RuleBasedKeywordPicker.pick()` | `com.example.domain.caption.KeywordPicker.kt` | Studio Words tab & Preview highlights | Export Caption renderer | **Identical**: Stopword filtering, currency/number detection, emphasis boost, and adjacency constraints. |
| `TimeUtil.parseTimeStringToMs()` | `com.example.util.TimeUtil.kt` | Time input fields & RangeBar | Export range validation | **Identical**: Standardized timestamp parsing across inputs. |

---

## 5. Duplicated Logic Audit

- **Audit Result**: Clean.
- **Finding**: Pre-existing duplication between preview scaling and export scaling was eliminated. Both paths now resolve geometry exclusively through `computeWindowLayer()` in `LayoutGeometry.kt`.
- **Finding**: Caption line-breaking and text formatting are unified in `CaptionGrouper` and `CaptionRenderer`.

---

## 6. Dead Controls Audit

Every user-interactive component in the application is linked to a reactive `StateFlow` and active ViewModel intent:
1. **Layout Screen**:
   - `Fill` / `Fit` / `Split` segmented buttons: Update layout type in real-time.
   - `Height` slider: Adjusts `videoWindow.heightPct` (30% to 100%).
   - `Position` slider: Adjusts `videoWindow.positionY` (0% to 100%) with "Center" snap indicator and button.
   - `Crop edges` button: Toggles 8-handle interactive overlay (4 edge handles + 4 corner handles) directly on the preview.
   - `Corners` slider: Adjusts `videoWindow.cornerRadiusDp` (0 to 32dp).
   - Drag & Pinch gestures on preview: Pan and scale the source inside the video window.
   - `Reset` button: Reverts video window to default dimensions.
   - `Blur` / `Color` / `Gradient` / `Image` background tiles: Open respective parameter selectors (color palette, 2-color gradient angle, or system photo picker).
   - `Save Recipe` / `Apply Recipe` / `Delete Recipe`: Persist and restore complete layout presets.
   - `Apply to all clips` switch: Synchronizes layout settings across all clips in the job.
   - `Safe zone` toggle: Shows/hides social media overlay safe guides.
2. **Captions Screen**:
   - Captions On/Off switch, Transcription quality chips (Fast/Accurate/Best), Custom words add/remove tag list, Sync offset slider (-300ms to +300ms).
3. **Caption Studio Screen**:
   - All 9 bottom tabs (Template, Text, Highlight, Outline & Shadow, Box, Animation, Position, Words, Zoom) modify `CaptionStyleOverrides` with undo/redo history.
   - "Export" triggers sequential background clip rendering.

---

## 7. Vertical Scrolling & Layout Bounds Audit

- **Rule**: Fixed screens; no whole-page vertical scrolling. The preview must occupy $\ge 40\%$ ($\ge 45\%$ in Studio) and the control panel must occupy $\le 38\%$ of the screen height.
- **LayoutScreen**:
  - Top bar + Step progress: ~48dp.
  - Preview container: `Modifier.weight(1f)` with `fillMaxWidth()` and minimum aspect constraint, taking ~52% of vertical viewport.
  - Control panel: Contained within a single rounded `Surface` container (`Modifier.heightIn(max = 280.dp)` on phones, taking ~36% of screen height). Internal controls scroll inside the panel when needed on compact screens.
  - Bottom bar: Fixed `WizardNavBottomBar` with 48dp touch targets.
- **CaptionStudioScreen**:
  - Preview takes ~48% height.
  - Zoom strip takes ~48dp.
  - Bottom tab control panel takes ~36% height.
  - No viewport overflow or clipping.

---

## 8. Mock/Debug Paths Gating & Device Telemetry

- **No Mock Fallbacks in Production Code**:
  - Real Android Media3 Transformer pipeline executes real MP4 encode passes.
  - Real ExoPlayer instances decode source video and display live GL shaders.
  - Background images are saved to internal application storage (`filesDir/backgrounds/`).
- **Gated Debug Affordances**:
  - The **Self-Test & Diagnostics** screen is hidden behind a title click on `WizardStepBar`.

---

## 9. Assets, Fonts & Drawables Audit

- **Google Fonts (OFL)**:
  - 15 preloaded local fonts located in `app/src/main/res/font/`:
    `inter_bold`, `inter_medium`, `montserrat_extrabold`, `poppins_bold`, `dm_sans_bold`, `open_sans_bold`, `roboto_bold`, `figtree_extrabold`, `raleway_extrabold`, `playfair_display_bold`, `playfair_display_bold_italic`, `bebas_neue_regular`, `anton_regular`, `oswald_bold`, `barlow_condensed_bold`, `league_spartan_bold`, `archivo_black_regular`.
  - Typeface resolution via `FontRepository.resolve()` guarantees zero crashes with fallback to `Typeface.DEFAULT_BOLD`.
- **Adaptive Icon**:
  - Custom launcher icons configured in `app/src/main/res/mipmap-*` and `app/src/main/res/drawable/`.

---

## 10. Automated Test Suite Verification

All 66 automated unit tests pass cleanly:
```
BUILD SUCCESSFUL in 15s
33 actionable tasks: 3 executed, 30 up-to-date
66 tests completed, 0 failed
```

### Test Suite Inventory:
1. `TimeUtilTest`: Standard mm:ss parsing, hh:mm:ss parsing, negative time strings, millisecond inputs ("500ms"), digit input roundtrip.
2. `LayoutGeometryTest`: Fill layout destination matching, Fit layout with Blur background, Fit layout with Solid color, VideoWindow invariant tests (source clamping, frame clamping, cover aspect without black bars, corner radius px), legacy Fit migration, Split layout horizontal/vertical.
3. `ZoomMathTest`: Logarithmic scale midpoint, easeInOut monotonicity and boundary slopes, focus coordinate clamping, moment relinking without overlaps, continuous zoomStateAt across move/hold/return.
4. `CaptionGrouperTest`: Sentence punctuation hard breaks, 300ms pause breaks, weak-word avoidance at group boundaries, lead-in/hold timing, syncMs shifting, manual break/join overrides, active group lookup, SINGLE_WORD mode (weak/tiny forward word merging, min duration $\ge 250$ms, 40ms lead-in).
5. `KeywordPickerTest`: Stopword filtering, length $<4$ filtering, currency/number/metric detection, emphasis list prioritization, max keyword constraints ($\le 2$ words, non-adjacent), manual user override honor.
6. `GeometryAndTimeTest`: Time formatting, digits parsing, cropRect pure function, Job JSON serialization, built-in templates inventory count (17 templates), derived caption grouping.
7. `FontSystemTest`: Bundled font inventory and categories, settings hash change verification on font override.
8. `AutoZoomPlannerTest` & `AudioTimingRefinerTest`: Automated moment extraction and speech alignment.
9. `ReviewStageTest`: Review stage state transitions and clip update flows.
10. `WhisperProviderTest`: Offline whisper transcription provider diagnostics.
