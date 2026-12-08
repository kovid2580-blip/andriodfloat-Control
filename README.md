# FloatControl

**FloatControl** is a lightweight gaming utility and input diagnostics product for **Android smartphones (API 26–35)** and **Windows desktops/laptops (Java 17+)**.

> *"FloatControl is a lightweight gaming utility for input diagnostics, movement testing, responsiveness analysis, performance monitoring, and configurable input automation in permitted environments."*

Both the Android APK and Windows desktop application are native builds of the same FloatControl product powered by a single pure-Java `:shared` core inside one unified repository.

---

## Unified Repository Architecture

```text
FloatControl/
├── shared/                      # Pure Java 17 core (zero Android/AWT dependencies)
│   ├── configuration/           # FloatControlConfig (modes, defaults, branding)
│   ├── diagnostics/             # InputDiagnosticsTracker, FramePerformanceTracker, ReportFormatter
│   ├── movement/                # MovementBounds (multi-monitor aware), RandomBounceEngine
│   ├── security/                # PinCryptoPolicy (PBKDF2WithHmacSHA256, constant-time compare, lockout)
│   ├── timers/                  # TimeSource, AutomationTimerCalculator (HH:MM:SS + deadline countdown)
│   └── validation/              # InputValidator (coordinates, speed, randomness, margin, PIN format)
│
├── app/                         # Native Android application (Java, API 26–35, R8 + resource shrinking)
│   ├── automation/              # GamerController, KeepAwakeController, RandomBounceController, AutomationTimer
│   ├── overlay/                 # FloatingController, TargetMarker, OverlayWindowManager
│   ├── security/                # PinManager (Android Keystore AES-256-GCM + SharedPreferences)
│   ├── service/                 # OverlayService (foreground specialUse), GameAccessibilityService
│   ├── storage/                 # PreferenceManager (MODE_PRIVATE)
│   └── utils/                   # PermissionHelper, DeviceUtils
│
└── desktop/                     # Native Windows desktop application (Java 17 Swing + Robot + DPAPI)
    ├── automation/              # DesktopAutomationService (Robot cursor movement + Keep-Awake)
    ├── diagnostics/             # DesktopDiagnosticsService (Mouse pad, OS-to-Swing delay, UI FPS)
    ├── security/                # DesktopConfigStore, WindowsPinManager (Windows DPAPI CurrentUser)
    ├── ui/                      # MainDashboardFrame, DesktopFloatingController, DesktopTrayManager, AppIcon
    └── windows/                 # MouseAdapter, WindowsDisplayMonitor, WindowsDpapiProtector, WindowsPlatformInfo
```

---

## Feature Comparison

| Feature | Android (`:app`) | Windows (`:desktop`) |
| --- | --- | --- |
| **Random Bounce Mode** | Short controlled `AccessibilityService` swipe strokes (`220 ms` + `40 ms` pause) | Smooth `java.awt.Robot` cursor movement across single or multi-monitor virtual desktop |
| **Gamer Avatar Mode** | 60s `MOVE` swipe (`-150 px Y`) + `150 ms` + `JUMP` tap with draggable targets | N/A (Android touch-target workflow) |
| **Keep-Awake / Micro-Cursor** | `FLAG_KEEP_SCREEN_ON` + best-effort `(5, 5)` `10 ms` tap every 30s | 1-px cursor micro-nudge every 30s |
| **Floating Controller** | `TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE` draggable pill | Always-on-top undecorated `JFrame` (`setFocusableWindowState(false)`) |
| **Session Timer** | Monotonic `SystemClock.elapsedRealtime()` (`HH:MM:SS`) | Monotonic `System.nanoTime()` (`HH:MM:SS`) |
| **Next Action Countdown** | Derived from scheduled deadline (`<N>s`, `EXECUTING`, `STOPPED`) | Derived from scheduled deadline (`<N>s`, `EXECUTING`, `STOPPED`) |
| **Input & Frame Diagnostics** | Touch test pad + OS-to-app dispatch delay + `Choreographer` UI FPS + local report | Mouse test pad + OS-to-Swing dispatch delay + Swing UI FPS/history + local report |
| **PIN Protection** | 4–8 digit PIN, random salt + PBKDF2 + Android Keystore AES-256-GCM | 4–8 digit PIN, random salt + PBKDF2 + Windows DPAPI (`CurrentUser`) |
| **Emergency Stop (No PIN)** | `MainActivity`, Floating Pill (`E-STOP`), Persistent Notification action | Dashboard header, Floating Pill (`E-STOP`), System Tray, In-window shortcut (`Ctrl+Shift+S` / `F12` / `Esc`) |
| **Low-Distraction Mode** | Quiet notification channel, suppressed non-essential toasts, idle polling suspended | Compact quiet UI, 33 ms bounce cadence, suspends idle diagnostics & timers when stopped |

---

## Security & Privacy Model

