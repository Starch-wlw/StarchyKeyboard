package com.geminikey.ime

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class VolumeTriggerService : AccessibilityService() {

    private lateinit var volumeDownHelper: VolumeDownHelper
    private lateinit var clipboardStore: ClipboardStore

    private var isServiceConnected = false
    private var windowManager: WindowManager? = null
    private var overlayRoot: View? = null
    private var overlayController: KeyboardUiController? = null
    private var cropOverlayRoot: View? = null
    private var capturedBitmap: Bitmap? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var clipboardManager: ClipboardManager? = null
    private var clipListenerRegistered = false
    private val overlayClipListener = ClipboardManager.OnPrimaryClipChangedListener {
        overlayController?.onSystemClipboardChanged()
    }

    private var screenOffReceiverRegistered = false
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                dismissCropOverlay()
                hideOverlay()
            }
        }
    }

    private val overlayHost = object : KeyboardHost {
        override val isOverlayMode: Boolean = true
        override val hasExternalInput: Boolean = false

        override fun commitText(text: String) {
            // Handled directly via KeyboardUiController's overlay scratchpad buffer.
        }

        override fun deleteBackward(fromRepeat: Boolean): Boolean = false

        override fun handleEnter() {
            // Handled directly via KeyboardUiController's overlay scratchpad buffer.
        }

        override fun currentImeAction(): Int = EditorInfo.IME_ACTION_NONE

        override fun getHostText(): String? = null

        override fun isPasswordField(): Boolean = false

        override fun insertOrReplaceAiResponse(text: String, replaceAll: Boolean): Boolean = false

        override fun onGlobeTap() {
            hideOverlay()
        }

        override fun onGlobeLongPress() {
            hideOverlay()
        }

        override fun requestClose() {
            hideOverlay()
        }

        override fun openSettings() {
            hideOverlay()
            val intent = Intent(this@VolumeTriggerService, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }

        override fun launchImageScan() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startScreenCaptureAndCrop()
            } else {
                openGalleryCropFallback()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceConnected = true
        clipboardStore = ClipboardStore(this)
        volumeDownHelper = VolumeDownHelper(this) {
            if (cropOverlayRoot != null) {
                dismissCropOverlay()
            } else {
                GeminiKeyBus.dispatchVolumeToggleKeyboard()
            }
        }
        GeminiKeyBus.onShowOverlay = { showOverlay() }
        GeminiKeyBus.onHideOverlay = { hideOverlay() }
        GeminiKeyBus.onStartScreenCrop = { startScreenCaptureAndCrop() }
        GeminiKeyBus.isVolumeServiceRunning = true
        registerScreenOffReceiver()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used; only hardware Volume Down events are observed.
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null || event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (power != null && !power.isInteractive) return false

        if (!::volumeDownHelper.isInitialized) {
            volumeDownHelper = VolumeDownHelper(this) {
                if (cropOverlayRoot != null) {
                    dismissCropOverlay()
                } else {
                    GeminiKeyBus.dispatchVolumeToggleKeyboard()
                }
            }
        }
        val mode = PrefsManager(this).volumeTriggerMode
        return volumeDownHelper.handleKeyEvent(event, mode)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlayController?.onConfigurationChanged()
    }

    override fun onInterrupt() {
        if (::volumeDownHelper.isInitialized) volumeDownHelper.reset()
        dismissCropOverlay()
        hideOverlay()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardownService()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardownService()
        super.onDestroy()
    }

    private fun showOverlay() {
        if (!isServiceConnected || overlayRoot != null) return

        // Obtain WindowManager lazily from AccessibilityService itself so WMS binds mWindowToken.
        val wm = windowManager
            ?: (getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.also {
                windowManager = it
            }
            ?: return

        if (!::clipboardStore.isInitialized) {
            clipboardStore = ClipboardStore(this)
        }
        clipboardStore.captureSystemClipboard(this)

        val themedContext = ContextThemeWrapper(this, R.style.Theme_GeminiKey)
        val wrapper = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themedContext.getColor(R.color.kb_bg))
        }

        val hairlineHeightPx = (1 * themedContext.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val hairline = View(themedContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                hairlineHeightPx
            )
            setBackgroundColor(themedContext.getColor(R.color.stroke_subtle))
        }
        wrapper.addView(hairline)

        val keyboardRoot = LayoutInflater.from(themedContext)
            .inflate(R.layout.keyboard_view, wrapper, false)
        wrapper.addView(keyboardRoot)

        wrapper.setOnApplyWindowInsetsListener { view, insets ->
            val bottomInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(
                    WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
                ).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            if (view.paddingBottom != bottomInset) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bottomInset)
            }
            insets
        }

        val controller = KeyboardUiController(
            context = themedContext,
            root = keyboardRoot,
            clipboardStore = clipboardStore,
            host = overlayHost
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = WindowInsets.Type.systemBars()
                fitInsetsSides = WindowInsets.Side.all()
            }
        }

        try {
            wm.addView(wrapper, params)
            wrapper.requestApplyInsets()
            overlayRoot = wrapper
            overlayController = controller
            GeminiKeyBus.isOverlayVisible = true
            registerOverlayClipListener()
        } catch (_: Exception) {
            controller.destroy()
            overlayRoot = null
            overlayController = null
            GeminiKeyBus.isOverlayVisible = false
        }
    }

    private fun hideOverlay() {
        unregisterOverlayClipListener()
        overlayController?.destroy()
        overlayController = null

        val root = overlayRoot
        overlayRoot = null
        if (root != null) {
            try {
                if (root.isAttachedToWindow) {
                    windowManager?.removeViewImmediate(root)
                }
            } catch (_: Exception) {
            }
        }
        GeminiKeyBus.isOverlayVisible = false
    }

    private fun registerOverlayClipListener() {
        if (clipListenerRegistered) return
        val cm = clipboardManager
            ?: (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.also {
                clipboardManager = it
            }
            ?: return
        try {
            cm.addPrimaryClipChangedListener(overlayClipListener)
            clipListenerRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterOverlayClipListener() {
        if (!clipListenerRegistered) return
        try {
            clipboardManager?.removePrimaryClipChangedListener(overlayClipListener)
        } catch (_: Exception) {
        }
        clipListenerRegistered = false
    }

    private fun registerScreenOffReceiver() {
        if (screenOffReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screenOffReceiver, filter)
            }
            screenOffReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterScreenOffReceiver() {
        if (!screenOffReceiverRegistered) return
        try {
            unregisterReceiver(screenOffReceiver)
        } catch (_: Exception) {
        }
        screenOffReceiverRegistered = false
    }

    private fun startScreenCaptureAndCrop() {
        if (!isServiceConnected || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            openGalleryCropFallback()
            return
        }

        dismissCropOverlay()
        hideOverlay()
        GeminiKeyBus.onHideImeKeyboard?.invoke()

        mainHandler.postDelayed({
            if (!isServiceConnected) return@postDelayed
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val hwBuffer = screenshot.hardwareBuffer
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                            val swBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap?.recycle()
                            hwBuffer.close()

                            mainHandler.post {
                                if (swBitmap != null && isServiceConnected) {
                                    showCropOverlay(swBitmap)
                                } else {
                                    swBitmap?.recycle()
                                    openGalleryCropFallback()
                                }
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            mainHandler.post { openGalleryCropFallback() }
                        }
                    }
                )
            } catch (_: Exception) {
                openGalleryCropFallback()
            }
        }, SCREENSHOT_HIDE_DELAY_MS)
    }

    private fun showCropOverlay(bitmap: Bitmap) {
        if (!isServiceConnected) {
            bitmap.recycle()
            return
        }
        val wm = windowManager
            ?: (getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.also {
                windowManager = it
            }
            ?: run {
                bitmap.recycle()
                return
            }

        dismissCropOverlay()
        capturedBitmap = bitmap

        val themedContext = ContextThemeWrapper(this, R.style.Theme_GeminiKey)
        val root = LayoutInflater.from(themedContext)
            .inflate(R.layout.screen_crop_overlay, null)

        val cropView = root.findViewById<ImageCropView>(R.id.crop_view)
        val cropTopBar = root.findViewById<LinearLayout>(R.id.crop_top_bar)
        val cropBottomBar = root.findViewById<LinearLayout>(R.id.crop_bottom_bar)
        val tvCropHint = root.findViewById<TextView>(R.id.tv_crop_hint)
        val btnAuto = root.findViewById<Button>(R.id.btn_crop_auto)
        val btnGallery = root.findViewById<Button>(R.id.btn_crop_gallery)
        val btnCancel = root.findViewById<Button>(R.id.btn_crop_cancel)
        val btnAnswer = root.findViewById<Button>(R.id.btn_crop_answer)
        val btnExtract = root.findViewById<Button>(R.id.btn_crop_extract)
        val btnAsk = root.findViewById<Button>(R.id.btn_crop_ask)
        val btnReset = root.findViewById<Button>(R.id.btn_crop_reset)

        val cropPrefs = PrefsManager(this)
        var autoTriggered = false

        fun defaultHint(): String = if (cropPrefs.autoAnswerOnCrop) {
            "Drag over a question to auto-answer"
        } else {
            "Drag a box, then tap Answer or Extract"
        }

        fun syncAutoButton() {
            val autoOn = cropPrefs.autoAnswerOnCrop
            btnAuto.text = if (autoOn) "Auto: ON" else "Auto: OFF"
            btnAuto.setBackgroundResource(if (autoOn) R.drawable.bg_chip_primary else R.drawable.bg_chip)
            btnAuto.setTextColor(
                themedContext.getColor(if (autoOn) R.color.text_on_accent else R.color.text_primary)
            )
            if (!cropView.hasValidSelection()) {
                tvCropHint.text = defaultHint()
                tvCropHint.setTextColor(themedContext.getColor(R.color.text_primary))
            }
        }

        val pad12 = (12 * themedContext.resources.displayMetrics.density).toInt()
        root.setOnApplyWindowInsetsListener { _, insets ->
            val topInset: Int
            val bottomInset: Int
            val leftInset: Int
            val rightInset: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                topInset = sys.top
                bottomInset = sys.bottom
                leftInset = sys.left
                rightInset = sys.right
            } else {
                @Suppress("DEPRECATION")
                topInset = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottomInset = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION")
                leftInset = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                rightInset = insets.systemWindowInsetRight
            }
            cropTopBar.setPadding(pad12 + leftInset, pad12 + topInset, pad12 + rightInset, pad12)
            cropBottomBar.setPadding(pad12 + leftInset, pad12, pad12 + rightInset, pad12 + bottomInset)
            insets
        }

        cropView.setImageBitmap(bitmap)
        syncAutoButton()

        cropView.onSelectionChanged = { valid ->
            tvCropHint.text = if (valid) {
                "Selection ready — Answer, Extract, or Ask"
            } else {
                defaultHint()
            }
            tvCropHint.setTextColor(themedContext.getColor(R.color.text_primary))
        }

        fun handleCropAction(action: CropAction) {
            val rect = cropView.getCropRectInBitmap()
            if (rect == null) {
                autoTriggered = false
                tvCropHint.text = "Drag a box over text first"
                tvCropHint.setTextColor(themedContext.getColor(R.color.text_error))
                return
            }
            val attached = ImageCropUtil.cropAndEncode(bitmap, rect)
            if (attached == null) {
                autoTriggered = false
                tvCropHint.text = "Selection too small — drag a larger box"
                tvCropHint.setTextColor(themedContext.getColor(R.color.text_error))
                return
            }
            dismissCropOverlay()
            showOverlay()
            overlayController?.attachImageAndOpenAi(attached, action = action)
        }

        cropView.onSelectionFinished = {
            if (cropPrefs.autoAnswerOnCrop && !autoTriggered) {
                autoTriggered = true
                cropView.post {
                    if (cropOverlayRoot === root) {
                        handleCropAction(CropAction.AUTO_ANSWER)
                    }
                }
            }
        }

        btnAuto.setOnClickListener {
            cropPrefs.autoAnswerOnCrop = !cropPrefs.autoAnswerOnCrop
            syncAutoButton()
        }
        btnAnswer.setOnClickListener { handleCropAction(CropAction.AUTO_ANSWER) }
        btnExtract.setOnClickListener { handleCropAction(CropAction.EXTRACT_TEXT) }
        btnAsk.setOnClickListener { handleCropAction(CropAction.ATTACH_ONLY) }
        btnReset.setOnClickListener {
            autoTriggered = false
            cropView.clearSelection()
            tvCropHint.text = defaultHint()
            tvCropHint.setTextColor(themedContext.getColor(R.color.text_primary))
        }
        btnGallery.setOnClickListener {
            dismissCropOverlay()
            openGalleryCropFallback()
        }
        btnCancel.setOnClickListener { dismissCropOverlay() }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            wm.addView(root, params)
            root.requestApplyInsets()
            cropOverlayRoot = root
        } catch (_: Exception) {
            cropView.setImageBitmap(null)
            capturedBitmap?.recycle()
            capturedBitmap = null
            cropOverlayRoot = null
            openGalleryCropFallback()
        }
    }

    private fun dismissCropOverlay() {
        val root = cropOverlayRoot
        cropOverlayRoot = null
        if (root != null) {
            try {
                root.findViewById<ImageCropView>(R.id.crop_view)?.setImageBitmap(null)
                if (root.isAttachedToWindow) {
                    windowManager?.removeViewImmediate(root)
                }
            } catch (_: Exception) {
            }
        }
        capturedBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
        capturedBitmap = null
    }

    private fun openGalleryCropFallback() {
        hideOverlay()
        val intent = Intent(this, ImageCropActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun teardownService() {
        isServiceConnected = false
        mainHandler.removeCallbacksAndMessages(null)
        if (::volumeDownHelper.isInitialized) volumeDownHelper.reset()
        dismissCropOverlay()
        hideOverlay()
        unregisterScreenOffReceiver()
        windowManager = null
        GeminiKeyBus.onShowOverlay = null
        GeminiKeyBus.onHideOverlay = null
        GeminiKeyBus.onStartScreenCrop = null
        GeminiKeyBus.isVolumeServiceRunning = false
    }

    companion object {
        private const val SCREENSHOT_HIDE_DELAY_MS = 140L
    }
}
