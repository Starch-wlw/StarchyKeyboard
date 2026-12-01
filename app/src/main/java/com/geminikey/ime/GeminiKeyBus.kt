package com.geminikey.ime

import android.os.Build
import android.os.Handler
import android.os.Looper

object GeminiKeyBus {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var isVolumeServiceRunning: Boolean = false

    @Volatile
    var isOverlayVisible: Boolean = false

    @Volatile
    var isKeyboardVisible: Boolean = false

    var onShowOverlay: (() -> Unit)? = null
    var onHideOverlay: (() -> Unit)? = null
    var onHideImeKeyboard: (() -> Unit)? = null
    var onStartScreenCrop: (() -> Unit)? = null

    fun requestScreenCrop(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val trigger = onStartScreenCrop ?: return false
        if (!isVolumeServiceRunning) return false
        mainHandler.post { trigger() }
        return true
    }

    fun dispatchVolumeToggleKeyboard() {
        mainHandler.post {
            when {
                isOverlayVisible && onHideOverlay != null -> {
                    onHideOverlay?.invoke()
                }
                isKeyboardVisible && onHideImeKeyboard != null -> {
                    onHideImeKeyboard?.invoke()
                }
                else -> {
                    onShowOverlay?.invoke()
                }
            }
        }
    }

    fun dismissOverlayIfVisible() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (isOverlayVisible) {
                onHideOverlay?.invoke()
            }
        } else {
            mainHandler.post {
                if (isOverlayVisible) {
                    onHideOverlay?.invoke()
                }
            }
        }
    }
}
