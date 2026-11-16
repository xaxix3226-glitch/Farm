# ProGuard and R8 rules for Clip Farm

# Preserve line numbers and source file for crash reporting
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes InnerClasses,EnclosingMethod

# -----------------------------------------------------------------------------
# 1. WHISPER JNI & NATIVE INTERFACES
# -----------------------------------------------------------------------------
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

-keep class com.example.domain.WhisperNative { *; }
-keep class com.example.domain.WhisperWordJni { *; }
-keep class com.example.domain.transcription.whisper.** { *; }

# -----------------------------------------------------------------------------
# 2. MEDIA3 (EXOPLAYER, TRANSFORMER, EFFECTS)
# -----------------------------------------------------------------------------
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# -----------------------------------------------------------------------------
# 3. KOTLINX.SERIALIZATION & DATA MODELS
# -----------------------------------------------------------------------------
-keepattributes *Annotation*,InnerClasses
-dontwarn kotlinx.serialization.**
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class * {
    companion object;
}
-keep class com.example.domain.model.** { *; }
-keep class com.example.export.** { *; }

# -----------------------------------------------------------------------------
# 4. ANDROIDX & JETPACK COMPOSE RUNTIME
# -----------------------------------------------------------------------------
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# -----------------------------------------------------------------------------
# 5. ROOM & MOSHI
# -----------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.**
-keep class com.squareup.moshi.** { *; }
-dontwarn com.squareup.moshi.**
