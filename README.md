# Clip Farm

Clip Farm is a native Android application built with Kotlin, Jetpack Compose, and Material 3 that turns long-form videos (podcasts, livestreams, webinars) into polished short clips with dynamic animated auto-captions.

## App Flow
Clip Farm uses a full-screen step-by-step wizard (not a cluttered dashboard) with a slim step progress indicator on top and large "Back" / "Next" action buttons on the bottom.

### Step 1: Import
- In-app grid of device videos with thumbnail previews, durations, and titles (sorted newest first).
- Supports Android 13+ (`READ_MEDIA_VIDEO`), Android 14 partial access (`READ_MEDIA_VISUAL_USER_SELECTED`), and Android 12- (`READ_EXTERNAL_STORAGE`).
- Offers zero-permission system Photo Picker via "Browse Files".
- "Try sample clip" option for simulator and debug testing.
- Automatic takePersistableUriPermission and unreadable video relinking.

### Step 2: Clip
- Fixed-layout screen with top video preview and responsive playback controls.
- Zoomable timeline Range Bar with pinch-to-zoom for multi-hour video precision.
- Drag left handle, right handle, or the entire highlighted clip window.
- Quick seek while dragging and exact seek on release.
- Jump buttons (`-30s`, `-5s`, `+5s`, `+30s`).
- In/Out edge controls with "Set" to playhead and an auto-formatting number pad (`10523` -> `1:05:23`).
- Edge nudge buttons (`-1s`, `-0.1s`, `-1f`, `+1f`, `+0.1s`, `+1s`).
- First frame and Last frame thumbnails.
- "Check edges" button that loops 3 seconds around start and 3 seconds around end.
- Multi-clip strip with "+ New Clip at playhead", rename, duplicate, and delete.

### Step 3: Captions
- "Captions" master on/off switch.
- Large 9:16 preview of the clip's frame with live looping sample caption.
- 10 Built-in templates (`BuiltInTemplates.kt`): One Word, Two-Three Words, Karaoke, Highlight Box, Classic Subtitle, Mystery Reveal, Creator Clean, Bounce Talk, Headline Pro, Typewriter.
- 5 Display modes (`DisplayMode`): ONE_WORD, FEW_WORDS, FULL_LINE, TYPEWRITER, PHRASE_REVEAL. Groups are derived on the fly without storing state.
- Size slider (70% to 150%).
- Drag positioning anywhere on preview with visual safe zone guides (top 10%, bottom 20%), horizontal center snapping, and double-tap to reset.
- Pure shared renderer `CaptionRenderer.drawCaptions` used identically in preview and export.
- Parity debug tool: long-press the "3. Captions" step title in the top bar to save a 1080x1920 PNG test frame to the gallery.

### Step 4: Output
- 9:16 vertical crop preview with drag-to-pan, pinch-to-scale, and double-tap reset.
- Pure `cropRect` geometry math ensuring zero black bars and strict source clamping.
- Resolution choices: 720p, 1080p (default), and 1440p (conditional on hardware encoder support).
- Foreground export service (`ClipExportService`) with ongoing notification, per-clip progress, and cancellation.
- MediaStore saving to `Movies/Clip Farm/` with Open and Share intent triggers.

## Bundled TTF Fonts
The following static TTF fonts are bundled in `app/src/main/res/font/`:
- `montserrat_extrabold.ttf` / `montserrat.ttf`
- `poppins_bold.ttf` / `poppins.ttf`
- `inter_bold.ttf` / `inter.ttf`
- `dm_sans_bold.ttf` / `dm_sans.ttf`
- `fredoka_bold.ttf` / `fredoka.ttf`
- `anton_regular.ttf` / `anton.ttf`

## Architecture & Hygiene
- **Architecture**: MVVM with single `MainActivity`, Navigation Compose, and StateFlow.
- **Packages**: `ui`, `data`, `domain`, `player`, `export`, `util`.
- **Clock**: Per-frame UI driven directly by video frame clock (`Choreographer`), never timers.
- **Persistence**: Debounced JSON persistence in internal storage resuming right where the user left off.
- **Design**: Dark flat theme (`#121212` background, `#1C1C1E` surface), `#FACC15` yellow accent, 12dp corners, 48dp+ touch targets, 200ms transitions.

## How to Build & Run in Android Studio
1. Open Android Studio (Ladybug or newer).
2. Choose **File > Open** and select the root directory of this project.
3. Allow Gradle to sync dependencies.
4. Select an Android device or emulator running API 26 or higher.
5. Click **Run > Run 'app'** (`Shift + F10`).
