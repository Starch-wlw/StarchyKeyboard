package com.geminikey.ime

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ImageCropActivity : Activity() {

    private lateinit var prefs: PrefsManager
    private lateinit var clipboardStore: ClipboardStore
    private val scope = MainScope()

    private lateinit var btnAuto: Button
    private lateinit var btnPick: Button
    private lateinit var btnClose: Button
    private lateinit var cropView: ImageCropView
    private lateinit var tvEmpty: TextView
    private lateinit var tvStatus: TextView
    private lateinit var askRow: LinearLayout
    private lateinit var etPrompt: EditText
    private lateinit var btnSend: Button
    private lateinit var btnAnswer: Button
    private lateinit var btnExtract: Button
    private lateinit var btnAsk: Button
    private lateinit var btnReset: Button
    private lateinit var resultCard: LinearLayout
    private lateinit var scrollResult: MaxHeightScrollView
    private lateinit var tvResult: TextView
    private lateinit var btnCopy: Button
    private lateinit var btnStopClear: Button

    private var loadedBitmap: Bitmap? = null
    private val resultBuffer = StringBuilder()
    private var activeJob: Job? = null
    private var isGenerating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_image_crop)

        prefs = PrefsManager(this)
        clipboardStore = ClipboardStore(this)

        bindViews()
        syncAutoButton()
        bindListeners()

        if (savedInstanceState == null) {
            launchPhotoPicker()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_IMAGE) return

        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            if (loadedBitmap == null) {
                finish()
            }
            return
        }

        val decoded = ImageCropUtil.decodeUriSafely(this, uri)
        if (decoded == null) {
            tvStatus.text = "Could not load selected image"
            tvStatus.setTextColor(getColor(R.color.text_error))
            return
        }

        val previous = loadedBitmap
        loadedBitmap = decoded
        cropView.setImageBitmap(decoded)
        if (previous != null && previous !== decoded && !previous.isRecycled) {
            previous.recycle()
        }

        tvEmpty.visibility = View.GONE
        tvStatus.text = defaultHint()
        tvStatus.setTextColor(getColor(R.color.text_secondary))
    }

    override fun onDestroy() {
        activeJob?.cancel()
        scope.cancel()
        cropView.setImageBitmap(null)
        loadedBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
        loadedBitmap = null
        super.onDestroy()
    }

    private fun bindViews() {
        btnAuto = findViewById(R.id.btn_gallery_auto)
        btnPick = findViewById(R.id.btn_gallery_pick)
        btnClose = findViewById(R.id.btn_gallery_close)
        cropView = findViewById(R.id.gallery_crop_view)
        tvEmpty = findViewById(R.id.tv_gallery_empty)
        tvStatus = findViewById(R.id.tv_gallery_status)
        askRow = findViewById(R.id.gallery_ask_row)
        etPrompt = findViewById(R.id.et_gallery_prompt)
        btnSend = findViewById(R.id.btn_gallery_send)
        btnAnswer = findViewById(R.id.btn_gallery_answer)
        btnExtract = findViewById(R.id.btn_gallery_extract)
        btnAsk = findViewById(R.id.btn_gallery_ask)
        btnReset = findViewById(R.id.btn_gallery_reset)
        resultCard = findViewById(R.id.gallery_result_card)
        scrollResult = findViewById(R.id.scroll_gallery_result)
        tvResult = findViewById(R.id.tv_gallery_result)
        btnCopy = findViewById(R.id.btn_gallery_copy)
        btnStopClear = findViewById(R.id.btn_gallery_stop_clear)

        scrollResult.setMaxHeightDp(156)
    }

    private fun defaultHint(): String = if (prefs.autoAnswerOnCrop) {
        "Drag over a question to auto-answer"
    } else {
        "Drag a box, then tap Answer or Extract"
    }

    private fun syncAutoButton() {
        val autoOn = prefs.autoAnswerOnCrop
        btnAuto.text = if (autoOn) "Auto: ON" else "Auto: OFF"
        btnAuto.setBackgroundResource(if (autoOn) R.drawable.bg_chip_primary else R.drawable.bg_chip)
        btnAuto.setTextColor(
            getColor(if (autoOn) R.color.text_on_accent else R.color.text_primary)
        )
        if (!cropView.hasValidSelection() && !isGenerating) {
            tvStatus.text = defaultHint()
            tvStatus.setTextColor(getColor(R.color.text_secondary))
        }
    }

    private fun bindListeners() {
        btnAuto.setOnClickListener {
            prefs.autoAnswerOnCrop = !prefs.autoAnswerOnCrop
            syncAutoButton()
        }
        btnPick.setOnClickListener { launchPhotoPicker() }
        btnClose.setOnClickListener { finish() }

        cropView.onSelectionChanged = { valid ->
            if (loadedBitmap != null && !isGenerating) {
                tvStatus.text = if (valid) {
                    "Selection ready — Answer, Extract, or Ask"
                } else {
                    defaultHint()
                }
                tvStatus.setTextColor(getColor(R.color.text_secondary))
            }
        }

        cropView.onSelectionFinished = {
            if (prefs.autoAnswerOnCrop && !isGenerating) {
                cropView.post {
                    if (!isDestroyed && !isFinishing) {
                        runOnCrop(ImageCropUtil.AUTO_ANSWER_PROMPT)
                    }
                }
            }
        }

        btnAnswer.setOnClickListener {
            runOnCrop(ImageCropUtil.AUTO_ANSWER_PROMPT)
        }

        btnExtract.setOnClickListener {
            runOnCrop(ImageCropUtil.EXTRACT_TEXT_PROMPT)
        }

        btnAsk.setOnClickListener {
            val showing = askRow.visibility == View.VISIBLE
            if (!showing) {
                askRow.visibility = View.VISIBLE
                etPrompt.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(etPrompt, InputMethodManager.SHOW_IMPLICIT)
            } else {
                val q = etPrompt.text.toString().trim()
                if (q.isNotEmpty()) {
                    runOnCrop(q)
                } else {
                    askRow.visibility = View.GONE
                }
            }
        }

        btnSend.setOnClickListener {
            val q = etPrompt.text.toString().trim().ifEmpty { ImageCropUtil.AUTO_ANSWER_PROMPT }
            runOnCrop(q)
        }

        etPrompt.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                val q = etPrompt.text.toString().trim().ifEmpty { ImageCropUtil.AUTO_ANSWER_PROMPT }
                runOnCrop(q)
                true
            } else {
                false
            }
        }

        btnReset.setOnClickListener {
            cropView.clearSelection()
            tvStatus.text = defaultHint()
            tvStatus.setTextColor(getColor(R.color.text_secondary))
        }

        btnCopy.setOnClickListener {
            val text = TextFormatter.cleanAiOutput(resultBuffer.toString())
            if (text.isNotBlank()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("StarchyCheat", text))
                clipboardStore.addClip(text)
                tvStatus.setText(R.string.ai_status_copied)
                tvStatus.setTextColor(getColor(R.color.text_success))
            }
        }

        btnStopClear.setOnClickListener {
            if (isGenerating) {
                activeJob?.cancel()
            } else {
                resultBuffer.clear()
                tvResult.text = ""
                resultCard.visibility = View.GONE
            }
        }
    }

    private fun launchPhotoPicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(intent, "Select Image"), REQ_PICK_IMAGE)
        } catch (_: Exception) {
            tvStatus.text = "No photo picker available"
            tvStatus.setTextColor(getColor(R.color.text_error))
        }
    }

    private fun runOnCrop(prompt: String) {
        val bmp = loadedBitmap
        if (bmp == null || bmp.isRecycled) {
            tvStatus.text = "Pick a photo first"
            tvStatus.setTextColor(getColor(R.color.text_error))
            return
        }
        val cropRect = cropView.getCropRectInBitmap()
        if (cropRect == null) {
            tvStatus.text = "Drag a box over text in the image first"
            tvStatus.setTextColor(getColor(R.color.text_error))
            return
        }

        val attached = ImageCropUtil.cropAndEncode(bmp, cropRect)
        if (attached == null) {
            tvStatus.text = "Selection is too small — drag a larger box"
            tvStatus.setTextColor(getColor(R.color.text_error))
            return
        }
        if (!attached.thumbnail.isRecycled) {
            attached.thumbnail.recycle()
        }

        prefs = PrefsManager(this)
        val missingKey = prefs.apiKey.trim().isEmpty() &&
            !(prefs.model == PrefsManager.MODEL_OPENROUTER && prefs.openRouterKey.isNotBlank())
        if (missingKey) {
            resultCard.visibility = View.VISIBLE
            tvResult.setText(R.string.ai_missing_key_msg)
            tvResult.setTextColor(getColor(R.color.text_error))
            tvStatus.text = "API key needed (open StarchyCheat Settings)"
            tvStatus.setTextColor(getColor(R.color.text_error))
            return
        }

        hideKeyboard()
        activeJob?.cancel()
        isGenerating = true
        resultBuffer.clear()
        resultCard.visibility = View.VISIBLE
        tvResult.text = ""
        tvResult.setTextColor(getColor(R.color.text_primary))
        tvStatus.setText(R.string.ai_status_thinking)
        tvStatus.setTextColor(getColor(R.color.ai_accent))
        syncGeneratingButtons()

        activeJob = scope.launch {
            try {
                val routed = AiRouter.ask(
                    prefs = prefs,
                    prompt = prompt,
                    systemPrompt = prefs.systemPrompt,
                    previousInteractionId = null,
                    keepContext = false,
                    history = emptyList(),
                    imageBase64 = attached.jpegBase64,
                    imageMimeType = attached.mimeType,
                    onSwitch = { from, to ->
                        tvStatus.text = "${PrefsManager.modelDisplayName(from)} limit hit → trying ${PrefsManager.modelDisplayName(to)}…"
                        tvStatus.setTextColor(getColor(R.color.text_secondary))
                    }
                ) { delta ->
                    resultBuffer.append(delta)
                    tvResult.text = TextFormatter.cleanAiOutput(resultBuffer.toString())
                    tvStatus.setText(R.string.ai_status_streaming)
                    scrollResult.post { scrollResult.fullScroll(View.FOCUS_DOWN) }
                }

                isGenerating = false
                when (val result = routed.result) {
                    is GeminiClient.StreamResult.Success -> {
                        tvResult.text = TextFormatter.cleanAiOutput(resultBuffer.toString())
                        tvStatus.text = if (routed.switchedFrom != null) {
                            "Done • answered by ${PrefsManager.modelDisplayName(routed.modelUsed)}"
                        } else {
                            "Done — tap Copy to paste anywhere"
                        }
                        tvStatus.setTextColor(getColor(R.color.text_success))
                    }
                    is GeminiClient.StreamResult.Error -> {
                        tvResult.text = result.message
                        tvResult.setTextColor(getColor(R.color.text_error))
                        tvStatus.text = "Request failed"
                        tvStatus.setTextColor(getColor(R.color.text_error))
                    }
                }
            } catch (_: CancellationException) {
                isGenerating = false
                tvStatus.text = "Stopped"
                tvStatus.setTextColor(getColor(R.color.text_secondary))
            } finally {
                isGenerating = false
                syncGeneratingButtons()
            }
        }
    }

    private fun syncGeneratingButtons() {
        btnStopClear.text = if (isGenerating) getString(R.string.ai_stop) else "Clear"
        btnCopy.isEnabled = !isGenerating && resultBuffer.isNotEmpty()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etPrompt.windowToken, 0)
    }

    companion object {
        private const val REQ_PICK_IMAGE = 101
    }
}