- **Zero Network Access:** Android declares **no `INTERNET` permission**; Windows opens **no network sockets**. Zero telemetry, ads, analytics, or automatic uploads.
- **No Plaintext PINs:** Both platforms use `PinCryptoPolicy` (`16-byte` `SecureRandom` salt + `PBKDF2WithHmacSHA256` at `100,000` iterations + constant-time byte comparison + increasing failed-attempt lockout `0s, 0s, 5s, 15s, 30s, 60s`).
  - Android wraps the derived hash with an **Android Keystore AES-256-GCM** key (`FloatControlPinKey`) in `MODE_PRIVATE` preferences.
  - Windows wraps the derived hash with **Windows DPAPI (`CurrentUser` scope)** in `%LOCALAPPDATA%\FloatControl\security.properties`.
  - *(Note: Android Keystore and Windows DPAPI are platform-specific facilities and are not interchangeable.)*
- **Zero-Backdoor PIN Recovery:**
  - **Android:** **Settings > Apps > FloatControl > Storage & cache > Clear storage** (or uninstall/reinstall), then reconfigure.
  - **Windows:** Close FloatControl, delete `%LOCALAPPDATA%\FloatControl\security.properties`, then restart and configure a new PIN.
- **Emergency Stop Never Requires PIN:** Always active and idempotent across all entry points.

---

## Low-Distraction Mode & Company-Managed Device Compatibility

- **Manual Launch by Default:** Automation never auto-starts at launch and never restarts automatically after Stop or Emergency Stop.
- **Idle Resource Efficiency:** Timers and diagnostic frame monitors run only when active or explicitly enabled; stopping automation cancels all scheduled futures and `Handler` callbacks.
- **Managed-Device Friendly:**
  - Runs as a standard non-administrator user.
  - Installs/runs from user-writable space (`%LOCALAPPDATA%` / portable app-image) without kernel drivers, system file edits, Windows Defender/EDR tampering, process injection, or global `WH_KEYBOARD_LL` keyboard hooks.
  - Optional sign-in startup uses `HKCU\Software\Microsoft\Windows\CurrentVersion\Run` only if explicitly enabled by the user, and surfaces a clear policy warning if blocked by IT Group Policy.

---

## Build Commands

Requirements: **JDK 17** and **Android SDK (Platform 35 / Build Tools 35)**.

```powershell
# Run all unit tests (:shared, :app, :desktop), build Android Debug/Release APKs,
# run Android Lint, and package the Windows FloatControl.exe app-image:
.\gradlew.bat clean test assembleDebug assembleRelease lintDebug :desktop:packageWindowsApp

# Run Windows desktop app directly from Gradle:
.\gradlew.bat :desktop:run
```

---

## Installation & Uninstallation

### Android
- **Install Debug APK:** `adb install -r app\build\outputs\apk\debug\app-debug.apk`
- **Release APK:** Sign `app\build\outputs\apk\release\app-release-unsigned.apk` with `apksigner` using your keystore before installing.
- **Grant Permissions:** Open FloatControl → enable **Display Over Other Apps** and **FloatControl Gesture Service** in Android Accessibility Settings.
- **Uninstall:** Uninstall `FloatControl` from Android Settings or `adb uninstall com.floatcontrol`.

### Windows
- **Run Packaged App:** Launch `desktop\build\jpackage\FloatControl\FloatControl.exe` (self-contained portable app-image with bundled JRE runtime; no administrator privileges required).
- **Optional Installer:** If WiX Toolset 3.x is installed, `jpackage --type exe` can wrap the same `desktop/build/jpackage-input` JARs and `FloatControl.ico`.
- **Company Policy Note:** If AppLocker or Windows Defender Application Control blocks unsigned executables, contact your IT administrator for approval rather than attempting bypasses.
- **Uninstall:** Exit FloatControl from the System Tray (disable sign-in startup in Settings if enabled), delete the `FloatControl` application folder, and optionally remove `%LOCALAPPDATA%\FloatControl\`.

---

## Platform Limitations & Troubleshooting

- **Android Random Bounce & Cursor:** Android `AccessibilityService` does not provide a permanently visible/moving system mouse cursor API and cannot abort an already-submitted `dispatchGesture` stroke mid-flight. Random Bounce approximates continuous movement via short `220 ms` swipe segments; Emergency Stop immediately invalidates the session and cancels all pending/subsequent strokes.
- **Android Keep-Awake:** `FLAG_KEEP_SCREEN_ON` keeps the display awake only while the overlay window is visible/active; it does not disable Android Doze.
- **FPS Diagnostics Honesty:** FloatControl measures its **own UI render loop** (`Choreographer` on Android, Swing paint loop on Windows) and OS-to-app input dispatch delay. It does **not** hook DirectX/Vulkan/OpenGL or read private third-party game GPU FPS, and does not claim FPS boosting.
- **Windows Global Hotkeys:** Emergency Stop shortcuts (`Ctrl+Shift+S` / `F12` / `Escape`) operate when FloatControl windows are focused; when playing fullscreen/unfocused games, use the always-on-top **Floating Controller `E-STOP`** button or **System Tray > Emergency Stop**.
