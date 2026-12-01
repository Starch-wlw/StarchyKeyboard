package com.geminikey.ime

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {

    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 90_000

    sealed class StreamResult {
        data class Success(val fullText: String, val interactionId: String?) : StreamResult()
        data class Error(
            val message: String,
            val statusCode: Int = 0,
            val retryable: Boolean = false
        ) : StreamResult()
    }

    sealed class TestResult {
        data class Success(val replyText: String, val elapsedMs: Long) : TestResult()
        data class Error(val message: String) : TestResult()
    }

    suspend fun streamAsk(
        apiKey: String,
        model: String,
        prompt: String,
        systemPrompt: String,
        previousInteractionId: String?,
        keepContext: Boolean,
        imageBase64: String? = null,
        imageMimeType: String = "image/jpeg",
        onDelta: suspend (String) -> Unit
    ): StreamResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext StreamResult.Error(
                message = "API key is empty. Add it in StarchyCheat Settings.",
                statusCode = 0,
                retryable = false
            )
        }

        val accumulated = StringBuilder()
        var connection: HttpURLConnection? = null
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion {
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }

        try {
            val conn = openConnection(cleanKey, streaming = true)
            connection = conn

            val maxTokens = if (model.trim().startsWith("gemini-4-")) 8192 else 2048
            val body = buildRequestBody(
                model = model,
                input = prompt,
                systemPrompt = systemPrompt,
                previousInteractionId = previousInteractionId,
                keepContext = keepContext,
                stream = true,
                maxOutputTokens = maxTokens,
                isTest = false,
                imageBase64 = imageBase64,
                imageMimeType = imageMimeType
            )

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val statusCode = conn.responseCode
            if (statusCode !in 200..299) {
                val errBody = readStreamSafe(conn.errorStream ?: conn.inputStream)
                return@withContext StreamResult.Error(
                    message = parseErrorMessage(statusCode, errBody),
                    statusCode = statusCode,
                    retryable = isRetryable(statusCode, errBody)
                )
            }

            var latestInteractionId: String? = null

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue

                    val payload = line.substring(5).trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue

                    val event = try {
                        JSONObject(payload)
                    } catch (_: Exception) {
                        continue
                    }

                    when (event.safeString("event_type")) {
                        "interaction.created", "interaction.completed" -> {
                            val id = event.optJSONObject("interaction")?.safeString("id")
                            if (!id.isNullOrBlank()) {
                                latestInteractionId = id
                            }
                        }
                        "step.start" -> {
                            val step = event.optJSONObject("step")
                            if (step != null && step.safeString("type") == "model_output") {
                                val content = step.optJSONArray("content")
                                if (content != null) {
                                    for (j in 0 until content.length()) {
                                        val part = content.optJSONObject(j) ?: continue
                                        if (part.safeString("type") == "text") {
                                            emitStreamText(
                                                part.safeString("text"),
                                                accumulated,
                                                onDelta
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        "step.delta" -> {
                            val delta = event.optJSONObject("delta")
                            if (delta != null && delta.safeString("type") == "text") {
                                emitStreamText(delta.safeString("text"), accumulated, onDelta)
                            }
                        }
                        "error" -> {
                            val errMsg = event.optJSONObject("error")?.safeString("message")
                                ?: "Gemini returned a stream error."
                            return@withContext StreamResult.Error(
                                message = errMsg,
                                statusCode = 0,
                                retryable = accumulated.isEmpty() && isRetryable(0, errMsg)
                            )
                        }
                    }
                }
            }

            val resultText = accumulated.toString()
            if (resultText.isBlank()) {
                StreamResult.Error(
                    message = "Gemini finished with an empty response.",
                    statusCode = 0,
                    retryable = true
                )
            } else {
                StreamResult.Success(resultText, latestInteractionId)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            StreamResult.Error(
                message = e.message ?: "Network error while contacting Gemini.",
                statusCode = 0,
                retryable = accumulated.isEmpty()
            )
        } finally {
            cancelHandle?.dispose()
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun testApiKey(apiKey: String, model: String): TestResult = withContext(Dispatchers.IO) {
        if (model.trim() == PrefsManager.MODEL_OPENROUTER) {
            return@withContext TestResult.Error(
                "OpenRouter selected — test uses Gemini models only. Pick a Gemini model to test your Gemini key."
            )
        }

        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext TestResult.Error("Please paste your Gemini API key first.")
        }

        val startMs = System.currentTimeMillis()
        var connection: HttpURLConnection? = null
        try {
            val conn = openConnection(cleanKey, streaming = false)
            connection = conn

            val body = buildRequestBody(
                model = model,
                input = "Reply with only the word OK.",
                systemPrompt = "",
                previousInteractionId = null,
                keepContext = false,
                stream = false,
                maxOutputTokens = 1024,
                isTest = true
            )

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val statusCode = conn.responseCode
            val responseBody = if (statusCode in 200..299) {
                readStreamSafe(conn.inputStream)
            } else {
                readStreamSafe(conn.errorStream ?: conn.inputStream)
            }

            if (statusCode !in 200..299) {
                return@withContext TestResult.Error(parseErrorMessage(statusCode, responseBody))
            }

            val elapsed = System.currentTimeMillis() - startMs
            val replyText = extractTextFromInteractionJson(responseBody)
            if (replyText.isBlank()) {
                TestResult.Error("Connected (HTTP $statusCode), but response contained no text.")
            } else {
                TestResult.Success(replyText.trim(), elapsed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TestResult.Error(e.message ?: "Connection failed.")
        } finally {
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun openConnection(apiKey: String, streaming: Boolean): HttpURLConnection {
        val url = URL(ENDPOINT)
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("x-goog-api-key", apiKey)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty(
                "Accept",
                if (streaming) "text/event-stream" else "application/json"
            )
        }
    }

    private fun buildRequestBody(
        model: String,
        input: String,
        systemPrompt: String,
        previousInteractionId: String?,
        keepContext: Boolean,
        stream: Boolean,
        maxOutputTokens: Int,
        isTest: Boolean,
        imageBase64: String? = null,
        imageMimeType: String = "image/jpeg"
    ): JSONObject {
        val cleanModel = model.trim().ifBlank { PrefsManager.MODEL_FLASH_LITE }
        val genConfig = JSONObject().apply {
            put("max_output_tokens", maxOutputTokens)
            if (cleanModel.startsWith("gemini-4-")) {
                put("thinking_level", "low")
            }
        }

        return JSONObject().apply {
            put("model", cleanModel)
            if (!imageBase64.isNullOrBlank()) {
                val inputArray = JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("type", "text")
                            put("text", input)
                        }
                    )
                    put(
                        JSONObject().apply {
                            put("type", "image")
                            put("data", imageBase64)
                            put("mime_type", imageMimeType)
                        }
                    )
                }
                put("input", inputArray)
            } else {
                put("input", input)
            }
            if (systemPrompt.isNotBlank()) {
                put("system_instruction", systemPrompt)
            }
            put("stream", stream)
            if (keepContext && !isTest) {
                if (!previousInteractionId.isNullOrBlank()) {
                    put("previous_interaction_id", previousInteractionId)
                }
            } else {
                put("store", false)
            }
            put("generation_config", genConfig)
        }
    }

    private fun extractTextFromInteractionJson(rawJson: String): String {
        val root = JSONObject(rawJson)
        val steps = root.optJSONArray("steps") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: continue
            if (step.safeString("type") != "model_output") continue
            val content = step.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.optJSONObject(j) ?: continue
                if (part.safeString("type") == "text") {
                    part.safeString("text")?.let { sb.append(it) }
                }
            }
        }
        return sb.toString()
    }

    private fun parseErrorMessage(statusCode: Int, rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isNotEmpty()) {
            try {
                val root = JSONObject(trimmed)
                val nestedMsg = root.optJSONObject("error")?.safeString("message")
                if (!nestedMsg.isNullOrBlank()) {
                    return "HTTP $statusCode: $nestedMsg"
                }
                val topMsg = root.safeString("message")
                if (!topMsg.isNullOrBlank()) {
                    return "HTTP $statusCode: $topMsg"
                }
            } catch (_: Exception) {
            }
            return "HTTP $statusCode: ${trimmed.take(240)}"
        }
        return "HTTP $statusCode error from Gemini API."
    }

    private suspend fun emitStreamText(
        text: String?,
        accumulated: StringBuilder,
        onDelta: suspend (String) -> Unit
    ) {
        if (text.isNullOrEmpty()) return
        accumulated.append(text)
        currentCoroutineContext().ensureActive()
        withContext(Dispatchers.Main) {
            onDelta(text)
        }
    }

    private fun isRetryable(code: Int, body: String): Boolean =
        code in setOf(404, 429, 500, 502, 503, 504) ||
            body.contains("RESOURCE_EXHAUSTED") ||
            body.contains("quota", ignoreCase = true) ||
            body.contains("rate limit", ignoreCase = true) ||
            body.contains("overloaded", ignoreCase = true) ||
            body.contains("UNAVAILABLE")

    private fun readStreamSafe(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return try {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }

    private fun JSONObject.safeString(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null
}
