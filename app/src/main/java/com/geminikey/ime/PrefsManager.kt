package com.geminikey.ime

import android.content.Context

class PrefsManager(context: Context) {

    private val prefs = context.getSharedPreferences("geminikey_prefs", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var model: String
        get() = prefs.getString(KEY_MODEL, MODEL_FLASH_LITE)
            ?.takeIf { it.isNotBlank() } ?: MODEL_FLASH_LITE
        set(value) = prefs.edit().putString(
            KEY_MODEL,
            value.trim().ifBlank { MODEL_FLASH_LITE }
        ).apply()

    var systemPrompt: String
        get() {
            val saved = prefs.getString(KEY_SYSTEM_PROMPT, null)
            return if (saved.isNullOrBlank() || saved.trim() == LEGACY_DEFAULT_SYSTEM_PROMPT) {
                DEFAULT_SYSTEM_PROMPT
            } else {
                saved
            }
        }
        set(value) = prefs.edit().putString(KEY_SYSTEM_PROMPT, value.trim()).apply()

    var keepContext: Boolean
        get() = prefs.getBoolean(KEY_KEEP_CONTEXT, true)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_CONTEXT, value).apply()

    var autoCloseAfterInsert: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CLOSE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CLOSE, value).apply()

    var autoAnswerOnCrop: Boolean
        get() = prefs.getBoolean(KEY_AUTO_ANSWER_CROP, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_ANSWER_CROP, value).apply()

    var hapticFeedback: Boolean
        get() = prefs.getBoolean(KEY_HAPTIC, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTIC, value).apply()

    var autoFallback: Boolean
        get() = prefs.getBoolean(KEY_AUTO_FALLBACK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_FALLBACK, value).apply()

    var openRouterKey: String
        get() = prefs.getString(KEY_OPENROUTER_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_OPENROUTER_KEY, value.trim()).apply()

    var openRouterModel: String
        get() = prefs.getString(KEY_OPENROUTER_MODEL, DEFAULT_OPENROUTER_MODEL)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_OPENROUTER_MODEL
        set(value) = prefs.edit().putString(
            KEY_OPENROUTER_MODEL,
            value.trim().ifBlank { DEFAULT_OPENROUTER_MODEL }
        ).apply()

    var volumeTriggerMode: String
        get() = prefs.getString(KEY_VOLUME_TRIGGER_MODE, VOLUME_MODE_LONG_PRESS)
            ?.takeIf { it.isNotBlank() } ?: VOLUME_MODE_LONG_PRESS
        set(value) = prefs.edit().putString(KEY_VOLUME_TRIGGER_MODE, value).apply()

    var oneHandMode: String
        get() = prefs.getString(KEY_ONE_HAND_MODE, ONE_HAND_LEFT)
            ?.takeIf { it.isNotBlank() } ?: ONE_HAND_LEFT
        set(value) = prefs.edit().putString(KEY_ONE_HAND_MODE, value).apply()

    var lastOneHandSide: String
        get() = prefs.getString(KEY_LAST_ONE_HAND_SIDE, ONE_HAND_LEFT)
            ?.takeIf { it == ONE_HAND_LEFT || it == ONE_HAND_RIGHT } ?: ONE_HAND_LEFT
        set(value) = prefs.edit().putString(KEY_LAST_ONE_HAND_SIDE, value).apply()

    companion object {
        const val MODEL_FLASH_LITE = "gemini-3.5-flash-lite"
        const val MODEL_HYDROGEN = "gemini-4-hydrogen"
        const val MODEL_ARGON = "gemini-4-argon"
        const val MODEL_OPENROUTER = "openrouter"
        const val DEFAULT_OPENROUTER_MODEL = "openrouter/auto"

        const val VOLUME_MODE_LONG_PRESS = "long_press"
        const val VOLUME_MODE_DOUBLE_PRESS = "double_press"
        const val VOLUME_MODE_SINGLE_PRESS = "single_press"
        const val VOLUME_MODE_OFF = "off"

        const val ONE_HAND_LEFT = "left"
        const val ONE_HAND_RIGHT = "right"
        const val ONE_HAND_OFF = "off"

        private const val LEGACY_DEFAULT_SYSTEM_PROMPT =
            "You are a fast, concise AI assistant built directly into a phone keyboard. " +
                "Give clear, direct answers ready to read or insert into a message. Avoid filler."

        const val DEFAULT_SYSTEM_PROMPT =
            "You are a fast, concise AI assistant built directly into a phone keyboard. " +
                "Give clear, direct answers ready to read or insert into a message. Avoid filler. " +
                "Always reply in clean plain text only: NEVER use LaTeX or Markdown symbols " +
                "like $, $$, \\frac, \\times, **, *, #, or backticks. " +
                "Write math naturally using normal readable symbols like /, ×, ÷, =, ², ³, √, and parentheses."

        private const val KEY_API_KEY = "api_key"
        private const val KEY_MODEL = "model"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_KEEP_CONTEXT = "keep_context"
        private const val KEY_AUTO_CLOSE = "auto_close_after_insert"
        private const val KEY_AUTO_ANSWER_CROP = "auto_answer_on_crop"
        private const val KEY_HAPTIC = "haptic_feedback"
        private const val KEY_AUTO_FALLBACK = "auto_fallback"
        private const val KEY_OPENROUTER_KEY = "openrouter_key"
        private const val KEY_OPENROUTER_MODEL = "openrouter_model"
        private const val KEY_VOLUME_TRIGGER_MODE = "volume_trigger_mode"
        private const val KEY_ONE_HAND_MODE = "one_hand_mode"
        private const val KEY_LAST_ONE_HAND_SIDE = "last_one_hand_side"

        fun modelDisplayName(model: String): String = when (model) {
            MODEL_FLASH_LITE -> "3.5 Flash-Lite"
            MODEL_HYDROGEN -> "4 Hydrogen"
            MODEL_ARGON -> "4 Argon"
            MODEL_OPENROUTER -> "OpenRouter"
            else -> model.removePrefix("gemini-").take(22)
        }
    }
}
