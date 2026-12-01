package com.geminikey.ime

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Volume Down gesture detector used inside VolumeTriggerService
 * to toggle the GeminiKey overlay or IME keyboard.
 */
class VolumeDownHelper(
    private val context: Context,
    private val onTrigger: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var longPressFired = false
    private var pendingSingleTap = false

    private val longPressRunnable = Runnable {
        longPressFired = true
        onTrigger()
    }

    private val singleTapRunnable = Runnable {
        pendingSingleTap = false
        lowerVolumeOneStep()
    }

    fun handleKeyEvent(event: KeyEvent?, mode: String): Boolean {
        if (event == null || event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (mode == PrefsManager.VOLUME_MODE_OFF) return false

        return when (mode) {
            PrefsManager.VOLUME_MODE_LONG_PRESS -> handleLongPress(event)
            PrefsManager.VOLUME_MODE_DOUBLE_PRESS -> handleDoublePress(event)
            PrefsManager.VOLUME_MODE_SINGLE_PRESS -> handleSinglePress(event)
            else -> false
        }
    }

    fun reset() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(singleTapRunnable)
        longPressFired = false
        pendingSingleTap = false
    }

    private fun handleLongPress(event: KeyEvent): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    longPressFired = false
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
                }
                true
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                val canceled = (event.flags and KeyEvent.FLAG_CANCELED) != 0
                if (!longPressFired && !canceled) {
                    lowerVolumeOneStep()
                }
                longPressFired = false
                true
            }
            else -> false
        }
    }

    private fun handleDoublePress(event: KeyEvent): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    if (pendingSingleTap) {
                        handler.removeCallbacks(singleTapRunnable)
                        pendingSingleTap = false
                        onTrigger()
                    } else {
                        pendingSingleTap = true
                        handler.postDelayed(singleTapRunnable, DOUBLE_PRESS_WINDOW_MS)
                    }
                }
                true
            }
            KeyEvent.ACTION_UP -> true
            else -> false
        }
    }

    private fun handleSinglePress(event: KeyEvent): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    onTrigger()
                }
                true
            }
            KeyEvent.ACTION_UP -> true
            else -> false
        }
    }

    private fun lowerVolumeOneStep() {
        try {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audio.adjustSuggestedStreamVolume(
                AudioManager.ADJUST_LOWER,
                AudioManager.USE_DEFAULT_STREAM_TYPE,
                AudioManager.FLAG_SHOW_UI
            )
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val LONG_PRESS_DELAY_MS = 400L
        private const val DOUBLE_PRESS_WINDOW_MS = 350L
    }
}
