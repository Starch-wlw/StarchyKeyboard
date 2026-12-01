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

object OpenRouterClient {

    private const val ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 90_000

    suspend fun streamChat(
        apiKey: String,
        model: String,
        prompt: String,
        systemPrompt: String,
        history: List<Pair<String, String>>,
        imageBase64: String? = null,
        imageMimeType: String = "image/jpeg",
        onDelta: suspend (String) -> Unit
    ): GeminiClient.StreamResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext GeminiClient.StreamResult.Error(
                message = "OpenRouter key is empty. Add it in StarchyCheat Settings.",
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
            val conn = openConnection(cleanKey)
            connection = conn

            val cleanModel = model.trim().ifBlank { PrefsManager.DEFAULT_OPENROUTER_MODEL }
            val body = buildRequestBody(
                model = cleanModel,
                prompt = prompt,
                systemPrompt = systemPrompt,
                history = history,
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
                return@withContext GeminiClient.StreamResult.Error(
                    message = parseErrorMessage(statusCode, errBody),
                    statusCode = statusCode,
                    retryable = statusCode in setOf(408, 429, 500, 502, 503, 504)
                )
            }

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (line.startsWith(":") || !line.startsWith("data:")) continue

                    val payload = line.substring(5).trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue

                    val chunk = try {
                        JSONObject(payload)
                    } catch (_: Exception) {
                        continue
                    }

                    if (chunk.has("error") && !chunk.isNull("error")) {
                        val errObj = chunk.optJSONObject("error")
                        val errMsg = errObj?.safeString("message")
                            ?: chunk.safeString("error")
                            ?: "OpenRouter returned a stream error."
                        val errCode = errObj?.optInt("code", 0) ?: 0
                        return@withContext GeminiClient.StreamResult.Error(
                            message = errMsg,
                            statusCode = errCode,
                            retryable = accumulated.isEmpty()
                        )
                    }

                    val choices = chunk.optJSONArray("choices") ?: continue
                    val firstChoice = choices.optJSONObject(0) ?: continue
                    val delta = firstChoice.optJSONObject("delta") ?: continue
                    val text = delta.safeString("content")
                    if (!text.isNullOrEmpty()) {
                        accumulated.append(text)
                        currentCoroutineContext().ensureActive()
                        withContext(Dispatchers.Main) {
                            onDelta(text)
                        }
                    }
                }
            }

            val resultText = accumulated.toString()
            if (resultText.isBlank()) {
                GeminiClient.StreamResult.Error(
                    message = "OpenRouter finished with an empty response.",
                    statusCode = 0,
                    retryable = accumulated.isEmpty()
                )
            } else {
                GeminiClient.StreamResult.Success(resultText, interactionId = null)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            GeminiClient.StreamResult.Error(
                message = e.message ?: "Network error while contacting OpenRouter.",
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

    private fun openConnection(apiKey: String): HttpURLConnection {
        val url = URL(ENDPOINT)
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("HTTP-Referer", "https://github.com/starchy/starchycheat")
            setRequestProperty("X-Title", "StarchyCheat")
        }
    }

    private fun buildRequestBody(
        model: String,
        prompt: String,
        systemPrompt: String,
        history: List<Pair<String, String>>,
        imageBase64: String?,
        imageMimeType: String
    ): JSONObject {
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(
                JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                }
            )
        }

        for ((userMsg, assistantMsg) in history) {
            if (userMsg.isNotBlank()) {
                messages.put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", userMsg)
                    }
                )
            }
            if (assistantMsg.isNotBlank()) {
                messages.put(
                    JSONObject().apply {
                        put("role", "assistant")
                        put("content", assistantMsg)
                    }
                )
            }
        }

        val finalUserMsg = JSONObject().apply {
            put("role", "user")
            if (!imageBase64.isNullOrBlank()) {
                val contentArray = JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("type", "text")
                            put("text", prompt)
                        }
                    )
                    put(
                        JSONObject().apply {
                            put("type", "image_url")
                            put(
                                "image_url",
                                JSONObject().apply {
                                    put("url", "data:$imageMimeType;base64,$imageBase64")
                                }
                            )
                        }
                    )
                }
                put("content", contentArray)
            } else {
                put("content", prompt)
            }
        }
        messages.put(finalUserMsg)

        return JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("max_tokens", 2048)
            put("messages", messages)
        }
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
        return "HTTP $statusCode error from OpenRouter API."
    }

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
