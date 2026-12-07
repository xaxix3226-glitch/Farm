package com.example.domain

/**
 * Ordered registry of Gemini models and in-memory fallback state.
 * Resets on app restart.
 */
object GeminiModels {
    val models: List<String> = listOf(
        "gemini-3.5-flash",
        "gemini-3.5-flash-lite",
        "gemini-3-flash-preview"
    )

    val fallbackStatusCodes: Set<Int> = setOf(404, 429, 500, 502, 503, 504)
    val nonFallbackStatusCodes: Set<Int> = setOf(400, 401, 403)

    @Volatile
    var lastSucceededModel: String? = null

    val defaultModelId: String
        get() = models.first()

    val defaultEndpointUrl: String
        get() = endpointFor(defaultModelId)

    fun endpointFor(modelId: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"

    fun orderedModels(): List<String> {
        val preferred = lastSucceededModel
        if (preferred.isNullOrBlank() || preferred !in models || preferred == models.first()) {
            return models
        }
        return listOf(preferred) + models.filter { it != preferred }
    }

    fun shouldFallback(statusCode: Int): Boolean = statusCode in fallbackStatusCodes

    fun recordSuccess(modelId: String) {
        if (modelId in models) {
            lastSucceededModel = modelId
        }
    }

    fun resetLastSucceededModel() {
        lastSucceededModel = null
    }
}
