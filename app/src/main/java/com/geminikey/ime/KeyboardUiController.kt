package com.geminikey.ime

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

interface KeyboardHost {
    val isOverlayMode: Boolean
    val hasExternalInput: Boolean
    fun commitText(text: String)
    fun deleteBackward(fromRepeat: Boolean): Boolean
    fun handleEnter()
    fun currentImeAction(): Int
    fun getHostText(): String?
    fun isPasswordField(): Boolean
    fun insertOrReplaceAiResponse(text: String, replaceAll: Boolean): Boolean
    fun onGlobeTap()
    fun onGlobeLongPress()
    fun requestClose()
    fun openSettings()
    fun launchImageScan()
}

class KeyboardUiController(
    private val context: Context,
    root: View,
    private val clipboardStore: ClipboardStore,
    private val host: KeyboardHost
) {

    private var prefs = PrefsManager(context)
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isDestroyed = false

    // Views
    private val oneHandRailLeft: LinearLayout = root.findViewById(R.id.one_hand_rail_left)
    private val oneHandRailRight: LinearLayout = root.findViewById(R.id.one_hand_rail_right)
    private val keyboardMainContainer: LinearLayout = root.findViewById(R.id.keyboard_main_container)
    private val btnRailLeftExpand: Button = root.findViewById(R.id.btn_rail_left_expand)
    private val btnRailLeftFlip: Button = root.findViewById(R.id.btn_rail_left_flip)
    private val btnRailRightExpand: Button = root.findViewById(R.id.btn_rail_right_expand)
    private val btnRailRightFlip: Button = root.findViewById(R.id.btn_rail_right_flip)
    private val btnAiToggle: Button = root.findViewById(R.id.btn_ai_toggle)
    private val btnClipboardToggle: Button = root.findViewById(R.id.btn_clipboard_toggle)
    private val btnImageScan: Button = root.findViewById(R.id.btn_image_scan)
    private val btnOneHandToggle: Button = root.findViewById(R.id.btn_one_hand_toggle)
    private val tvModelBadge: TextView = root.findViewById(R.id.tv_model_badge)
    private val modelPickerScroll: HorizontalScrollView = root.findViewById(R.id.model_picker_scroll)
    private val modelPickerContainer: LinearLayout = root.findViewById(R.id.model_picker_container)
    private val btnSettings: Button = root.findViewById(R.id.btn_settings)
    private val btnCloseOverlay: Button = root.findViewById(R.id.btn_close_overlay)

    private val overlayScratchBar: LinearLayout = root.findViewById(R.id.overlay_scratch_bar)
    private val scrollScratchText: MaxHeightScrollView = root.findViewById(R.id.scroll_scratch_text)
    private val tvScratchText: TextView = root.findViewById(R.id.tv_scratch_text)
    private val btnScratchCopy: Button = root.findViewById(R.id.btn_scratch_copy)
    private val btnScratchClear: Button = root.findViewById(R.id.btn_scratch_clear)

    private val aiPanelContainer: LinearLayout = root.findViewById(R.id.ai_panel_container)
    private val aiImageStrip: LinearLayout = root.findViewById(R.id.ai_image_strip)
    private val ivAiAttachedThumb: ImageView = root.findViewById(R.id.iv_ai_attached_thumb)
    private val tvAiAttachedInfo: TextView = root.findViewById(R.id.tv_ai_attached_info)
    private val btnAiRemoveImage: Button = root.findViewById(R.id.btn_ai_remove_image)
    private val scrollAiPrompt: MaxHeightScrollView = root.findViewById(R.id.scroll_ai_prompt)
    private val tvAiPrompt: TextView = root.findViewById(R.id.tv_ai_prompt)
    private val btnClearPrompt: Button = root.findViewById(R.id.btn_clear_prompt)
    private val btnUseText: Button = root.findViewById(R.id.btn_use_text)
    private val tvAiStatus: TextView = root.findViewById(R.id.tv_ai_status)
    private val btnSendAi: Button = root.findViewById(R.id.btn_send_ai)
    private val aiResponseCard: LinearLayout = root.findViewById(R.id.ai_response_card)
    private val scrollAiResponse: MaxHeightScrollView = root.findViewById(R.id.scroll_ai_response)
    private val tvAiResponse: TextView = root.findViewById(R.id.tv_ai_response)
    private val btnOpenSettingsInline: Button = root.findViewById(R.id.btn_open_settings_inline)
    private val aiActionRow: LinearLayout = root.findViewById(R.id.ai_action_row)
    private val btnInsert: Button = root.findViewById(R.id.btn_insert)
    private val btnReplace: Button = root.findViewById(R.id.btn_replace)
    private val btnCopy: Button = root.findViewById(R.id.btn_copy)
    private val btnNewChat: Button = root.findViewById(R.id.btn_new_chat)

    private val clipboardPanelContainer: LinearLayout = root.findViewById(R.id.clipboard_panel_container)
    private val btnClipBack: Button = root.findViewById(R.id.btn_clip_back)
    private val tvClipHeader: TextView = root.findViewById(R.id.tv_clip_header)
    private val btnClipClear: Button = root.findViewById(R.id.btn_clip_clear)
    private val btnClipClose: Button = root.findViewById(R.id.btn_clip_close)
    private val clipListScroll: ScrollView = root.findViewById(R.id.clip_list_scroll)
    private val clipListContainer: LinearLayout = root.findViewById(R.id.clip_list_container)
    private val clipReaderContainer: LinearLayout = root.findViewById(R.id.clip_reader_container)
    private val clipReaderScroll: ScrollView = root.findViewById(R.id.clip_reader_scroll)
    private val tvClipReaderText: TextView = root.findViewById(R.id.tv_clip_reader_text)
    private val btnReaderPaste: Button = root.findViewById(R.id.btn_reader_paste)
    private val btnReaderAskAi: Button = root.findViewById(R.id.btn_reader_ask_ai)
    private val btnReaderPin: Button = root.findViewById(R.id.btn_reader_pin)
    private val btnReaderDelete: Button = root.findViewById(R.id.btn_reader_delete)
    private val keyboardRowsContainer: LinearLayout = root.findViewById(R.id.keyboard_rows_container)

    // Dynamic key references for fast updates without rebuilding layout
    private val charKeyViews = mutableListOf<Pair<KeySpec.CharKey, Button>>()
    private var shiftButton: Button? = null
    private var enterButton: Button? = null

    // Keyboard, Scratch, AI & Clipboard state
    private var currentPage = KeyboardPage.LETTERS
    private var shiftState = ShiftState.OFF
    private var lastShiftTapTime = 0L

    private var aiMode = false
    private var clipboardMode = false
    private var currentOneHandMode = PrefsManager.ONE_HAND_LEFT
    private var activeReaderClip: ClipItem? = null
    private var attachedImage: AttachedImage? = null
    private val scratchBuffer = StringBuilder()
    private val aiPromptBuffer = StringBuilder()
    private val aiResponseBuffer = StringBuilder()
    private var lastInteractionId: String? = null
    private var lastUserPrompt: String? = null
    private var lastAnswer: String? = null
    private var activeJob: Job? = null
    private var isGenerating = false
    private var isErrorDisplayed = false
    private var suppressClipRefreshUntilMs = 0L

    // Transient button/header feedback runnables (cleaned up in destroy())
    private val resetScratchCopyRunnable = Runnable {
        if (!isDestroyed) {
            btnScratchCopy.setText(R.string.ai_copy)
        }
    }
    private val resetClipHeaderRunnable = Runnable {
        if (!isDestroyed && clipboardMode) {
            syncClipHeaderText()
        }
    }

    // Backspace hold-to-repeat state
    private var backspaceRepeating = false
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (!backspaceRepeating || isDestroyed) return
            handleBackspace(fromRepeat = true)
            mainHandler.postDelayed(this, BACKSPACE_REPEAT_MS)
        }
    }

    init {
        scrollScratchText.setMaxHeightDp(56)
        scrollAiPrompt.setMaxHeightDp(68)
        scrollAiResponse.setMaxHeightDp(132)

        configureHostModeUi()
        bindToolbarActions()
        applyOneHandMode(prefs.oneHandMode, rebuildRows = true)
        syncAllUiState()
    }

    private fun configureHostModeUi() {
        btnCloseOverlay.visibility = if (host.isOverlayMode) View.VISIBLE else View.GONE

        if (!host.hasExternalInput) {
            btnInsert.visibility = View.GONE
            btnReplace.visibility = View.GONE
            btnCopy.setBackgroundResource(R.drawable.bg_chip_primary)
            btnCopy.setTextColor(context.getColor(R.color.text_on_accent))
            btnCopy.setTypeface(Typeface.DEFAULT_BOLD)
            val copyLp = btnCopy.layoutParams as? LinearLayout.LayoutParams
            if (copyLp != null && copyLp.marginStart != 0) {
                copyLp.marginStart = 0
                btnCopy.layoutParams = copyLp
            }
            btnReaderPaste.setText(R.string.ai_copy)
        } else {
            btnInsert.visibility = View.VISIBLE
            btnReplace.visibility = View.VISIBLE
            btnCopy.setBackgroundResource(R.drawable.bg_chip)
            btnCopy.setTextColor(context.getColor(R.color.text_primary))
            btnCopy.setTypeface(Typeface.DEFAULT)
            btnReaderPaste.text = "Paste"
        }
    }

    fun onInputStarted() {
        if (isDestroyed) return
        prefs = PrefsManager(context)
        if (prefs.oneHandMode != currentOneHandMode) {
            applyOneHandMode(prefs.oneHandMode, rebuildRows = true)
        }
        clipboardStore.captureSystemClipboard(context)
        if (clipboardMode && activeReaderClip == null) {
            refreshClipboardPanel()
        }
        btnUseText.visibility = if (host.hasExternalInput && host.isPasswordField()) {
            View.GONE
        } else {
            View.VISIBLE
        }
        syncModelBadge()
        if (modelPickerScroll.visibility == View.VISIBLE) {
            rebuildModelPicker()
        }
        updateEnterKeyVisual()
    }

    fun onInputFinished() {
        stopBackspaceRepeat()
    }

    fun onSystemClipboardChanged() {
        if (isDestroyed) return
        if (SystemClock.uptimeMillis() < suppressClipRefreshUntilMs) return
        if (clipboardStore.captureSystemClipboard(context)) {
            if (clipboardMode && activeReaderClip == null) {
                refreshClipboardPanel()
            }
        }
    }

    fun onConfigurationChanged() {
        if (isDestroyed) return
        rebuildKeyboardRows()
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        stopBackspaceRepeat()
        mainHandler.removeCallbacksAndMessages(null)
        activeJob?.cancel()
        activeJob = null
        clearAttachedImage()
        uiScope.cancel()
    }

    fun attachImageAndOpenAi(
        image: AttachedImage,
        action: CropAction = CropAction.AUTO_ANSWER
    ) {
        if (isDestroyed) {
            if (!image.thumbnail.isRecycled) image.thumbnail.recycle()
            return
        }
        clearAttachedImage()
        attachedImage = image
        ivAiAttachedThumb.setImageBitmap(image.thumbnail)
        tvAiAttachedInfo.text = "Cropped image (${image.width}×${image.height})"
        aiImageStrip.visibility = View.VISIBLE

        toggleAiMode(true)
        when (action) {
            CropAction.AUTO_ANSWER -> {
                aiPromptBuffer.clear()
                syncPromptDisplay()
                submitAiPrompt(overridePrompt = ImageCropUtil.AUTO_ANSWER_PROMPT)
            }
            CropAction.EXTRACT_TEXT -> {
                aiPromptBuffer.clear()
                syncPromptDisplay()
                submitAiPrompt(overridePrompt = ImageCropUtil.EXTRACT_TEXT_PROMPT)
            }
            CropAction.ATTACH_ONLY -> {
                tvAiStatus.text = "Image attached — type a question or tap Ask"
                tvAiStatus.setTextColor(context.getColor(R.color.text_success))
            }
        }
    }

    private fun clearAttachedImage() {
        ivAiAttachedThumb.setImageDrawable(null)
        aiImageStrip.visibility = View.GONE
        val prev = attachedImage
        attachedImage = null
        if (prev != null && !prev.thumbnail.isRecycled) {
            prev.thumbnail.recycle()
        }
    }

    private fun bindToolbarActions() {
        btnAiToggle.setOnClickListener {
            vibrateKey(it)
            toggleAiMode(!aiMode)
        }

        btnClipboardToggle.setOnClickListener {
            vibrateKey(it)
            toggleClipboardMode(!clipboardMode)
        }

        btnImageScan.setOnClickListener {
            vibrateKey(it)
            host.launchImageScan()
        }

        btnAiRemoveImage.setOnClickListener {
            vibrateKey(it)
            clearAttachedImage()
        }

        btnOneHandToggle.setOnClickListener {
            vibrateKey(it)
            val nextMode = if (currentOneHandMode == PrefsManager.ONE_HAND_OFF) {
                prefs.lastOneHandSide
            } else {
                PrefsManager.ONE_HAND_OFF
            }
            applyOneHandMode(nextMode, rebuildRows = true)
        }

        btnRailLeftExpand.setOnClickListener {
            vibrateKey(it)
            applyOneHandMode(PrefsManager.ONE_HAND_OFF, rebuildRows = true)
        }

        btnRailRightExpand.setOnClickListener {
            vibrateKey(it)
            applyOneHandMode(PrefsManager.ONE_HAND_OFF, rebuildRows = true)
        }

        btnRailLeftFlip.setOnClickListener {
            vibrateKey(it)
            applyOneHandMode(PrefsManager.ONE_HAND_LEFT, rebuildRows = true)
        }

        btnRailRightFlip.setOnClickListener {
            vibrateKey(it)
            applyOneHandMode(PrefsManager.ONE_HAND_RIGHT, rebuildRows = true)
        }

        tvModelBadge.setOnClickListener {
            vibrateKey(it)
            toggleModelPicker()
        }

        btnSettings.setOnClickListener {
            vibrateKey(it)
            host.openSettings()
        }

        btnCloseOverlay.setOnClickListener {
            vibrateKey(it)
            host.requestClose()
        }

        btnOpenSettingsInline.setOnClickListener {
            vibrateKey(it)
            host.openSettings()
        }

        btnScratchCopy.setOnClickListener {
            vibrateKey(it)
            copyScratchText()
        }

        btnScratchClear.setOnClickListener {
            vibrateKey(it)
            mainHandler.removeCallbacks(resetScratchCopyRunnable)
            btnScratchCopy.setText(R.string.ai_copy)
            scratchBuffer.clear()
            syncScratchDisplay()
        }

        btnClearPrompt.setOnClickListener {
            vibrateKey(it)
            aiPromptBuffer.clear()
            syncPromptDisplay()
        }

        btnUseText.setOnClickListener {
            vibrateKey(it)
            grabTextForPrompt()
        }

        btnSendAi.setOnClickListener {
            vibrateKey(it)
            if (isGenerating) {
                cancelGeneration()
            } else {
                submitAiPrompt()
            }
        }

        btnInsert.setOnClickListener {
            vibrateKey(it)
            insertAiResponse(replaceAll = false)
        }

        btnReplace.setOnClickListener {
            vibrateKey(it)
            insertAiResponse(replaceAll = true)
        }

        btnCopy.setOnClickListener {
            vibrateKey(it)
            copyAiResponse()
        }

        btnNewChat.setOnClickListener {
            vibrateKey(it)
            resetAiSession()
        }

        btnClipBack.setOnClickListener {
            vibrateKey(it)
            activeReaderClip = null
            refreshClipboardPanel()
        }

        btnClipClear.setOnClickListener {
            vibrateKey(it)
            clipboardStore.clearUnpinned()
            refreshClipboardPanel()
        }

        btnClipClose.setOnClickListener {
            vibrateKey(it)
            toggleClipboardMode(false)
        }

        btnReaderPaste.setOnClickListener {
            vibrateKey(it)
            val clip = activeReaderClip ?: return@setOnClickListener
            if (host.hasExternalInput) {
                pasteClip(clip)
            } else {
                copyClip(clip)
            }
        }

        btnReaderAskAi.setOnClickListener {
            vibrateKey(it)
            activeReaderClip?.let { clip -> sendClipToAi(clip.text) }
        }

        btnReaderPin.setOnClickListener {
            vibrateKey(it)
            val clip = activeReaderClip ?: return@setOnClickListener
            clipboardStore.togglePin(clip.id)
            activeReaderClip = clipboardStore.getAll().firstOrNull { item -> item.id == clip.id }
            refreshClipboardPanel()
        }

        btnReaderDelete.setOnClickListener {
            vibrateKey(it)
            val clip = activeReaderClip ?: return@setOnClickListener
            clipboardStore.delete(clip.id)
            activeReaderClip = null
            refreshClipboardPanel()
        }
    }

    private fun applyOneHandMode(mode: String, rebuildRows: Boolean) {
        currentOneHandMode = mode
        prefs.oneHandMode = mode
        if (mode == PrefsManager.ONE_HAND_LEFT || mode == PrefsManager.ONE_HAND_RIGHT) {
            prefs.lastOneHandSide = mode
        }

        when (mode) {
            PrefsManager.ONE_HAND_LEFT -> {
                oneHandRailLeft.visibility = View.GONE
                oneHandRailRight.visibility = View.VISIBLE
                setMainContainerWeight(0.82f)
            }
            PrefsManager.ONE_HAND_RIGHT -> {
                oneHandRailLeft.visibility = View.VISIBLE
                oneHandRailRight.visibility = View.GONE
                setMainContainerWeight(0.82f)
            }
            else -> {
                oneHandRailLeft.visibility = View.GONE
                oneHandRailRight.visibility = View.GONE
                setMainContainerWeight(1.0f)
            }
        }

        val isOneHand = mode != PrefsManager.ONE_HAND_OFF
        btnOneHandToggle.setBackgroundResource(
            if (isOneHand) R.drawable.bg_ai_toggle_on else R.drawable.bg_ai_toggle_off
        )
        btnOneHandToggle.setTextColor(
            context.getColor(if (isOneHand) R.color.text_on_accent else R.color.text_primary)
        )

        if (rebuildRows) {
            rebuildKeyboardRows()
        }
    }

    private fun setMainContainerWeight(weight: Float) {
        val lp = keyboardMainContainer.layoutParams as LinearLayout.LayoutParams
        if (lp.weight != weight) {
            lp.weight = weight
            keyboardMainContainer.layoutParams = lp
        }
    }

    private fun toggleAiMode(enabled: Boolean) {
        aiMode = enabled
        if (enabled) {
            clipboardMode = false
            activeReaderClip = null
        }
        syncAllUiState()
    }

    private fun toggleClipboardMode(enabled: Boolean) {
        clipboardMode = enabled
        activeReaderClip = null
        if (enabled) {
            aiMode = false
            clipboardStore.captureSystemClipboard(context)
        }
        syncAllUiState()
        if (enabled) {
            refreshClipboardPanel()
        }
    }

    private fun syncClipHeaderText() {
        val readerClip = activeReaderClip
        if (readerClip != null) {
            val words = ClipboardStore.wordCount(readerClip.text)
            tvClipHeader.text = "${readerClip.text.length} chars • $words words"
            tvClipHeader.setTextColor(context.getColor(R.color.text_secondary))
        } else {
            val items = clipboardStore.getAll()
            tvClipHeader.text = "Clipboard (${items.size})"
            tvClipHeader.setTextColor(context.getColor(R.color.text_secondary))
        }
    }

    private fun refreshClipboardPanel() {
        mainHandler.removeCallbacks(resetClipHeaderRunnable)
        val readerClip = activeReaderClip
        if (readerClip != null) {
            btnClipBack.visibility = View.VISIBLE
            btnClipClear.visibility = View.GONE
            clipListScroll.visibility = View.GONE
            clipReaderContainer.visibility = View.VISIBLE

            syncClipHeaderText()
            tvClipReaderText.text = readerClip.text
            btnReaderPin.text = if (readerClip.pinned) "Unpin" else "Pin"
            clipReaderScroll.post { clipReaderScroll.scrollTo(0, 0) }
        } else {
            val items = clipboardStore.getAll()
            btnClipBack.visibility = View.GONE
            btnClipClear.visibility = if (items.any { !it.pinned }) View.VISIBLE else View.GONE
            clipListScroll.visibility = View.VISIBLE
            clipReaderContainer.visibility = View.GONE
            syncClipHeaderText()

            ClipboardStore.renderClipboardCards(
                context = context,
                container = clipListContainer,
                items = items,
                onRead = { item ->
                    activeReaderClip = item
                    refreshClipboardPanel()
                },
                onAskAi = { item -> sendClipToAi(item.text) },
                onTogglePin = { item ->
                    clipboardStore.togglePin(item.id)
                    refreshClipboardPanel()
                },
                onDelete = { item ->
                    clipboardStore.delete(item.id)
                    refreshClipboardPanel()
                },
                onPaste = if (host.hasExternalInput) { item -> pasteClip(item) } else null,
                onCopy = if (host.hasExternalInput) null else { item -> copyClip(item) }
            )
        }
    }

    private fun pasteClip(clip: ClipItem) {
        host.commitText(clip.text)
        toggleClipboardMode(false)
    }

    private fun copyClip(clip: ClipItem) {
        copyToSystemClipboard("StarchyCheat", clip.text)
        mainHandler.removeCallbacks(resetClipHeaderRunnable)
        tvClipHeader.text = "Copied!"
        tvClipHeader.setTextColor(context.getColor(R.color.text_success))
        mainHandler.postDelayed(resetClipHeaderRunnable, FEEDBACK_FLASH_MS)
    }

    private fun sendClipToAi(text: String) {
        if (aiPromptBuffer.isNotEmpty() && !aiPromptBuffer.endsWith("\n")) {
            aiPromptBuffer.append("\n\n")
        }
        aiPromptBuffer.append(text)
        toggleAiMode(true)
        tvAiStatus.text = "Loaded clip into prompt"
        tvAiStatus.setTextColor(context.getColor(R.color.text_success))
    }

    private fun syncAllUiState() {
        btnAiToggle.setBackgroundResource(
            if (aiMode) R.drawable.bg_ai_toggle_on else R.drawable.bg_ai_toggle_off
        )
        btnAiToggle.setText(if (aiMode) R.string.ai_toggle_on else R.string.ai_toggle_off)
        btnAiToggle.setTextColor(
            context.getColor(if (aiMode) R.color.text_on_accent else R.color.text_primary)
        )
        btnClipboardToggle.setBackgroundResource(
            if (clipboardMode) R.drawable.bg_ai_toggle_on else R.drawable.bg_ai_toggle_off
        )
        btnClipboardToggle.setTextColor(
            context.getColor(if (clipboardMode) R.color.text_on_accent else R.color.text_primary)
        )
        overlayScratchBar.visibility =
            if (host.isOverlayMode && !aiMode && !clipboardMode) View.VISIBLE else View.GONE
        aiPanelContainer.visibility = if (aiMode) View.VISIBLE else View.GONE
        clipboardPanelContainer.visibility = if (clipboardMode) View.VISIBLE else View.GONE
        keyboardRowsContainer.visibility = if (clipboardMode) View.GONE else View.VISIBLE

        syncModelBadge()
        syncScratchDisplay()
        syncPromptDisplay()
        syncGenerationControls()
        updateEnterKeyVisual()
    }

    private fun syncModelBadge() {
        val modelName = PrefsManager.modelDisplayName(prefs.model)
        val suffix = if (prefs.keepContext && lastInteractionId != null) " • Follow-up" else ""
        tvModelBadge.text = "$modelName ▾$suffix"
    }

    private fun toggleModelPicker() {
        val showing = modelPickerScroll.visibility == View.VISIBLE
        if (showing) {
            modelPickerScroll.visibility = View.GONE
        } else {
            rebuildModelPicker()
            modelPickerScroll.visibility = View.VISIBLE
        }
    }

    private fun rebuildModelPicker() {
        modelPickerContainer.removeAllViews()
        val currentModel = prefs.model
        val knownModels = listOf(
            PrefsManager.MODEL_FLASH_LITE,
            PrefsManager.MODEL_HYDROGEN,
            PrefsManager.MODEL_ARGON
        )

        val candidates = ArrayList<String>(6)
        candidates.addAll(knownModels)
        if (currentModel !in knownModels && currentModel != PrefsManager.MODEL_OPENROUTER) {
            candidates.add(currentModel)
        }
        if (prefs.openRouterKey.isNotBlank()) {
            candidates.add(PrefsManager.MODEL_OPENROUTER)
        }

        for (modelId in candidates) {
            val chip = buildPickerChip(
                label = PrefsManager.modelDisplayName(modelId),
                selected = currentModel == modelId
            ) {
                prefs.model = modelId
                lastInteractionId = null
                lastUserPrompt = null
                lastAnswer = null
                syncModelBadge()
                modelPickerScroll.visibility = View.GONE
                tvAiStatus.text = "Model: ${PrefsManager.modelDisplayName(modelId)}"
                tvAiStatus.setTextColor(context.getColor(R.color.text_secondary))
            }
            modelPickerContainer.addView(chip)
        }

        val autoOn = prefs.autoFallback
        val autoChip = buildPickerChip(
            label = if (autoOn) "Auto-switch: ON" else "Auto-switch: OFF",
            selected = autoOn
        ) {
            prefs.autoFallback = !prefs.autoFallback
            rebuildModelPicker()
        }
        modelPickerContainer.addView(autoChip)
    }

    private fun buildPickerChip(
        label: String,
        selected: Boolean,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), 0, dp(10), 0)
            setBackgroundResource(if (selected) R.drawable.bg_chip_primary else R.drawable.bg_chip)
            setTextColor(
                context.getColor(if (selected) R.color.text_on_accent else R.color.text_primary)
            )
            setTypeface(if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(30)
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                vibrateKey(it)
                onClick()
            }
        }
    }

    private fun syncScratchDisplay() {
        if (!host.isOverlayMode) return
        if (scratchBuffer.isEmpty()) {
            tvScratchText.setText(R.string.overlay_scratch_hint)
            tvScratchText.setTextColor(context.getColor(R.color.text_secondary))
            btnScratchCopy.setBackgroundResource(R.drawable.bg_chip)
            btnScratchCopy.setTextColor(context.getColor(R.color.text_secondary))
            btnScratchCopy.setTypeface(Typeface.DEFAULT)
            btnScratchClear.visibility = View.GONE
        } else {
            tvScratchText.text = "${scratchBuffer}|"
            tvScratchText.setTextColor(context.getColor(R.color.text_primary))
            btnScratchCopy.setBackgroundResource(R.drawable.bg_chip_primary)
            btnScratchCopy.setTextColor(context.getColor(R.color.text_on_accent))
            btnScratchCopy.setTypeface(Typeface.DEFAULT_BOLD)
            btnScratchClear.visibility = View.VISIBLE
            scrollScratchText.post { scrollScratchText.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun copyScratchText() {
        val text = scratchBuffer.toString()
        if (text.isEmpty()) return
        copyToSystemClipboard("StarchyCheat", text)
        mainHandler.removeCallbacks(resetScratchCopyRunnable)
        btnScratchCopy.text = "Copied!"
        mainHandler.postDelayed(resetScratchCopyRunnable, FEEDBACK_FLASH_MS)
    }

    private fun syncPromptDisplay() {
        if (aiPromptBuffer.isEmpty()) {
            tvAiPrompt.setText(R.string.ai_prompt_hint)
            tvAiPrompt.setTextColor(context.getColor(R.color.text_secondary))
            btnClearPrompt.visibility = View.GONE
        } else {
            val textWithCursor = if (aiMode) "${aiPromptBuffer}|" else aiPromptBuffer.toString()
            tvAiPrompt.text = textWithCursor
            tvAiPrompt.setTextColor(context.getColor(R.color.text_primary))
            btnClearPrompt.visibility = View.VISIBLE
            scrollAiPrompt.post { scrollAiPrompt.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun syncGenerationControls() {
        if (isGenerating) {
            btnSendAi.setText(R.string.ai_stop)
            btnSendAi.setBackgroundResource(R.drawable.bg_chip_danger)
            btnSendAi.setTextColor(context.getColor(R.color.text_danger))
            aiActionRow.visibility = View.GONE
            btnOpenSettingsInline.visibility = View.GONE
        } else {
            btnSendAi.setText(R.string.ai_ask)
            btnSendAi.setBackgroundResource(R.drawable.bg_chip_primary)
            btnSendAi.setTextColor(context.getColor(R.color.text_on_accent))
            val hasResponse = aiResponseBuffer.isNotEmpty() && !isErrorDisplayed
            aiActionRow.visibility = if (hasResponse) View.VISIBLE else View.GONE
        }
    }

    private fun rebuildKeyboardRows() {
        keyboardRowsContainer.removeAllViews()
        charKeyViews.clear()
        shiftButton = null
        enterButton = null

        val rows = KeyboardLayouts.rowsFor(currentPage)
        val rowHeightPx = dp(44)
        val rowVertMargin = dp(2)
        val keyHorizMargin = dp(2)
        val letterRow2Padding =
            if (currentOneHandMode == PrefsManager.ONE_HAND_OFF) dp(16) else dp(10)

        rows.forEachIndexed { rowIndex, row ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    rowHeightPx
                ).apply {
                    topMargin = rowVertMargin
                    bottomMargin = rowVertMargin
                }
                if (currentPage == KeyboardPage.LETTERS && rowIndex == 1) {
                    setPadding(letterRow2Padding, 0, letterRow2Padding, 0)
                }
            }

            for (spec in row) {
                val button = createKeyButton(spec, keyHorizMargin)
                rowLayout.addView(button)
            }
            keyboardRowsContainer.addView(rowLayout)
        }

        updateShiftVisuals()
        updateEnterKeyVisual()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createKeyButton(spec: KeySpec, horizMarginPx: Int): Button {
        val btn = Button(context).apply {
            isAllCaps = false
            stateListAnimator = null
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(2), 0, dp(2), 0)
            setTextColor(context.getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.MATCH_PARENT,
                spec.weight
            ).apply {
                leftMargin = horizMarginPx
                rightMargin = horizMarginPx
            }
        }

        when (spec) {
            is KeySpec.CharKey -> {
                btn.setBackgroundResource(R.drawable.bg_key)
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                btn.text = currentCharLabel(spec)
                charKeyViews.add(spec to btn)
                btn.setOnClickListener {
                    vibrateKey(it)
                    commitTypedChar(currentCharLabel(spec))
                }
            }

            is KeySpec.ShiftKey -> {
                shiftButton = btn
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                btn.setOnClickListener {
                    vibrateKey(it)
                    handleShiftTap()
                }
            }

            is KeySpec.BackspaceKey -> {
                btn.setBackgroundResource(R.drawable.bg_key_fn)
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                btn.text = "⌫"
                btn.setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            view.isPressed = true
                            vibrateKey(view)
                            handleBackspace(fromRepeat = false)
                            startBackspaceRepeat()
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            view.isPressed = false
                            stopBackspaceRepeat()
                            true
                        }
                        else -> false
                    }
                }
            }

            is KeySpec.ModeKey -> {
                btn.setBackgroundResource(R.drawable.bg_key_fn)
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                btn.text = spec.label
                btn.setOnClickListener {
                    vibrateKey(it)
                    currentPage = spec.target
                    rebuildKeyboardRows()
                }
            }

            is KeySpec.GlobeKey -> {
                btn.setBackgroundResource(R.drawable.bg_key_fn)
                if (host.isOverlayMode) {
                    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    btn.text = "⌄"
                    btn.setOnClickListener {
                        vibrateKey(it)
                        host.requestClose()
                    }
                } else {
                    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    btn.text = "🌐"
                    btn.setOnClickListener {
                        vibrateKey(it)
                        host.onGlobeTap()
                    }
                    btn.setOnLongClickListener {
                        vibrateKey(it)
                        host.onGlobeLongPress()
                        true
                    }
                }
            }

            is KeySpec.SpaceKey -> {
                btn.setBackgroundResource(R.drawable.bg_key)
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                btn.setTextColor(context.getColor(R.color.text_secondary))
                btn.isSingleLine = true
                btn.ellipsize = TextUtils.TruncateAt.END
                btn.text = "Made By Starchy"
                btn.setOnClickListener {
                    vibrateKey(it)
                    commitTypedChar(" ")
                }
            }

            is KeySpec.EnterKey -> {
                enterButton = btn
                btn.setOnClickListener {
                    vibrateKey(it)
                    handleEnter()
                }
            }
        }

        return btn
    }

    private fun currentCharLabel(spec: KeySpec.CharKey): String {
        return if (currentPage == KeyboardPage.LETTERS && shiftState != ShiftState.OFF) {
            spec.shiftLabel
        } else {
            spec.label
        }
    }

    private fun handleShiftTap() {
        val now = System.currentTimeMillis()
        shiftState = when (shiftState) {
            ShiftState.OFF -> ShiftState.ONCE
            ShiftState.ONCE -> {
                if (now - lastShiftTapTime <= DOUBLE_TAP_MS) {
                    ShiftState.CAPS_LOCK
                } else {
                    ShiftState.OFF
                }
            }
            ShiftState.CAPS_LOCK -> ShiftState.OFF
        }
        lastShiftTapTime = now
        updateShiftVisuals()
    }

    private fun updateShiftVisuals() {
        val btn = shiftButton ?: return
        when (shiftState) {
            ShiftState.OFF -> {
                btn.setBackgroundResource(R.drawable.bg_key_fn)
                btn.text = "⇧"
                btn.setTextColor(context.getColor(R.color.text_primary))
            }
            ShiftState.ONCE -> {
                btn.setBackgroundResource(R.drawable.bg_key_shift_active)
                btn.text = "⇧"
                btn.setTextColor(context.getColor(R.color.ai_accent))
            }
            ShiftState.CAPS_LOCK -> {
                btn.setBackgroundResource(R.drawable.bg_key_shift_active)
                btn.text = "⇪"
                btn.setTextColor(context.getColor(R.color.ai_accent))
            }
        }
        for ((spec, charBtn) in charKeyViews) {
            charBtn.text = currentCharLabel(spec)
        }
    }

    private fun updateEnterKeyVisual() {
        val btn = enterButton ?: return
        if (aiMode) {
            btn.setBackgroundResource(R.drawable.bg_key_action)
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            btn.text = "Ask ↵"
            btn.setTextColor(context.getColor(R.color.text_on_accent))
            return
        }

        btn.setBackgroundResource(R.drawable.bg_key_fn)
        btn.setTextColor(context.getColor(R.color.text_primary))
        val imeAction = if (host.hasExternalInput) host.currentImeAction() else EditorInfo.IME_ACTION_NONE
        val label = when (imeAction) {
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_DONE -> "Done"
            else -> "↵"
        }
        btn.text = label
        btn.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (label.length > 1) 12.5f else 17f
        )
    }

    private fun commitTypedChar(text: String) {
        when {
            aiMode -> {
                aiPromptBuffer.append(text)
                syncPromptDisplay()
            }
            host.isOverlayMode -> {
                scratchBuffer.append(text)
                syncScratchDisplay()
            }
            else -> {
                host.commitText(text)
            }
        }

        if (currentPage == KeyboardPage.LETTERS && shiftState == ShiftState.ONCE && text != " ") {
            shiftState = ShiftState.OFF
            updateShiftVisuals()
        }
    }

    private fun handleBackspace(fromRepeat: Boolean) {
        when {
            aiMode -> {
                if (!deleteLastCodePoint(aiPromptBuffer)) {
                    if (fromRepeat) stopBackspaceRepeat()
                    return
                }
                syncPromptDisplay()
            }
            host.isOverlayMode -> {
                if (!deleteLastCodePoint(scratchBuffer)) {
                    if (fromRepeat) stopBackspaceRepeat()
                    return
                }
                syncScratchDisplay()
            }
            else -> {
                val deleted = host.deleteBackward(fromRepeat)
                if (!deleted && fromRepeat) {
                    stopBackspaceRepeat()
                }
            }
        }
    }

    private fun deleteLastCodePoint(buffer: StringBuilder): Boolean {
        if (buffer.isEmpty()) return false
        val len = buffer.length
        val removeCount = if (len >= 2 && Character.isSurrogatePair(
                buffer[len - 2],
                buffer[len - 1]
            )
        ) 2 else 1
        buffer.delete(len - removeCount, len)
        return true
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        backspaceRepeating = true
        mainHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
    }

    private fun stopBackspaceRepeat() {
        backspaceRepeating = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun handleEnter() {
        when {
            aiMode -> {
                if (!isGenerating) {
                    submitAiPrompt()
                }
            }
            host.isOverlayMode -> {
                scratchBuffer.append("\n")
                syncScratchDisplay()
            }
            else -> {
                host.handleEnter()
            }
        }
    }

    private fun grabTextForPrompt() {
        if (host.hasExternalInput) {
            if (host.isPasswordField()) return
            val fieldText = host.getHostText()?.trim().orEmpty()
            if (fieldText.isEmpty()) {
                tvAiStatus.text = "Text field is empty"
                tvAiStatus.setTextColor(context.getColor(R.color.text_secondary))
                return
            }
            appendToPrompt(fieldText, "Loaded text from field")
            return
        }

        val scratch = scratchBuffer.toString().trim()
        if (scratch.isNotEmpty()) {
            appendToPrompt(scratch, "Loaded text from scratchpad")
            return
        }

        clipboardStore.captureSystemClipboard(context)
        val latestClip = clipboardStore.getAll().firstOrNull()?.text?.trim().orEmpty()
        if (latestClip.isNotEmpty()) {
            appendToPrompt(latestClip, "Loaded latest clip")
            return
        }

        tvAiStatus.text = "Nothing typed or copied yet"
        tvAiStatus.setTextColor(context.getColor(R.color.text_secondary))
    }

    private fun appendToPrompt(text: String, statusMessage: String) {
        if (aiPromptBuffer.isNotEmpty() && !aiPromptBuffer.endsWith("\n")) {
            aiPromptBuffer.append("\n\n")
        }
        aiPromptBuffer.append(text)
        syncPromptDisplay()
        tvAiStatus.text = statusMessage
        tvAiStatus.setTextColor(context.getColor(R.color.text_success))
    }

    private fun submitAiPrompt(overridePrompt: String? = null) {
        prefs = PrefsManager(context)
        val currentImage = attachedImage
        val typedPrompt = aiPromptBuffer.toString().trim()
        val prompt = overridePrompt?.trim()?.takeIf { it.isNotEmpty() }
            ?: typedPrompt.ifEmpty {
                if (currentImage != null) ImageCropUtil.AUTO_ANSWER_PROMPT else ""
            }

        if (prompt.isEmpty()) {
            tvAiStatus.text = "Type a question first"
            tvAiStatus.setTextColor(context.getColor(R.color.text_error))
            return
        }

        val missingKey = prefs.apiKey.trim().isEmpty() &&
            !(prefs.model == PrefsManager.MODEL_OPENROUTER && prefs.openRouterKey.isNotBlank())
        if (missingKey) {
            aiResponseCard.visibility = View.VISIBLE
            isErrorDisplayed = true
            tvAiResponse.setText(R.string.ai_missing_key_msg)
            tvAiResponse.setTextColor(context.getColor(R.color.text_error))
            btnOpenSettingsInline.visibility = View.VISIBLE
            aiActionRow.visibility = View.GONE
            tvAiStatus.text = "API key needed"
            tvAiStatus.setTextColor(context.getColor(R.color.text_error))
            return
        }

        activeJob?.cancel()
        isGenerating = true
        isErrorDisplayed = false
        aiResponseBuffer.clear()

        aiResponseCard.visibility = View.VISIBLE
        btnOpenSettingsInline.visibility = View.GONE
        tvAiResponse.setTextColor(context.getColor(R.color.text_primary))
        tvAiResponse.text = ""
        tvAiStatus.setText(R.string.ai_status_thinking)
        tvAiStatus.setTextColor(context.getColor(R.color.ai_accent))
        syncGenerationControls()

        val systemPrompt = prefs.systemPrompt
        val keepContext = prefs.keepContext
        val prevId = if (keepContext) lastInteractionId else null
        val history = if (keepContext && !lastUserPrompt.isNullOrBlank() && !lastAnswer.isNullOrBlank()) {
            listOf(lastUserPrompt!! to lastAnswer!!)
        } else {
            emptyList()
        }

        activeJob = uiScope.launch {
            try {
                val routed = AiRouter.ask(
                    prefs = prefs,
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    previousInteractionId = prevId,
                    keepContext = keepContext,
                    history = history,
                    imageBase64 = currentImage?.jpegBase64,
                    imageMimeType = currentImage?.mimeType ?: "image/jpeg",
                    onSwitch = { from, to ->
                        tvAiStatus.text = "${PrefsManager.modelDisplayName(from)} limit hit → trying ${PrefsManager.modelDisplayName(to)}…"
                        tvAiStatus.setTextColor(context.getColor(R.color.text_secondary))
                    }
                ) { delta ->
                    aiResponseBuffer.append(delta)
                    tvAiResponse.text = TextFormatter.cleanAiOutput(aiResponseBuffer.toString())
                    tvAiStatus.setText(R.string.ai_status_streaming)
                    scrollAiResponse.post { scrollAiResponse.fullScroll(View.FOCUS_DOWN) }
                }

                isGenerating = false
                when (val result = routed.result) {
                    is GeminiClient.StreamResult.Success -> {
                        val cleanedAnswer = TextFormatter.cleanAiOutput(aiResponseBuffer.toString())
                        tvAiResponse.text = cleanedAnswer
                        if (keepContext) {
                            lastUserPrompt = prompt
                            lastAnswer = cleanedAnswer
                            lastInteractionId = if (routed.modelUsed != PrefsManager.MODEL_OPENROUTER &&
                                routed.switchedFrom == null &&
                                !result.interactionId.isNullOrBlank()
                            ) {
                                result.interactionId
                            } else {
                                null
                            }
                        } else {
                            lastUserPrompt = null
                            lastAnswer = null
                            lastInteractionId = null
                        }
                        if (currentImage != null) {
                            clearAttachedImage()
                        }
                        aiPromptBuffer.clear()
                        syncPromptDisplay()
                        syncModelBadge()
                        tvAiStatus.text = when {
                            routed.switchedFrom != null ->
                                "Done • answered by ${PrefsManager.modelDisplayName(routed.modelUsed)}"
                            keepContext && lastInteractionId != null ->
                                "Done • Follow-up ready"
                            else -> "Done"
                        }
                        tvAiStatus.setTextColor(context.getColor(R.color.text_success))
                    }

                    is GeminiClient.StreamResult.Error -> {
                        isErrorDisplayed = true
                        tvAiResponse.text = result.message
                        tvAiResponse.setTextColor(context.getColor(R.color.text_error))
                        tvAiStatus.text = "Request failed"
                        tvAiStatus.setTextColor(context.getColor(R.color.text_error))
                    }
                }
            } catch (_: CancellationException) {
                isGenerating = false
                tvAiStatus.text = "Stopped"
                tvAiStatus.setTextColor(context.getColor(R.color.text_secondary))
            } finally {
                isGenerating = false
                syncGenerationControls()
            }
        }
    }

    private fun cancelGeneration() {
        activeJob?.cancel()
        activeJob = null
        isGenerating = false
        syncGenerationControls()
    }

    private fun insertAiResponse(replaceAll: Boolean) {
        val response = TextFormatter.cleanAiOutput(aiResponseBuffer.toString())
        if (response.isBlank()) return
        if (!host.insertOrReplaceAiResponse(response, replaceAll)) return

        if (prefs.autoCloseAfterInsert) {
            toggleAiMode(false)
        } else {
            tvAiStatus.text = if (replaceAll) "Replaced!" else "Inserted!"
            tvAiStatus.setTextColor(context.getColor(R.color.text_success))
        }
    }

    private fun copyAiResponse() {
        val text = TextFormatter.cleanAiOutput(aiResponseBuffer.toString())
        if (text.isBlank()) return
        copyToSystemClipboard("StarchyCheat Answer", text)
        tvAiStatus.setText(R.string.ai_status_copied)
        tvAiStatus.setTextColor(context.getColor(R.color.text_success))
    }

    private fun copyToSystemClipboard(label: String, text: String) {
        suppressClipRefreshUntilMs = SystemClock.uptimeMillis() + SELF_COPY_SUPPRESS_MS
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        clipboardStore.addClip(text)
    }

    private fun resetAiSession() {
        activeJob?.cancel()
        activeJob = null
        isGenerating = false
        isErrorDisplayed = false
        clearAttachedImage()
        aiPromptBuffer.clear()
        aiResponseBuffer.clear()
        lastInteractionId = null
        lastUserPrompt = null
        lastAnswer = null
        aiResponseCard.visibility = View.GONE
        btnOpenSettingsInline.visibility = View.GONE
        tvAiStatus.setText(R.string.ai_status_ready)
        tvAiStatus.setTextColor(context.getColor(R.color.text_secondary))
        syncModelBadge()
        syncPromptDisplay()
        syncGenerationControls()
    }

    private fun vibrateKey(view: View) {
        if (prefs.hapticFeedback) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val DOUBLE_TAP_MS = 350L
        private const val BACKSPACE_INITIAL_DELAY_MS = 400L
        private const val BACKSPACE_REPEAT_MS = 55L
        private const val FEEDBACK_FLASH_MS = 1200L
        private const val SELF_COPY_SUPPRESS_MS = 600L
    }
}
