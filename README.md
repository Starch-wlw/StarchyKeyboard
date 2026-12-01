# StarchyCheat — AI Assistant Keyboard for Android

**StarchyCheat** is a lightweight custom Android keyboard (`InputMethodService`) with a toggleable inline AI assistant powered by the **Gemini Interactions API (`v1beta/interactions`)**.

Instead of switching out of WhatsApp, Messenger, Gmail, or Notes to ask an AI question, tap **Ask AI** right on the top bar of your keyboard, type your question, watch Gemini stream the answer live inside the keyboard, and either read it or tap **Insert** / **Replace** / **Copy**.

---

## Features

- **Clean Monochrome White & Gray Theme**: Crisp light white-and-gray palette with neutral charcoal accents and zero blue tint across the keyboard, settings screen, and app icon.
- **1-Tap AI Toggle (`Ask AI` / `AI ON`)**:
  - **OFF**: Acts as a clean white/gray QWERTY keyboard (`ABC`, `?123`, `=\<`, Shift/Caps Lock, repeating Backspace, Globe switcher).
  - **ON**: Keyboard keystrokes route into the inline AI prompt bar instead of the app behind it. Pressing **Ask ↵** or **Ask** streams Gemini's response directly inside the keyboard.
- **Drag-to-Highlight Image Text (`📷` + Gemini Vision)**:
  - **1-Tap Screen Scan (Android 11+ with Volume Trigger Accessibility enabled)**: Tap **📷** on the keyboard toolbar to freeze the current screen, drag a selection box around any text/equation/diagram, and tap **Extract Text** or **Ask AI**.
  - **Gallery Photo Picker (works on all devices, zero storage permissions)**: Pick any saved photo/screenshot via **Highlight Text in Photo (Gallery)** (or **Gallery** inside the crop overlay), highlight the region you want, and extract text or ask Gemini about it.
- **Zero-App-Switch Volume Down Overlay Keyboard**: Long-press Volume Down (~0.4s, or choose Double-press / Single-press / Off in Settings) to pop up or hide **StarchyCheat** directly over *any* screen via `TYPE_ACCESSIBILITY_OVERLAY` — without opening the StarchyCheat app or leaving your current screen. The underlying app stays live and scrollable above the keyboard, typing lands in a compact live scratchpad bar (with 1-tap **Copy** & **Clear**), **Ask AI** and **📋 Clipboard History** work identically, and pressing Volume Down again (or tapping **✕** / **⌄**) dismisses it cleanly. Short taps still lower volume normally. Uses the privacy-safe `StarchyCheat Volume Trigger` Accessibility Service (`canRetrieveWindowContent="false"`, only listens to Volume Down and captures the screen when you explicitly tap **📷**).
- **One-Hand Mode (Left-Handed by default)**: Tap **1H** on the toolbar or use the side rail (**⤢** expand to full width, **← / →** flip left/right), with **"Made By Starchy"** on the spacebar.
- **Reworked Clipboard History + Expanded Long-Text Viewer (`📋`)**:
  - Saves copied text locally while StarchyCheat is active (automatically skipping Android sensitive/password clips).
  - Tap **Read** (or any clip card) to expand a tall scrollable reader showing character/word counts and the full text without cramped 2-line previews, then tap **Paste** (or **Copy** in overlay mode), **AI**, **Pin**, or **Delete**.
- **Read Text From the App (`📋 Use text`)**: Pull selected text or text from the current text box (or your overlay scratchpad / latest clip in overlay mode) into your AI prompt (automatically hidden on password fields).
- **Live Streaming & Cancel**: Streams tokens in real time with a **Stop** button to cancel mid-response.
- **One-Tap Output Actions**: **Insert** at cursor, **Replace** existing text/selection, **Copy** to clipboard, or start a **New** thread.
- **Follow-up Context**: Optionally remembers the previous `interaction.id` so follow-up questions keep context until you tap **New**.
- **Model Selector**: Choose between `gemini-3.5-flash-lite` (fastest), `gemini-4-hydrogen`, `gemini-4-argon`, or any custom Gemini model ID.
- **Minimal Permissions**: Only declares `<uses-permission android:name="android.permission.INTERNET" />` for Gemini API calls (no `SYSTEM_ALERT_WINDOW`, no `VIBRATE`, no storage permissions). Enabling the optional **StarchyCheat Volume Trigger** Accessibility Service in Android Settings lets you pop up the floating overlay keyboard anywhere with Volume Down and use 1-tap screen scan (on Android 13+, install via USB `adb` or tap **App Info → ⋮ / bottom switch → Allow restricted settings** once before turning on Accessibility).

---

## Install on Your Android Phone

### Option A: Copy APK directly to your phone
1. Copy `app/build/outputs/apk/debug/app-debug.apk` to your phone (USB file transfer, Google Drive, Telegram Saved Messages, etc.).
2. Open the `.apk` file on your phone and allow **"Install from this source"** if prompted.

### Option B: Install over USB with `adb`
Enable **USB Debugging** in Developer Options on your phone, connect via USB, and run:
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r "app\build\outputs\apk\debug\app-debug.apk"
```

---

## First-Time Setup

1. Get a free Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey).
2. Open the **StarchyCheat** app on your phone.
3. Paste your API key, pick a model (default: **Gemini 3.5 Flash-Lite**), tap **Save Settings**, and tap **Test API Key** to verify the connection.
4. Tap **1. Enable StarchyCheat** to toggle it on in Android's Keyboard settings.
5. Tap **2. Switch Keyboard** (or use the 🌐 button on your keyboard) and select **StarchyCheat Keyboard**.
6. Tap the **Try It Right Now** box at the bottom of the app and press **Ask AI**!

---

## Build From Source

Requires JDK 17, Android SDK (Platform 34, Build-Tools 34.0.0), and Gradle 8.5:

```powershell
$env:JAVA_HOME = "C:\Users\Pongo\.jdks\jdk-17.0.21.1+2"
$env:ANDROID_HOME = "C:\Users\Pongo\AppData\Local\Android\Sdk"
& "$env:USERPROFILE\.gradle\wrapper\dists\gradle-8.5-bin\5t9huq95ubn472n8rpzujfbqh\gradle-8.5\bin\gradle.bat" assembleDebug
```

Output APK:
`app\build\outputs\apk\debug\app-debug.apk`
"# StarchyKeyboard" 
