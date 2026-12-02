package com.example.util

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

sealed class ApiKeyStatus {
    data object NotSet : ApiKeyStatus()
    data object Saved : ApiKeyStatus()
    data object Testing : ApiKeyStatus()
    data class Verified(val message: String = "Saved · Key verified") : ApiKeyStatus()
    data class Removed(val message: String = "Key removed") : ApiKeyStatus()
    data class Error(val message: String) : ApiKeyStatus()

    val statusText: String
        get() = when (this) {
            NotSet -> "Not set"
            Saved -> "Saved"
            Testing -> "Testing key..."
            is Verified -> message
            is Removed -> message
            is Error -> message
        }
}

interface KeyValueStorageBackend {
    fun initializationError(): String? = null
    fun getString(key: String): String
    fun putString(key: String, value: String)
    fun remove(key: String)
}

internal class InMemoryKeyStorageBackend : KeyValueStorageBackend {
    private val map = ConcurrentHashMap<String, String>()
    override fun getString(key: String): String = map[key].orEmpty()
    override fun putString(key: String, value: String) {
        map[key] = value
    }
    override fun remove(key: String) {
        map.remove(key)
    }
}

/**
 * Secure on-device store for user-entered API keys backed by EncryptedSharedPreferences.
 * Keys are never logged or included in diagnostics.
 */
