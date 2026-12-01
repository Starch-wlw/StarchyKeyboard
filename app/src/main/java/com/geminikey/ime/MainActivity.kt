package com.geminikey.ime

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : Activity() {

    private lateinit var prefs: PrefsManager
    private val activityScope = MainScope()
    private var testJob: Job? = null

    private lateinit var tvStep1Status: TextView
    private lateinit var tvStep2Status: TextView
    private lateinit var btnEnableIme: Button
    private lateinit var btnSwitchIme: Button
    private lateinit var btnHighlightPhoto: Button

    private lateinit var tvVolumeServiceStatus: TextView
    private lateinit var btnAppInfoRestricted: Button
    private lateinit var btnEnableVolumeService: Button
    private lateinit var rgVolumeMode: RadioGroup
    private lateinit var rbVolLong: RadioButton
    private lateinit var rbVolDouble: RadioButton
    private lateinit var rbVolSingle: RadioButton
    private lateinit var rbVolOff: RadioButton

    private lateinit var rgOneHandMode: RadioGroup
    private lateinit var rbOneHandLeft: RadioButton
    private lateinit var rbOneHandRight: RadioButton
    private lateinit var rbOneHandOff: RadioButton

    private lateinit var etApiKey: EditText
    private lateinit var btnToggleKeyVisibility: Button
    private lateinit var rgModels: RadioGroup
    private lateinit var rbFlashLite: RadioButton
    private lateinit var rbHydrogen: RadioButton
    private lateinit var rbArgon: RadioButton
    private lateinit var rbOpenRouter: RadioButton
    private lateinit var rbCustom: RadioButton
    private lateinit var etCustomModel: EditText
    private lateinit var etSystemPrompt: EditText
    private lateinit var btnResetPrompt: Button
    private lateinit var swKeepContext: Switch
    private lateinit var swAutoClose: Switch
    private lateinit var swAutoAnswerCrop: Switch
    private lateinit var swAutoFallback: Switch
    private lateinit var swHaptic: Switch
    private lateinit var etOpenRouterKey: EditText
    private lateinit var etOpenRouterModel: EditText
    private lateinit var btnSaveSettings: Button
    private lateinit var btnTestKey: Button
    private lateinit var tvTestStatus: TextView

    private var keyVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = PrefsManager(this)

        tvStep1Status = findViewById(R.id.tv_step1_status)
        tvStep2Status = findViewById(R.id.tv_step2_status)
        btnEnableIme = findViewById(R.id.btn_enable_ime)
        btnSwitchIme = findViewById(R.id.btn_switch_ime)
        btnHighlightPhoto = findViewById(R.id.btn_highlight_photo)

        tvVolumeServiceStatus = findViewById(R.id.tv_volume_service_status)
        btnAppInfoRestricted = findViewById(R.id.btn_app_info_restricted)
        btnEnableVolumeService = findViewById(R.id.btn_enable_volume_service)
        rgVolumeMode = findViewById(R.id.rg_volume_mode)
        rbVolLong = findViewById(R.id.rb_vol_long)
        rbVolDouble = findViewById(R.id.rb_vol_double)
        rbVolSingle = findViewById(R.id.rb_vol_single)
        rbVolOff = findViewById(R.id.rb_vol_off)

        rgOneHandMode = findViewById(R.id.rg_one_hand_mode)
        rbOneHandLeft = findViewById(R.id.rb_one_hand_left)
        rbOneHandRight = findViewById(R.id.rb_one_hand_right)
        rbOneHandOff = findViewById(R.id.rb_one_hand_off)

        etApiKey = findViewById(R.id.et_api_key)
        btnToggleKeyVisibility = findViewById(R.id.btn_toggle_key_visibility)
        rgModels = findViewById(R.id.rg_models)
        rbFlashLite = findViewById(R.id.rb_flash_lite)
        rbHydrogen = findViewById(R.id.rb_hydrogen)
        rbArgon = findViewById(R.id.rb_argon)
        rbOpenRouter = findViewById(R.id.rb_openrouter)
        rbCustom = findViewById(R.id.rb_custom)
        etCustomModel = findViewById(R.id.et_custom_model)
        etSystemPrompt = findViewById(R.id.et_system_prompt)
        btnResetPrompt = findViewById(R.id.btn_reset_prompt)
        swKeepContext = findViewById(R.id.sw_keep_context)
        swAutoClose = findViewById(R.id.sw_auto_close)
        swAutoAnswerCrop = findViewById(R.id.sw_auto_answer_crop)
        swAutoFallback = findViewById(R.id.sw_auto_fallback)
        swHaptic = findViewById(R.id.sw_haptic)
        etOpenRouterKey = findViewById(R.id.et_openrouter_key)
        etOpenRouterModel = findViewById(R.id.et_openrouter_model)
        btnSaveSettings = findViewById(R.id.btn_save_settings)
        btnTestKey = findViewById(R.id.btn_test_key)
        tvTestStatus = findViewById(R.id.tv_test_status)

        loadPrefsIntoUi()
        bindListeners()
        refreshSetupStatus()
    }

    override fun onResume() {
        super.onResume()
        swAutoAnswerCrop.isChecked = prefs.autoAnswerOnCrop
        swAutoFallback.isChecked = prefs.autoFallback
        syncSelectedModelUi()
        refreshSetupStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshSetupStatus()
        }
    }

    override fun onDestroy() {
        activityScope.cancel()
        super.onDestroy()
    }

    private fun loadPrefsIntoUi() {
        etApiKey.setText(prefs.apiKey)
        etSystemPrompt.setText(prefs.systemPrompt)
        swKeepContext.isChecked = prefs.keepContext
        swAutoClose.isChecked = prefs.autoCloseAfterInsert
        swAutoAnswerCrop.isChecked = prefs.autoAnswerOnCrop
        swAutoFallback.isChecked = prefs.autoFallback
        swHaptic.isChecked = prefs.hapticFeedback
        etOpenRouterKey.setText(prefs.openRouterKey)
        etOpenRouterModel.setText(prefs.openRouterModel)

        syncSelectedModelUi()

        when (prefs.volumeTriggerMode) {
            PrefsManager.VOLUME_MODE_DOUBLE_PRESS -> rbVolDouble.isChecked = true
            PrefsManager.VOLUME_MODE_SINGLE_PRESS -> rbVolSingle.isChecked = true
            PrefsManager.VOLUME_MODE_OFF -> rbVolOff.isChecked = true
            else -> rbVolLong.isChecked = true
        }

        when (prefs.oneHandMode) {
            PrefsManager.ONE_HAND_RIGHT -> rbOneHandRight.isChecked = true
            PrefsManager.ONE_HAND_OFF -> rbOneHandOff.isChecked = true
            else -> rbOneHandLeft.isChecked = true
        }
    }

    private fun syncSelectedModelUi() {
        when (prefs.model) {
            PrefsManager.MODEL_FLASH_LITE -> rbFlashLite.isChecked = true
            PrefsManager.MODEL_HYDROGEN -> rbHydrogen.isChecked = true
            PrefsManager.MODEL_ARGON -> rbArgon.isChecked = true
            PrefsManager.MODEL_OPENROUTER -> rbOpenRouter.isChecked = true
            else -> {
                rbCustom.isChecked = true
                etCustomModel.setText(prefs.model)
            }
        }
        etCustomModel.visibility = if (rbCustom.isChecked) View.VISIBLE else View.GONE
    }

    private fun bindListeners() {
        btnEnableIme.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }

        btnSwitchIme.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        btnHighlightPhoto.setOnClickListener {
            startActivity(Intent(this, ImageCropActivity::class.java))
        }

        btnAppInfoRestricted.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        btnEnableVolumeService.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnToggleKeyVisibility.setOnClickListener {
            keyVisible = !keyVisible
            val selection = etApiKey.selectionEnd.coerceAtLeast(0)
            etApiKey.inputType = if (keyVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            etApiKey.setSelection(selection.coerceAtMost(etApiKey.text?.length ?: 0))
            btnToggleKeyVisibility.text = if (keyVisible) "Hide" else "Show"
        }

        rgModels.setOnCheckedChangeListener { _, checkedId ->
            etCustomModel.visibility = if (checkedId == R.id.rb_custom) View.VISIBLE else View.GONE
        }

        rgVolumeMode.setOnCheckedChangeListener { _, _ ->
            prefs.volumeTriggerMode = selectedVolumeMode()
        }

        rgOneHandMode.setOnCheckedChangeListener { _, _ ->
            val mode = selectedOneHandMode()
            prefs.oneHandMode = mode
            if (mode == PrefsManager.ONE_HAND_LEFT || mode == PrefsManager.ONE_HAND_RIGHT) {
                prefs.lastOneHandSide = mode
            }
        }

        btnResetPrompt.setOnClickListener {
            etSystemPrompt.setText(PrefsManager.DEFAULT_SYSTEM_PROMPT)
        }

        swAutoAnswerCrop.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoAnswerOnCrop = isChecked
        }

        swAutoFallback.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoFallback = isChecked
        }

        btnSaveSettings.setOnClickListener {
            saveUiToPrefs()
            showStatus("Settings saved.", R.color.text_success)
        }

        btnTestKey.setOnClickListener {
            saveUiToPrefs()
            runApiKeyTest()
        }
    }

    private fun selectedModelId(): String {
        return when (rgModels.checkedRadioButtonId) {
            R.id.rb_flash_lite -> PrefsManager.MODEL_FLASH_LITE
            R.id.rb_hydrogen -> PrefsManager.MODEL_HYDROGEN
            R.id.rb_argon -> PrefsManager.MODEL_ARGON
            R.id.rb_openrouter -> PrefsManager.MODEL_OPENROUTER
            R.id.rb_custom -> etCustomModel.text.toString().trim()
                .ifBlank { PrefsManager.MODEL_FLASH_LITE }
            else -> PrefsManager.MODEL_FLASH_LITE
        }
    }

    private fun selectedVolumeMode(): String {
        return when (rgVolumeMode.checkedRadioButtonId) {
            R.id.rb_vol_double -> PrefsManager.VOLUME_MODE_DOUBLE_PRESS
            R.id.rb_vol_single -> PrefsManager.VOLUME_MODE_SINGLE_PRESS
            R.id.rb_vol_off -> PrefsManager.VOLUME_MODE_OFF
            else -> PrefsManager.VOLUME_MODE_LONG_PRESS
        }
    }

    private fun selectedOneHandMode(): String {
        return when (rgOneHandMode.checkedRadioButtonId) {
            R.id.rb_one_hand_right -> PrefsManager.ONE_HAND_RIGHT
            R.id.rb_one_hand_off -> PrefsManager.ONE_HAND_OFF
            else -> PrefsManager.ONE_HAND_LEFT
        }
    }

    private fun saveUiToPrefs() {
        prefs.apiKey = etApiKey.text.toString().trim()
        prefs.model = selectedModelId()
        prefs.volumeTriggerMode = selectedVolumeMode()
        val oneHand = selectedOneHandMode()
        prefs.oneHandMode = oneHand
        if (oneHand == PrefsManager.ONE_HAND_LEFT || oneHand == PrefsManager.ONE_HAND_RIGHT) {
            prefs.lastOneHandSide = oneHand
        }
        prefs.systemPrompt = etSystemPrompt.text.toString().trim()
            .ifBlank { PrefsManager.DEFAULT_SYSTEM_PROMPT }
        prefs.keepContext = swKeepContext.isChecked
        prefs.autoCloseAfterInsert = swAutoClose.isChecked
        prefs.autoAnswerOnCrop = swAutoAnswerCrop.isChecked
        prefs.autoFallback = swAutoFallback.isChecked
        prefs.hapticFeedback = swHaptic.isChecked
        prefs.openRouterKey = etOpenRouterKey.text.toString().trim()
        prefs.openRouterModel = etOpenRouterModel.text.toString().trim()
            .ifBlank { PrefsManager.DEFAULT_OPENROUTER_MODEL }
    }

    private fun runApiKeyTest() {
        val key = prefs.apiKey
        val model = prefs.model

        testJob?.cancel()
        btnTestKey.isEnabled = false
        showStatus("Testing $model…", R.color.ai_accent)

        testJob = activityScope.launch {
            try {
                when (val result = GeminiClient.testApiKey(key, model)) {
                    is GeminiClient.TestResult.Success -> {
                        showStatus(
                            "Connected ($model, ${result.elapsedMs} ms): ${result.replyText}",
                            R.color.text_success
                        )
                    }
                    is GeminiClient.TestResult.Error -> {
                        showStatus("Test failed: ${result.message}", R.color.text_error)
                    }
                }
            } catch (_: CancellationException) {
            } finally {
                btnTestKey.isEnabled = true
            }
        }
    }

    private fun showStatus(message: String, colorRes: Int) {
        tvTestStatus.visibility = View.VISIBLE
        tvTestStatus.text = message
        tvTestStatus.setTextColor(getColor(colorRes))
    }

    private fun refreshSetupStatus() {
        val enabled = isImeEnabled()
        val selected = isImeSelected()

        tvStep1Status.text = if (enabled) {
            "Step 1: Enable in Android Settings — Enabled ✓"
        } else {
            "Step 1: Enable in Android Settings — Not enabled yet"
        }
        tvStep1Status.setTextColor(
            getColor(if (enabled) R.color.text_success else R.color.text_secondary)
        )

        tvStep2Status.text = if (selected) {
            "Step 2: Select StarchyCheat as active keyboard — Active ✓"
        } else {
            "Step 2: Select StarchyCheat as active keyboard — Not active yet"
        }
        tvStep2Status.setTextColor(
            getColor(if (selected) R.color.text_success else R.color.text_secondary)
        )

        val volumeEnabled = isVolumeServiceEnabled()
        tvVolumeServiceStatus.text = if (volumeEnabled) {
            "Volume Trigger Service: Enabled ✓"
        } else {
            "Volume Trigger Service: Not enabled yet"
        }
        tvVolumeServiceStatus.setTextColor(
            getColor(if (volumeEnabled) R.color.text_success else R.color.text_secondary)
        )
    }

    private fun isVolumeServiceEnabled(): Boolean {
        if (GeminiKeyBus.isVolumeServiceRunning) return true
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val comp = ComponentName(this, VolumeTriggerService::class.java)
        return enabled.contains(comp.flattenToShortString()) ||
            enabled.contains(comp.flattenToString())
    }

    private fun isImeEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isImeSelected(): Boolean {
        val current = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ) ?: return false
        val comp = ComponentName(this, GeminiKeyboardService::class.java)
        return current == comp.flattenToShortString() ||
            current == comp.flattenToString() ||
            current.startsWith("$packageName/")
    }
}
