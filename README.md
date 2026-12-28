# PhoneMouse (BT Touchpad)

Turn your Android phone into a **native wireless Bluetooth HID Touchpad, Air Mouse, Thai/English Live Keyboard, Media Remote, and optional 720p60 H.264 Mini-Screen Viewer** — with zero software required on the target computer when using Bluetooth!

Also includes **offline USB & LAN fallback** companions for Windows (standalone `.exe` with GUI, no Python needed) and Linux (Wayland PipeWire + H.264).

---

## Features

- **Bluetooth HID Combo (Zero host software required — works on Windows, macOS, Linux, iPadOS, Smart TV):**
  - **Touchpad:** 1-finger move (acceleration + tap deadzone), 1-finger tap (Left click), double-tap & drag, 2-finger tap (Right click), 2-finger 4-way scroll, 3-finger tap (Middle click)
  - **Air Mouse:** Hardware Gyroscope mode with rotation-aware landscape axes & invert X/Y settings
  - **Live Realtime Keyboard:** Supports **English (US QWERTY)** + **Thai (Kedmanee)** including layout-aware punctuation, instant Backspace/Enter sync, one-tap **Clipboard Paste**, **Smart URL (`Ctrl+L` + type + `Enter`)**, **`EN/TH`** switcher, and collapsible 2-row shortcuts
  - **Media & Brightness Remote:** Prev, Play/Pause, Next, Vol-/+, Mute, Brightness-/+
  - **OLED Landscape Minimal UI** with custom adaptive vector icon and auto-reconnect
- **Optional 720p60 Hardware H.264 Screen Preview (`📺`):**
  - GPU-encoded H.264 (`vah264enc` / `openh264enc`) decoded natively on Android via `MediaCodec` (`KEY_LOW_LATENCY`)
  - Supports **Edge-to-Edge True Fullscreen** mode, LAN UDP Auto-Discovery, USB (`adb reverse`), and Tailscale (`100.x.y.z`)
- **Offline USB & LAN Input Fallback (No Bluetooth & No Internet required):**
  - **Windows Companion:** [BT-Touchpad-Windows.exe](BT-Touchpad-Windows.exe) — standalone 2.6 MB native Win32 GUI with embedded icon, 1-click self-installer & Desktop shortcut, Auto-Start, Firewall helper, and Win32 `SendInput`
  - **Linux Companion:** [pc-screen-server.py](pc-screen-server.py) — Wayland PipeWire H.264 streamer + `/dev/uinput` input server + automatic `adb reverse`

---

## Quick Start

### 1. Bluetooth Mode (No software on PC!)
1. Install [bt-touchpad.apk](bt-touchpad.apk) on your Android 9+ phone.
2. Open **BT Touchpad** → tap the top-left **Status Pill** → **`➕ Pair New Bluetooth Device`**.
3. Pair from your computer's Bluetooth Settings — works immediately as a real mouse & keyboard!

### 2. Windows Companion (Optional — for PCs without Bluetooth)
- Copy [BT-Touchpad-Windows.exe](BT-Touchpad-Windows.exe) to any Windows 10/11 PC and double-click it (no Python required).
- Tap **Install to PC & Shortcut** if you want a permanent Desktop/Start Menu shortcut.
- On your phone, tap the **Status Pill** → **`⚡ Connect via USB / Offline LAN`**.

### 3. Linux Wayland Companion (Optional — 720p60 H.264 Screen + USB/LAN Input)
```bash
python3 pc-screen-server.py
```

---

## Building from Source

- **Android APK (zero Gradle dependencies, Android SDK 35 + Java 17+):**
  ```bash
  bash build.sh
  ```
- **Windows EXE (cross-compiled from Linux with Go 1.23+, zero CGO):**
  ```bash
  cd windows
  python3 gen_icon.py
  CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -ldflags="-s -w -H=windowsgui" -o ../BT-Touchpad-Windows.exe .
  ```

---

## Legal Disclaimer & License

- Released under the **[MIT License](LICENSE)**.
- **IMPORTANT:** Please read **[DISCLAIMER.md](DISCLAIMER.md)** before using this software. This project is strictly intended for authorized personal use on your own devices. Unauthorized access, HID injection, or malicious use is strictly prohibited; the author accepts no liability for any misuse.