class SecureApiKeyStore internal constructor(
    private val backend: KeyValueStorageBackend
) {
    constructor(context: Context) : this(createEncryptedBackend(context.applicationContext))

    private val _geminiStorageError = MutableStateFlow<String?>(null)
    val geminiStorageError: StateFlow<String?> = _geminiStorageError.asStateFlow()

    private val _transcriptionStorageError = MutableStateFlow<String?>(null)
    val transcriptionStorageError: StateFlow<String?> = _transcriptionStorageError.asStateFlow()

    private val _geminiKeyStatus = MutableStateFlow(initialStatusFor(KEY_GEMINI, isGemini = true))
    val geminiKeyStatus: StateFlow<ApiKeyStatus> = _geminiKeyStatus.asStateFlow()

    private val _transcriptionKeyStatus = MutableStateFlow(initialStatusFor(KEY_TRANSCRIPTION, isGemini = false))
    val transcriptionKeyStatus: StateFlow<ApiKeyStatus> = _transcriptionKeyStatus.asStateFlow()

    private fun initialStatusFor(storageKey: String, isGemini: Boolean): ApiKeyStatus {
        val initErr = backend.initializationError()?.let { ApiKeyErrorFormatter.redactApiKeys(it) }
        if (!initErr.isNullOrBlank()) {
            setStorageError(isGemini, initErr)
            return ApiKeyStatus.NotSet
        }
        return try {
            val existing = backend.getString(storageKey)
            setStorageError(isGemini, null)
            if (existing.isNotBlank()) ApiKeyStatus.Saved else ApiKeyStatus.NotSet
        } catch (t: Throwable) {
            val msg = formatStorageError("read", t)
            setStorageError(isGemini, msg)
            AppErrorReporter.report(
                source = if (isGemini) SOURCE_GEMINI_KEY else SOURCE_TRANSCRIPTION_KEY,
                throwable = t,
                userMessage = msg,
                showBanner = true
            )
            ApiKeyStatus.NotSet
        }
    }

    private fun setStorageError(isGemini: Boolean, error: String?) {
        if (isGemini) {
            _geminiStorageError.value = error
        } else {
            _transcriptionStorageError.value = error
        }
    }

    fun getGeminiApiKey(): String {
        val initErr = backend.initializationError()?.let { ApiKeyErrorFormatter.redactApiKeys(it) }
        if (!initErr.isNullOrBlank()) {
            _geminiStorageError.value = initErr
            if (_geminiKeyStatus.value is ApiKeyStatus.Saved || _geminiKeyStatus.value is ApiKeyStatus.Verified) {
                _geminiKeyStatus.value = ApiKeyStatus.NotSet
            }
            return ""
        }
        return try {
            val value = ApiKeyErrorFormatter.normalizePastedApiKey(backend.getString(KEY_GEMINI))
            _geminiStorageError.value = null
            value
        } catch (t: Throwable) {
            val msg = formatStorageError("read", t)
            _geminiStorageError.value = msg
            _geminiKeyStatus.value = ApiKeyStatus.NotSet
            AppErrorReporter.report(SOURCE_GEMINI_KEY, t, msg)
            ""
        }
    }

    fun getTranscriptionApiKey(): String {
        val initErr = backend.initializationError()?.let { ApiKeyErrorFormatter.redactApiKeys(it) }
        if (!initErr.isNullOrBlank()) {
            _transcriptionStorageError.value = initErr
            if (_transcriptionKeyStatus.value is ApiKeyStatus.Saved || _transcriptionKeyStatus.value is ApiKeyStatus.Verified) {
                _transcriptionKeyStatus.value = ApiKeyStatus.NotSet
            }
            return ""
        }
        return try {
            val value = ApiKeyErrorFormatter.normalizePastedApiKey(backend.getString(KEY_TRANSCRIPTION))
            _transcriptionStorageError.value = null
            value
        } catch (t: Throwable) {
            val msg = formatStorageError("read", t)
            _transcriptionStorageError.value = msg
            _transcriptionKeyStatus.value = ApiKeyStatus.NotSet
            AppErrorReporter.report(SOURCE_TRANSCRIPTION_KEY, t, msg)
            ""
        }
    }

    fun isGeminiKeyConfigured(): Boolean = getGeminiApiKey().isNotEmpty()

    fun isTranscriptionKeyConfigured(): Boolean = getTranscriptionApiKey().isNotEmpty()

    fun saveGeminiApiKey(rawKey: String) {
        val clean = ApiKeyErrorFormatter.normalizePastedApiKey(rawKey)
        if (clean.isEmpty()) {
            clearGeminiApiKey()
            return
        }
        try {
            backend.putString(KEY_GEMINI, clean)
            _geminiStorageError.value = null
            _geminiKeyStatus.value = ApiKeyStatus.Saved
            AppErrorReporter.resolve(SOURCE_GEMINI_KEY)
        } catch (t: Throwable) {
            val formatted = formatStorageError("save", t)
            val initErr = backend.initializationError()?.let { ApiKeyErrorFormatter.redactApiKeys(it) }
            val msg = if (formatted.isNotBlank()) formatted else (initErr ?: "Failed to save key.")
            AppErrorReporter.report(SOURCE_GEMINI_KEY, t, msg)
            _geminiKeyStatus.value = ApiKeyStatus.Error(msg)
        }
    }

    fun clearGeminiApiKey() {
        try {
            backend.remove(KEY_GEMINI)
            _geminiStorageError.value = null
            _geminiKeyStatus.value = ApiKeyStatus.NotSet
        } catch (t: Throwable) {
            val formatted = formatStorageError("clear", t)
            val initErr = backend.initializationError()?.let { ApiKeyErrorFormatter.redactApiKeys(it) }
            val msg = if (formatted.isNotBlank()) formatted else (initErr ?: "Failed to clear key.")
            AppErrorReporter.report(SOURCE_GEMINI_KEY, t, msg)
            _geminiKeyStatus.value = ApiKeyStatus.Error(msg)
        }
    }

    fun setGeminiKeyRemovedNotice(message: String = "Key removed") {
        _geminiKeyStatus.value = ApiKeyStatus.Removed(message)
    }

    fun setGeminiTestRunning() {
        _geminiKeyStatus.value = ApiKeyStatus.Testing
    }

    fun setGeminiTestResult(
        success: Boolean,
        errorMessage: String? = null,
        verifiedMessage: String = "Saved · Key verified"
    ) {
        if (success) {
            _geminiKeyStatus.value = ApiKeyStatus.Verified(verifiedMessage)
            AppErrorReporter.resolve(SOURCE_GEMINI_KEY)
        } else {
            val msg = ApiKeyErrorFormatter.redactApiKeys(
                errorMessage?.takeIf { it.isNotBlank() } ?: "Key test failed."
            )
            _geminiKeyStatus.value = ApiKeyStatus.Error(msg)
        }
    }

    fun saveTranscriptionApiKey(rawKey: String) {
        val clean = ApiKeyErrorFormatter.normalizePastedApiKey(rawKey)
        if (clean.isEmpty()) {
            clearTranscriptionApiKey()
            return
        }
        try {
            backend.putString(KEY_TRANSCRIPTION, clean)
            _transcriptionStorageError.value = null
            _transcriptionKeyStatus.value = ApiKeyStatus.Saved
            AppErrorReporter.resolve("CloudTranscription")
            AppErrorReporter.resolve("MainViewModel.Transcription")
            AppErrorReporter.resolve(SOURCE_TRANSCRIPTION_KEY)
        } catch (t: Throwable) {
            val formatted = formatStorageError("save", t)
            val initErr = backend.initializationError()?.let { ApiKeyErrorFormatter.redactApiKeys(it) }
            val msg = if (formatted.isNotBlank()) formatted else (initErr ?: "Failed to save key.")
            AppErrorReporter.report(SOURCE_TRANSCRIPTION_KEY, t, msg)
            _transcriptionKeyStatus.value = ApiKeyStatus.Error(msg)
        }
    }

    fun clearTranscriptionApiKey() {
        try {
            backend.remove(KEY_TRANSCRIPTION)
            _transcriptionStorageError.value = null
            _transcriptionKeyStatus.value = ApiKeyStatus.NotSet
        } catch (t: Throwable) {
            val formatted = formatStorageError("clear", t)
            val initErr = backend.initializationError()?.let { ApiKeyErrorFormatter.redactApiKeys(it) }
            val msg = if (formatted.isNotBlank()) formatted else (initErr ?: "Failed to clear key.")
            AppErrorReporter.report(SOURCE_TRANSCRIPTION_KEY, t, msg)
            _transcriptionKeyStatus.value = ApiKeyStatus.Error(msg)
        }
    }

    fun setTranscriptionKeyRemovedNotice(message: String = "Key removed") {
        _transcriptionKeyStatus.value = ApiKeyStatus.Removed(message)
    }

    fun setTranscriptionTestRunning() {
        _transcriptionKeyStatus.value = ApiKeyStatus.Testing
    }

    fun setTranscriptionTestResult(
        success: Boolean,
        errorMessage: String? = null,
        verifiedMessage: String = "Saved · Key verified"
    ) {
        if (success) {
            _transcriptionKeyStatus.value = ApiKeyStatus.Verified(verifiedMessage)
            AppErrorReporter.resolve("CloudTranscription")
            AppErrorReporter.resolve(SOURCE_TRANSCRIPTION_KEY)
        } else {
            val msg = ApiKeyErrorFormatter.redactApiKeys(
                errorMessage?.takeIf { it.isNotBlank() } ?: "Key test failed."
            )
            _transcriptionKeyStatus.value = ApiKeyStatus.Error(msg)
        }
    }

    companion object {
        private const val TAG = "SecureApiKeyStore"
        private const val PREFS_FILE_NAME = "clip_farm_secure_api_keys"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_TRANSCRIPTION = "transcription_api_key"
        const val SOURCE_GEMINI_KEY = "SecureApiKeyStore.Gemini"
        const val SOURCE_TRANSCRIPTION_KEY = "SecureApiKeyStore.Transcription"
        const val GEMINI_AI_STUDIO_URL = "https://aistudio.google.com/apikey"

        internal fun formatStorageError(action: String, t: Throwable): String {
            val rawDetail = t.localizedMessage?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            val detail = ApiKeyErrorFormatter.redactApiKeys(rawDetail)
            return "Encrypted storage $action failed: $detail"
        }

        private fun isRobolectricEnvironment(): Boolean {
            return android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        }

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        private fun createEncryptedBackend(context: Context): KeyValueStorageBackend {
            return try {
                val prefs = createEncryptedPrefs(context)
                EncryptedPrefsBackend(prefs)
            } catch (t: Throwable) {
                if (isRobolectricEnvironment()) {
                    Log.w(TAG, "EncryptedSharedPreferences unavailable in Robolectric (${t.javaClass.simpleName}); using volatile test store")
                    InMemoryKeyStorageBackend()
                } else {
                    val err = formatStorageError("init", t)
                    Log.e(TAG, err)
                    AppErrorReporter.report(SOURCE_GEMINI_KEY, t, err)
                    RecoverableEncryptedBackend(context, err) {
                        context.deleteSharedPreferences(PREFS_FILE_NAME)
                        EncryptedPrefsBackend(createEncryptedPrefs(context))
                    }
                }
            }
        }
    }
}

