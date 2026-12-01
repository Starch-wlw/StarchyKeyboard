package com.geminikey.ime

import android.content.ClipboardManager
import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ClipItem(
    val id: String,
    val text: String,
    val timestamp: Long,
    val pinned: Boolean = false
)

class ClipboardStore(context: Context) {

    private val prefs = context.getSharedPreferences("geminikey_clipboard", Context.MODE_PRIVATE)

    fun getAll(): List<ClipItem> {
        val raw = prefs.getString(KEY_CLIPS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<ClipItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val text = obj.optString("text", "")
                val ts = obj.optLong("timestamp", 0L)
                val pinned = obj.optBoolean("pinned", false)
                if (id.isNotEmpty() && text.isNotEmpty()) {
                    list.add(ClipItem(id = id, text = text, timestamp = ts, pinned = pinned))
                }
            }
            sortItems(list)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun captureSystemClipboard(context: Context): Boolean {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        val clip = try {
            cm.primaryClip
        } catch (_: Exception) {
            null
        } ?: return false
        if (clip.itemCount <= 0) return false

        val extras = clip.description?.extras
        if (extras != null && extras.getBoolean(EXTRA_IS_SENSITIVE, false)) {
            return false
        }

        val text = try {
            clip.getItemAt(0).coerceToText(context)?.toString()
        } catch (_: Exception) {
            null
        } ?: return false

        if (text.isBlank()) return false
        return addClip(text)
    }

    fun addClip(text: String): Boolean {
        if (text.isBlank()) return false
        val current = getAll().toMutableList()
        val existingIdx = current.indexOfFirst { it.text == text }
        val now = System.currentTimeMillis()
        if (existingIdx >= 0) {
            val existing = current.removeAt(existingIdx)
            current.add(0, existing.copy(timestamp = now))
        } else {
            current.add(
                0,
                ClipItem(
                    id = UUID.randomUUID().toString(),
                    text = text,
                    timestamp = now,
                    pinned = false
                )
            )
        }
        saveTrimmed(current)
        return true
    }

    fun togglePin(id: String) {
        val updated = getAll().map {
            if (it.id == id) it.copy(pinned = !it.pinned) else it
        }
        saveTrimmed(updated)
    }

    fun delete(id: String) {
        val updated = getAll().filterNot { it.id == id }
        saveTrimmed(updated)
    }

    fun clearUnpinned() {
        val updated = getAll().filter { it.pinned }
        saveTrimmed(updated)
    }

    private fun saveTrimmed(items: List<ClipItem>) {
        val sorted = sortItems(items)
        val pinned = sorted.filter { it.pinned }.take(MAX_PINNED)
        val unpinned = sorted.filter { !it.pinned }.take(MAX_UNPINNED)
        val finalItems = pinned + unpinned

        val arr = JSONArray()
        for (item in finalItems) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("text", item.text)
                    put("timestamp", item.timestamp)
                    put("pinned", item.pinned)
                }
            )
        }
        prefs.edit().putString(KEY_CLIPS_JSON, arr.toString()).apply()
    }

    private fun sortItems(items: List<ClipItem>): List<ClipItem> =
        items.sortedWith(
            compareByDescending<ClipItem> { it.pinned }
                .thenByDescending { it.timestamp }
        )

    companion object {
        private const val KEY_CLIPS_JSON = "clips_json"
        private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        private const val MAX_PINNED = 30
        private const val MAX_UNPINNED = 40

        fun wordCount(text: String): Int {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return 0
            return trimmed.split(Regex("\\s+")).size
        }

        fun renderClipboardCards(
            context: Context,
            container: LinearLayout,
            items: List<ClipItem>,
            onRead: (ClipItem) -> Unit,
            onAskAi: (ClipItem) -> Unit,
            onTogglePin: (ClipItem) -> Unit,
            onDelete: (ClipItem) -> Unit,
            onPaste: ((ClipItem) -> Unit)? = null,
            onCopy: ((ClipItem) -> Unit)? = null
        ) {
            container.removeAllViews()
            val density = context.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()

            if (items.isEmpty()) {
                val empty = TextView(context).apply {
                    setText(R.string.clip_empty_message)
                    setTextColor(context.getColor(R.color.text_secondary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setPadding(dp(8), dp(24), dp(8), dp(24))
                    gravity = Gravity.CENTER
                }
                container.addView(empty)
                return
            }

            for (item in items) {
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_panel_card)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(6)
                    }
                }

                val preview = TextView(context).apply {
                    text = if (item.pinned) "📌 ${item.text}" else item.text
                    setTextColor(context.getColor(R.color.text_primary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    maxLines = 4
                    ellipsize = TextUtils.TruncateAt.END
                    setLineSpacing(0f, 1.18f)
                    setOnClickListener { onRead(item) }
                }
                card.addView(preview)

                val newlineCount = item.text.count { it == '\n' }
                if (item.text.length > 140 || newlineCount >= 3) {
                    val hint = TextView(context).apply {
                        text = "Tap to read full (${item.text.length} chars)"
                        setTextColor(context.getColor(R.color.ai_accent))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        setPadding(0, dp(3), 0, 0)
                        setOnClickListener { onRead(item) }
                    }
                    card.addView(hint)
                }

                val actions = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(7)
                    }
                }

                fun addChip(
                    label: String,
                    bgRes: Int = R.drawable.bg_chip,
                    textColorRes: Int = R.color.text_primary,
                    bold: Boolean = false,
                    onClick: () -> Unit
                ) {
                    val btn = Button(context).apply {
                        text = label
                        isAllCaps = false
                        stateListAnimator = null
                        minWidth = 0
                        minimumWidth = 0
                        minHeight = 0
                        minimumHeight = 0
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        setTextColor(context.getColor(textColorRes))
                        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setBackgroundResource(bgRes)
                        setPadding(dp(9), 0, dp(9), 0)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            dp(28)
                        ).apply {
                            marginEnd = dp(5)
                        }
                        setOnClickListener { onClick() }
                    }
                    actions.addView(btn)
                }

                if (onPaste != null) {
                    addChip("Paste", R.drawable.bg_chip_primary, R.color.text_on_accent, bold = true) {
                        onPaste(item)
                    }
                }
                addChip("Read") { onRead(item) }
                addChip("AI") { onAskAi(item) }
                if (onCopy != null) {
                    addChip("Copy") { onCopy(item) }
                }
                addChip(
                    label = "📌",
                    bgRes = if (item.pinned) R.drawable.bg_key_shift_active else R.drawable.bg_chip,
                    textColorRes = if (item.pinned) R.color.ai_accent else R.color.text_secondary
                ) {
                    onTogglePin(item)
                }
                addChip("🗑", R.drawable.bg_chip, R.color.text_secondary) {
                    onDelete(item)
                }

                card.addView(actions)
                container.addView(card)
            }
        }
    }
}
