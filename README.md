# FloatControl

A lightweight, native Java Android floating automation controller built for **Roblox gamers** (Mode 1: Avatar Move + Jump loop) and **software developers** who want a subtle moving-cursor / keep-awake helper (Mode 2: Screen Keep-Awake + Micro-Movement).

> **Target SDK:** Android API 26–35 (Android 8.0 to Android 15) · **Language:** Java · **Release APK:** ~49 KB (R8 + resource shrinking, zero third-party dependencies, no `INTERNET` permission).

---

## Use Cases

### 1. Mode 1 — Gamer Avatar Controller (Roblox / Mobile Games)
Designed for keeping an avatar active with simple, visible, user-placed touch targets:
- Place two draggable target markers (`MOVE` and `JUMP`) directly over your game's controls and tap **Save**.
- Every **60 seconds**:
  1. Dispatches a **MOVE** swipe from `(x1, y1)` to `(x1, max(0, y1 - 150))` over **500 ms**.
  2. Waits **150 ms**.
  3. Dispatches a **JUMP** tap at `(x2, y2)` over **50 ms**.
- **Auto-Stop Safety:** Monitors `TYPE_WINDOW_STATE_CHANGED` and immediately halts if the foreground app changes away from your configured game package (or auto-detected game), if the Accessibility Service disconnects, or if Emergency Stop / Stop is pressed.

### 2. Mode 2 — Screen Keep-Awake / Micro-Movement (Developers)
Designed for developers testing or keeping a screen awake during builds, dashboards, or active sessions:
- Applies `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON` on the visible floating controller window.
- Dispatches a best-effort **10 ms** micro-tap at `(5, 5)` every **30 seconds** with zero overlapping gestures.
- **Honest Platform Limitations:** `FLAG_KEEP_SCREEN_ON` prevents screen timeout only while the overlay window is visible and active; it does not disable Android Doze or guarantee unrestricted background execution. A 10 ms micro-tap at `(5, 5)` may be ignored by some OEMs or foreground apps.

---

## Key Features

- **Compact Draggable Floating Pill (`WindowManager`):**
  - Uses `TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE` so it never steals keyboard focus or blocks unrelated touches on the underlying app.
  - Displays live two-column **`RUNNING` (`HH:MM:SS`)** session timer (using `SystemClock.elapsedRealtime()`) and **`NEXT ACTION`** countdown (`42s`, `EXECUTING`, or `STOPPED`) derived directly from the active scheduler deadline.
  - Includes **Start/Stop**, **Targets/Save**, **E-STOP**, and **Close** controls.
- **Emergency Stop (No PIN Required):**
  - Accessible at all times from the floating pill (`E-STOP`), `MainActivity` (`EMERGENCY STOP AUTOMATION`), and the persistent foreground notification (`Emergency Stop`).
  - Idempotently cancels all pending `Handler` callbacks, stops `GamerController` and `KeepAwakeController`, clears active session state, cancels countdown timers, and updates UI immediately.
- **Security & Privacy Dashboard (`MainActivity`):**
  - Live status checks for **Accessibility Service**, **Overlay Permission**, **Local Storage** (`MODE_PRIVATE`), **Network Access** (verifies no `INTERNET` permission is declared), and **Automation Status** (`Active`/`Inactive`, mode, live session duration).
  - Zero analytics, telemetry, ads, or network tracking.
- **Optional PIN Protection:**
  - 4–8 digit numeric PIN with setup confirmation, configurable inactivity lock timeout (`Immediate`, `30s`, `1m`, `5m`, `15m`), and increasing failed-attempt lockout delays (`5s`, `15s`, `30s`, `60s`).
  - Never stores plaintext PINs: uses a 16-byte `SecureRandom` salt + `PBKDF2WithHmacSHA256` (100,000 iterations) wrapped with an Android Keystore AES-256-GCM key (`FloatControlPinKey`), verified in constant time.
  - **PIN Recovery (No Backdoors):** To reset a forgotten PIN, clear app data via **Android Settings > Apps > FloatControl > Storage & cache > Clear storage** (or uninstall/reinstall) and reconfigure.

---

## Project Structure

```text
app/src/main/
├── AndroidManifest.xml
├── java/com/floatcontrol/
│   ├── MainActivity.java
│   ├── automation/
│   │   ├── AutomationTimer.java
│   │   ├── GamerController.java
│   │   └── KeepAwakeController.java
│   ├── overlay/
│   │   ├── FloatingController.java
│   │   ├── OverlayWindowManager.java
│   │   └── TargetMarker.java
│   ├── security/
│   │   └── PinManager.java
│   ├── service/
│   │   ├── GameAccessibilityService.java
│   │   └── OverlayService.java
│   ├── storage/
│   │   └── PreferenceManager.java
│   └── utils/
│       ├── DeviceUtils.java
│       └── PermissionHelper.java
└── res/
    ├── drawable/
    ├── layout/
    ├── values/
    └── xml/accessibility_service_config.xml
```

---

## Build, Test & Install

Requirements: JDK 17 and Android SDK (Platform 35 / Build Tools 35).

```bash
# Run JVM unit tests and build Debug + Release APKs
./gradlew clean test assembleDebug assembleRelease lintDebug

# Install Debug APK on a connected Android device/emulator (API 26–35)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> Release APK (`app/build/outputs/apk/release/app-release-unsigned.apk`) is minified with R8 and resource shrinking enabled; sign it with `apksigner` using your release keystore before installing.

---

## Permissions Explained

- `SYSTEM_ALERT_WINDOW`: Render the floating pill and draggable `MOVE`/`JUMP` markers over apps.
- `BIND_ACCESSIBILITY_SERVICE` (user-enabled in Android Accessibility Settings): Dispatch user-configured touch gestures and monitor `TYPE_WINDOW_STATE_CHANGED` to auto-stop when leaving the target app.
- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`: Keep the user-launched floating overlay service alive with a persistent notification and Emergency Stop action.
- `POST_NOTIFICATIONS`: Display the persistent overlay notification on Android 13+ (API 33+).
- **No `INTERNET` permission** is declared.
