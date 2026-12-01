package com.geminikey.ime

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

class GeminiKeyboardService : InputMethodService() {

    private lateinit var clipboardStore: ClipboardStore
    private var clipboardManager: ClipboardManager? = null
    private var controller: KeyboardUiController? = null

    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        val activeController = controller
        if (activeController != null) {
            activeController.onSystemClipboardChanged()
        } else if (::clipboardStore.isInitialized) {
            clipboardStore.captureSystemClipboard(this)
        }
    }

    private val imeHost = object : KeyboardHost {
        override val isOverlayMode: Boolean = false
        override val hasExternalInput: Boolean = true

        override fun commitText(text: String) {
            currentInputConnection?.commitText(text, 1)
        }

        override fun deleteBackward(fromRepeat: Boolean): Boolean {
            val ic = currentInputConnection ?: return false
            val selected = ic.getSelectedText(0)
            if (!selected.isNullOrEmpty()) {
                ic.commitText("", 1)
                return true
            }
            val before = ic.getTextBeforeCursor(2, 0)
            if (before.isNullOrEmpty()) {
                return false
            }
            val deleteCount = if (before.length >= 2 && Character.isSurrogatePair(
                    before[before.length - 2],
                    before[before.length - 1]
                )
            ) 2 else 1
            ic.deleteSurroundingText(deleteCount, 0)
            return true
        }

        override fun handleEnter() {
            val ic = currentInputConnection ?: return
            val info = currentInputEditorInfo
            val action = currentImeAction()
            val isMultiLine = info != null &&
                (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

            if (!isMultiLine && action != EditorInfo.IME_ACTION_NONE &&
                action != EditorInfo.IME_ACTION_UNSPECIFIED
            ) {
                if (ic.performEditorAction(action)) return
            }
            ic.commitText("\n", 1)
        }

        override fun currentImeAction(): Int {
            val info = currentInputEditorInfo ?: return EditorInfo.IME_ACTION_NONE
            if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
                return EditorInfo.IME_ACTION_NONE
            }
            return info.imeOptions and EditorInfo.IME_MASK_ACTION
        }

        override fun getHostText(): String? {
            if (isPasswordField()) return null
            val ic = currentInputConnection ?: return null
            val selected = ic.getSelectedText(0)?.toString()?.trim()
            if (!selected.isNullOrEmpty()) {
                return selected
            }
            val before = ic.getTextBeforeCursor(1500, 0)?.toString() ?: ""
            val after = ic.getTextAfterCursor(500, 0)?.toString() ?: ""
            return (before + after).trim().ifEmpty { null }
        }

        override fun isPasswordField(): Boolean {
            val inputType = currentInputEditorInfo?.inputType ?: return false
            val cls = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            if (cls == InputType.TYPE_CLASS_TEXT) {
                return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            }
            if (cls == InputType.TYPE_CLASS_NUMBER) {
                return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            }
            return false
        }

        override fun insertOrReplaceAiResponse(text: String, replaceAll: Boolean): Boolean {
            val ic = currentInputConnection ?: return false
            if (replaceAll) {
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText(text, 1)
                } else {
                    ic.beginBatchEdit()
                    val beforeLen = ic.getTextBeforeCursor(5000, 0)?.length ?: 0
                    val afterLen = ic.getTextAfterCursor(5000, 0)?.length ?: 0
                    if (beforeLen > 0 || afterLen > 0) {
                        ic.deleteSurroundingText(beforeLen, afterLen)
                    }
                    ic.commitText(text, 1)
                    ic.endBatchEdit()
                }
            } else {
                ic.commitText(text, 1)
            }
            return true
        }

        override fun onGlobeTap() {
            val switched = try {
                switchToNextInputMethod(false)
            } catch (_: Exception) {
                false
            }
            if (!switched) {
                onGlobeLongPress()
            }
        }

        override fun onGlobeLongPress() {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        override fun requestClose() {
            requestHideSelf(0)
        }

        override fun openSettings() {
            val intent = Intent(this@GeminiKeyboardService, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }

        override fun launchImageScan() {
            if (!GeminiKeyBus.requestScreenCrop()) {
                val intent = Intent(this@GeminiKeyboardService, ImageCropActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        clipboardStore = ClipboardStore(this)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipChangedListener)
    }

    @SuppressLint("InflateParams")
    override fun onCreateInputView(): View {
        controller?.destroy()
        controller = null

        if (!::clipboardStore.isInitialized) {
            clipboardStore = ClipboardStore(this)
        }

        val root = layoutInflater.inflate(R.layout.keyboard_view, null)
        controller = KeyboardUiController(
            context = this,
            root = root,
            clipboardStore = clipboardStore,
            host = imeHost
        )
        return root
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onWindowShown() {
        super.onWindowShown()
        GeminiKeyBus.dismissOverlayIfVisible()
        GeminiKeyBus.isKeyboardVisible = true
        GeminiKeyBus.onHideImeKeyboard = { requestHideSelf(0) }
    }

    override fun onWindowHidden() {
        GeminiKeyBus.isKeyboardVisible = false
        super.onWindowHidden()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        controller?.onInputStarted()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        controller?.onInputFinished()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        controller?.destroy()
        controller = null
        GeminiKeyBus.isKeyboardVisible = false
        GeminiKeyBus.onHideImeKeyboard = null
        clipboardManager?.removePrimaryClipChangedListener(clipChangedListener)
        super.onDestroy()
    }
}