private class EncryptedPrefsBackend(
    private val prefs: SharedPreferences
) : KeyValueStorageBackend {
    override fun getString(key: String): String = prefs.getString(key, "").orEmpty()

    override fun putString(key: String, value: String) {
        val committed = prefs.edit().putString(key, value).commit()
        if (!committed) {
            throw IllegalStateException("EncryptedSharedPreferences failed to commit key.")
        }
    }

    override fun remove(key: String) {
        val committed = prefs.edit().remove(key).commit()
        if (!committed) {
            throw IllegalStateException("EncryptedSharedPreferences failed to clear key.")
        }
    }
}

/**
 * Surfaces the real EncryptedSharedPreferences init error on startup/read (e.g. Keystore mismatch
 * after reinstall) while treating unreadable saved keys as Not set, yet allows the user to save a
 * fresh key by recreating the encrypted store when they explicitly tap Save.
 */
private class RecoverableEncryptedBackend(
    private val context: Context,
    @Volatile private var initErrorMessage: String?,
    private val recreateDelegate: () -> KeyValueStorageBackend
) : KeyValueStorageBackend {
    @Volatile
    private var recovered: KeyValueStorageBackend? = null

    override fun initializationError(): String? = if (recovered == null) initErrorMessage else null

    override fun getString(key: String): String {
        val rec = recovered ?: return ""
        return rec.getString(key)
    }

    override fun putString(key: String, value: String) {
        val target = recovered ?: recreateDelegate().also {
            recovered = it
            initErrorMessage = null
        }
        target.putString(key, value)
    }

    override fun remove(key: String) {
        val rec = recovered
        if (rec != null) {
            rec.remove(key)
        } else {
            context.deleteSharedPreferences("clip_farm_secure_api_keys")
            initErrorMessage = null
        }
    }
}
