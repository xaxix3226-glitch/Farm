package com.example

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.example.domain.ClipAudioRange
import com.example.domain.WhisperModelMemoryException
import com.example.domain.WhisperProvider
import com.example.domain.transcription.ModelDownloadState
import com.example.domain.transcription.WhisperModelManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.lang.reflect.Proxy
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

class WhisperModelsAndFallbackTest {

    private lateinit var tempFilesDir: File
    private lateinit var prefsStore: ConcurrentHashMap<String, String>
    private lateinit var testContext: Context

    @Before
    fun setUp() {
        tempFilesDir = Files.createTempDirectory("whisper_test_files").toFile()
        prefsStore = ConcurrentHashMap()
        testContext = createTestContext(tempFilesDir, prefsStore)
    }

    private fun createTestContext(
        filesDir: File,
        prefsMap: ConcurrentHashMap<String, String>
    ): Context {
        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getString" -> {
                    val key = args[0] as String
                    val def = args[1] as? String
                    prefsMap[key] ?: def
                }
                "edit" -> createEditor(prefsMap)
                else -> null
            }
        } as SharedPreferences

        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = filesDir
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
            override fun getPackageName(): String = "com.example"
            override fun getSystemService(name: String): Any? = null
        }
    }

    private fun createEditor(prefsMap: ConcurrentHashMap<String, String>): SharedPreferences.Editor {
        val staged = HashMap<String, String?>()
        return Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)
        ) { proxy, method, args ->
            when (method.name) {
                "putString" -> {
                    staged[args[0] as String] = args[1] as? String
                    proxy
                }
                "remove" -> {
                    staged[args[0] as String] = null
                    proxy
                }
                "apply", "commit" -> {
                    staged.forEach { (k, v) ->
                        if (v == null) prefsMap.remove(k) else prefsMap[k] = v
                    }
                    true
                }
                else -> proxy
            }
        } as SharedPreferences.Editor
    }

    @Test
    fun availableModels_exposesFourQuantizedModelsWithExactNotesAndWarningOnMedium() {
        val manager = WhisperModelManager(testContext)
        val models = manager.availableModels
        assertEquals(4, models.size)

        val tiny = models[0]
        val base = models[1]
        val small = models[2]
        val medium = models[3]

        assertEquals("Tiny", tiny.displayName)
        assertEquals("Fastest, lowest accuracy", tiny.speedNote)
        assertTrue(tiny.fileName.contains("q5_1"))

        assertEquals("Base", base.displayName)
        assertEquals("Fast, basic accuracy", base.speedNote)
        assertTrue(base.fileName.contains("q5_1"))

        assertEquals("Small", small.displayName)
        assertEquals("Recommended, much more accurate", small.speedNote)
        assertTrue(small.fileName.contains("q5_1"))

        assertEquals("Medium", medium.displayName)
        assertEquals("Most accurate, slow, large download", medium.speedNote)
        assertTrue(medium.fileName.contains("q5_"))
        assertNotNull(medium.warningNote)
        assertTrue(medium.warningNote!!.contains("memory", ignoreCase = true))
        assertTrue(medium.warningNote!!.contains("slow", ignoreCase = true))
    }

    @Test
    fun selectModel_persistsLastChoiceAcrossManagerInstances() {
        val manager1 = WhisperModelManager(testContext)
        assertEquals("fast", manager1.selectedModelId.value)

        manager1.selectModel(WhisperModelManager.MODEL_ID_SMALL)
        assertEquals(WhisperModelManager.MODEL_ID_SMALL, manager1.selectedModelId.value)

        val manager2 = WhisperModelManager(testContext)
        assertEquals(WhisperModelManager.MODEL_ID_SMALL, manager2.selectedModelId.value)

        manager2.selectModel(WhisperModelManager.MODEL_ID_MEDIUM)
        val manager3 = WhisperModelManager(testContext)
        assertEquals(WhisperModelManager.MODEL_ID_MEDIUM, manager3.selectedModelId.value)
    }

    @Test
    fun cancelDownload_stopsActiveDownloadCleansPartFileAndResetsToIdle() = runBlocking {
        val manager = WhisperModelManager(testContext).apply {
            onlineAllowedCheck = { _, _ -> null }
        }
        val startedGate = CompletableDeferred<Unit>()
        val releaseGate = CompletableDeferred<Unit>()

        manager.connectionFactory = {
            object : HttpURLConnection(URL("https://example.com/ggml-small-q5_1.bin")) {
                override fun disconnect() {
                    releaseGate.complete(Unit)
                }
                override fun usingProxy(): Boolean = false
                override fun connect() {}
                override fun getResponseCode(): Int = HTTP_OK
                override fun getContentLengthLong(): Long = 190_085_487L
                override fun getInputStream(): InputStream = object : InputStream() {
                    override fun read(): Int = -1
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        startedGate.complete(Unit)
                        runBlocking { releaseGate.await() }
                        return -1
                    }
                }
            }
        }

        val dlJob = launch(Dispatchers.Default) {
            try {
                manager.downloadModel(WhisperModelManager.MODEL_ID_SMALL, allowMobileData = true)
            } catch (_: kotlinx.coroutines.CancellationException) {
            }
        }
        startedGate.await()
        assertTrue(manager.activeDownloadIds.value.contains(WhisperModelManager.MODEL_ID_SMALL))

        manager.cancelDownload(WhisperModelManager.MODEL_ID_SMALL)
        dlJob.join()

        assertFalse(manager.activeDownloadIds.value.contains(WhisperModelManager.MODEL_ID_SMALL))
        assertEquals(ModelDownloadState.Idle, manager.downloadStates.value[WhisperModelManager.MODEL_ID_SMALL])
        assertEquals(WhisperModelManager.MODEL_ID_TINY, manager.selectedModelId.value)
        val partFile = File(File(tempFilesDir, "whisper_models"), "${manager.modelSmall.fileName}.part")
        assertFalse(partFile.exists())
    }

    @Test
    fun downloadFailure_keepsPreviousSelectedModelAndShowsRealErrorMessage() = runBlocking {
        val manager = WhisperModelManager(testContext).apply {
            onlineAllowedCheck = { _, _ -> null }
        }
        manager.selectModel(WhisperModelManager.MODEL_ID_BASE)

        manager.connectionFactory = {
            object : HttpURLConnection(URL("https://example.com/ggml-medium-q5_0.bin")) {
                override fun disconnect() {}
                override fun usingProxy(): Boolean = false
                override fun connect() {}
                override fun getResponseCode(): Int = 503
                override fun getResponseMessage(): String = "Service Unavailable"
                override fun getInputStream(): InputStream = throw AssertionError("Should not open stream on 503")
            }
        }

        manager.downloadModel(WhisperModelManager.MODEL_ID_MEDIUM, allowMobileData = true)

        assertEquals(WhisperModelManager.MODEL_ID_BASE, manager.selectedModelId.value)
        val err = manager.downloadStates.value[WhisperModelManager.MODEL_ID_MEDIUM] as? ModelDownloadState.Error
        assertNotNull(err)
        assertTrue(err!!.message.contains("503"))
        assertTrue(err.canRetry)
    }

    @Test
    fun mediumMemoryFailure_keepsModelFileShowsErrorAndFallsBackToSmall() = runBlocking {
        val manager = WhisperModelManager(testContext)
        val mediumFile = manager.getModelFile(WhisperModelManager.MODEL_ID_MEDIUM)
        mediumFile.parentFile?.mkdirs()
        RandomAccessFile(mediumFile, "rw").use { it.setLength(manager.modelMedium.estimatedSizeBytes) }
        manager.refreshDownloadedModels()
        manager.selectModel(WhisperModelManager.MODEL_ID_MEDIUM)

        val provider = WhisperProvider(testContext, manager).apply {
            nativeLoadedCheck = { true }
            initContextFn = { throw OutOfMemoryError("Failed to allocate native tensor buffer") }
            audioExtractorFn = { _, _, _, _, _ ->
                FloatArray(16_000) { idx -> kotlin.math.sin(idx * 0.1f) * 0.5f }
            }
        }

        var caught: Throwable? = null
        try {
            provider.transcribeDetailed(
                ClipAudioRange("content://media/external/video/media/1", 0L, 1000L)
            )
        } catch (t: Throwable) {
            caught = t
        }

        assertTrue("Expected WhisperModelMemoryException, got $caught", caught is WhisperModelMemoryException)
        val memEx = caught as WhisperModelMemoryException
        assertEquals(WhisperModelManager.MODEL_ID_SMALL, memEx.fallbackModelId)
        assertTrue(memEx.message!!.contains("memory", ignoreCase = true))
        assertTrue("Medium file should NOT be deleted as corrupted on OOM", mediumFile.exists())
        assertEquals(WhisperModelManager.MODEL_ID_SMALL, manager.selectedModelId.value)
        val errState = manager.downloadStates.value[WhisperModelManager.MODEL_ID_MEDIUM] as? ModelDownloadState.Error
        assertNotNull(errState)
        assertTrue(errState!!.message.contains("memory", ignoreCase = true))
    }
}
