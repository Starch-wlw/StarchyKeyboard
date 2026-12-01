package com.geminikey.ime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AiRouter {

    private val GEMINI_FALLBACK_ORDER = listOf(
        PrefsManager.MODEL_HYDROGEN,
        PrefsManager.MODEL_ARGON,
        PrefsManager.MODEL_FLASH_LITE
    )

    data class RoutedResult(
        val result: GeminiClient.StreamResult,
        val modelUsed: String,
        val switchedFrom: String?
    )

    fun buildChain(
        primary: String,
        autoFallback: Boolean,
        hasOpenRouterKey: Boolean
    ): List<String> {
        val cleanPrimary = primary.trim().ifBlank { PrefsManager.MODEL_FLASH_LITE }
        if (!autoFallback) {
            return listOf(cleanPrimary)
        }

        val raw = ArrayList<String>(5)
        raw.add(cleanPrimary)
        raw.addAll(GEMINI_FALLBACK_ORDER)
        if (hasOpenRouterKey && cleanPrimary != PrefsManager.MODEL_OPENROUTER) {
            raw.add(PrefsManager.MODEL_OPENROUTER)
        }

        val deduped = LinkedHashSet<String>()
        for (item in raw) {
            if (item == PrefsManager.MODEL_OPENROUTER && !hasOpenRouterKey) continue
            deduped.add(item)
        }
        return if (deduped.isEmpty()) listOf(cleanPrimary) else deduped.toList()
    }

    suspend fun ask(
        prefs: PrefsManager,
        prompt: String,
        systemPrompt: String,
        previousInteractionId: String?,
        keepContext: Boolean,
        history: List<Pair<String, String>>,
        imageBase64: String? = null,
        imageMimeType: String = "image/jpeg",
        onSwitch: suspend (from: String, to: String) -> Unit,
        onDelta: suspend (String) -> Unit
    ): RoutedResult {
        val chain = buildChain(
            primary = prefs.model,
            autoFallback = prefs.autoFallback,
            hasOpenRouterKey = prefs.openRouterKey.isNotBlank()
        )

        for (index in chain.indices) {
            val current = chain[index]
            var streamedAny = false
            val wrappedDelta: suspend (String) -> Unit = { delta ->
                if (delta.isNotEmpty()) {
                    streamedAny = true
                }
                onDelta(delta)
            }

            val res = if (current == PrefsManager.MODEL_OPENROUTER) {
                OpenRouterClient.streamChat(
                    apiKey = prefs.openRouterKey,
                    model = prefs.openRouterModel,
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    history = history,
                    imageBase64 = imageBase64,
                    imageMimeType = imageMimeType,
                    onDelta = wrappedDelta
                )
            } else {
                GeminiClient.streamAsk(
                    apiKey = prefs.apiKey,
                    model = current,
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    previousInteractionId = if (index == 0) previousInteractionId else null,
                    keepContext = keepContext,
                    imageBase64 = imageBase64,
                    imageMimeType = imageMimeType,
                    onDelta = wrappedDelta
                )
            }

            val switchedFrom = if (index > 0) chain.first() else null
            when (res) {
                is GeminiClient.StreamResult.Success -> {
                    return RoutedResult(
                        result = res,
                        modelUsed = current,
                        switchedFrom = switchedFrom
                    )
                }

                is GeminiClient.StreamResult.Error -> {
                    val isLast = index == chain.lastIndex
                    if (!res.retryable || streamedAny || isLast) {
                        val finalError = if (index > 0 && isLast) {
                            res.copy(message = "All models hit limits. Last error: ${res.message}")
                        } else {
                            res
                        }
                        return RoutedResult(
                            result = finalError,
                            modelUsed = current,
                            switchedFrom = switchedFrom
                        )
                    }
                    val next = chain[index + 1]
                    withContext(Dispatchers.Main) {
                        onSwitch(current, next)
                    }
                }
            }
        }

        return RoutedResult(
            result = GeminiClient.StreamResult.Error("No model available."),
            modelUsed = prefs.model,
            switchedFrom = null
        )
    }
}
