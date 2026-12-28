<div align="center">

<img src="assets/icon.png" alt="PhoneMouse Icon" width="128" height="128" />

# PhoneMouse (BT Touchpad)

**เปลี่ยนมือถือ Android ให้เป็นเมาส์ ทัชแพด Air Mouse คีย์บอร์ดไทย/อังกฤษ รีโมตมีเดีย และหน้าจอเสริม 720p60**
*Turn your Android phone into a native Bluetooth HID Touchpad, Air Mouse, Thai/English Live Keyboard, Media Remote & optional 720p60 H.264 Screen Viewer.*

<p>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg?style=for-the-badge" alt="MIT License" /></a>
  <a href=".github/workflows/build.yml"><img src="https://img.shields.io/github/actions/workflow/status/n0ngXarm/PhoneMouse/build.yml?style=for-the-badge&label=CI%20Build" alt="CI Build" /></a>
  <img src="https://img.shields.io/badge/Standard-Bluetooth%20HID%201.11-0082FC?style=for-the-badge&logo=bluetooth&logoColor=white" alt="Bluetooth HID 1.11" />
  <img src="https://img.shields.io/badge/Privacy-100%25%20Offline%20%7C%20Zero%20Telemetry-10B981?style=for-the-badge" alt="Zero Telemetry" />
</p>

<p>
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 9+" />
  <img src="https://img.shields.io/badge/Windows-10%20%2F%2011-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Windows 10/11" />
  <img src="https://img.shields.io/badge/Linux-Wayland%20%2F%20Fedora-51A2DA?style=flat-square&logo=fedora&logoColor=white" alt="Linux Wayland" />
  <img src="https://img.shields.io/badge/Codec-H.264%20Hardware%2060fps-7C3AED?style=flat-square" alt="H.264 60fps" />
</p>

---

## ดาวน์โหลด (Direct Download)

คลิกปุ่มด้านล่างเพื่อดาวน์โหลดไฟล์พร้อมใช้งานได้ทันที:

<p>
  <a href="https://github.com/n0ngXarm/PhoneMouse/raw/main/bt-touchpad.apk">
    <img src="https://img.shields.io/badge/DOWNLOAD%20ANDROID%20APK-bt--touchpad.apk%20(25%20KB)-22C55E?style=for-the-badge&logo=android&logoColor=white" alt="Download Android APK" height="44" />
  </a>
  &nbsp;
  <a href="https://github.com/n0ngXarm/PhoneMouse/raw/main/BT-Touchpad-Windows.exe">
    <img src="https://img.shields.io/badge/DOWNLOAD%20WINDOWS-BT--Touchpad--Windows.exe%20(2.6%20MB)-2563EB?style=for-the-badge&logo=windows&logoColor=white" alt="Download Windows EXE" height="44" />
  </a>
  &nbsp;
  <a href="https://github.com/n0ngXarm/PhoneMouse/raw/main/pc-screen-server.py">
    <img src="https://img.shields.io/badge/DOWNLOAD%20LINUX%20SERVER-pc--screen--server.py-7C3AED?style=for-the-badge&logo=linux&logoColor=white" alt="Download Linux Server" height="44" />
  </a>
</p>

> **หมายเหตุ:** ถ้าคอมพิวเตอร์ของคุณมี **Bluetooth** อยู่แล้ว — โหลดแค่ **`bt-touchpad.apk`** ลงมือถือตัวเดียวจบ! **ไม่ต้องติดตั้งโปรแกรมใดๆ บนคอมพิวเตอร์เลย**

</div>

---

## ฟีเจอร์เด่น (Features)

| โหมด | รายละเอียด |
|---|---|
| **Bluetooth HID (หลัก)** | ฝั่งคอมไม่ต้องลงอะไรเลย ใช้ได้กับ Windows, macOS, Linux, iPadOS, Smart TV |
| **Touchpad Gestures** | 1 นิ้วเลื่อน/แตะคลิกซ้าย • แตะ 2 ครั้งลาก • 2 นิ้วแตะคลิกขวา/ลาก Scroll 4 ทิศ • 3 นิ้วคลิกกลาง |
| **Air Mouse (Gyroscope)** | เอียงมือถือคุมเคอร์เซอร์แบบรีโมต รองรับการปรับแกนอัตโนมัติในแนวนอน + Invert X/Y |
| **Live Keyboard (ไทย/อังกฤษ)** | พิมพ์สดขึ้นคอมทันทีทีละตัว รองรับ **US QWERTY + ไทยเกษมณี** พร้อมปุ่ม `📋 Paste`, `URL`, `EN/TH`, และคีย์ลัด 2 แถว |
| **Media & Brightness** | ควบคุม Play/Pause, Prev/Next, เพิ่ม/ลดเสียง, Mute, เพิ่ม/ลดความสว่าง |
| **Mini Screen 720p60 (`📺`)** | สตรีมหน้าจอคอมด้วย Hardware H.264 60fps ถอดรหัสผ่าน `MediaCodec` รองรับเต็มจอ Edge-to-Edge, LAN Auto-Discovery, USB และ Tailscale |
| **Offline USB / LAN Fallback** | คุมเครื่องที่ **ไม่มี Bluetooth และไม่มีอินเทอร์เน็ต** ได้ผ่านสาย USB หรือ Wi-Fi/LAN ด้วยโปรแกรม Windows `.exe` / Linux `.py` |

---

## วิธีใช้งานแบบเร็ว (Quick Start)

### 1. โหมด Bluetooth (แนะนำ — คอมไม่ต้องลงโปรแกรม)
1. โหลดและติดตั้ง **`bt-touchpad.apk`** บนมือถือ Android 9 ขึ้นไป
2. เปิดแอป **BT Touchpad** → แตะ **แถบสถานะมุมซ้ายบน** → เลือก **`➕ Pair New Bluetooth Device (120s)`**
3. ไปที่ตั้งค่า Bluetooth บนคอมพิวเตอร์ → กดจับคู่ (**Pair**) กับมือถือของคุณ → ใช้งานได้ทันที!

### 2. โหมดเสริมสำหรับ Windows (กรณีคอมไม่มี Bluetooth)
1. ดาวน์โหลด **`BT-Touchpad-Windows.exe`** (ไม่ต้องลง Python) แล้วดับเบิลคลิกเปิดได้เลย
2. กด **`Install to PC & Shortcut`** หากต้องการติดตั้งถาวรพร้อมไอคอนบน Desktop / Start Menu
3. บนมือถือ แตะแถบสถานะมุมซ้ายบน → เลือก **`⚡ Connect via USB / Offline LAN`**

### 3. โหมดเสริมสำหรับ Linux Wayland (ภาพ 720p60 + USB/LAN Input)
```bash
python3 pc-screen-server.py
```

---

## มาตรฐานและการตรวจสอบความถูกต้อง (Standards & Verification)

- **มาตรฐานโปรโตคอลสากล:**
  - **Bluetooth HID 1.11** (Composite Mouse + Keyboard + Consumer Control)
  - **ITU-T H.264 / AVC** Hardware Video Encoding/Decoding (`vah264enc` + Android `MediaCodec`)
  - **XDG Desktop Portal & PipeWire** (Linux Wayland Native ScreenCast)
  - **OSI-Approved MIT License** + **GitHub Actions CI Verification** + **Zero Telemetry Policy** ([SECURITY.md](SECURITY.md))
- **ตรวจสอบความถูกต้องของไฟล์ด้วย SHA-256 ([SHA256SUMS.txt](SHA256SUMS.txt)):**

| ไฟล์ | SHA-256 Checksum |
|---|---|
| `bt-touchpad.apk` | `4ecd02e410c2e90dae2e77e94b550f91cce344ac7453fedc286e7e9c1d050360` |
| `BT-Touchpad-Windows.exe` | `8a6279e5ce639da163a1c0c6b8b2de3e8505ec5ba80aaa092e0a0aaac4457b2e` |
| `pc-screen-server.py` | `41994594a07b1b987edc6c656273ff2cc62b2263af1d7b8b445934ede0ee489a` |

> [!NOTE]
> ไฟล์ `BT-Touchpad-Windows.exe` และ `bt-touchpad.apk` เป็นไฟล์โอเพนซอร์สที่คอมไพล์แบบ self-signed (ไม่ได้ซื้อใบรับรอง Code Signing เชิงพาณิชย์) หาก Windows SmartScreen หรือ Android แจ้งเตือนจากแหล่งที่ไม่รู้จัก สามารถตรวจสอบค่า **SHA-256** หรือคอมไพล์ใหม่เองจากซอร์สโค้ดได้ 100%

---

## วิธี Build จากซอร์สโค้ดเอง

- **Android APK (Android SDK 35 + Java 17+, ไม่ใช้ Gradle):**
  ```bash
  bash build.sh
  ```
- **Windows EXE (Go 1.23+, zero CGO):**
  ```bash
  cd windows
  python3 gen_icon.py
  CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -ldflags="-s -w -H=windowsgui" -o ../BT-Touchpad-Windows.exe .
  ```

---

> [!WARNING]
> **ข้อจำกัดความรับผิดทางกฎหมาย (Legal Disclaimer):** ซอฟต์แวร์นี้เผยแพร่ภายใต้ **[MIT License](LICENSE)** เพื่อการใช้งานส่วนตัวที่ถูกต้องตามกฎหมายบนอุปกรณ์ของตนเองหรือที่ได้รับอนุญาตเท่านั้น ห้ามนำไปใช้ในทางมิชอบหรือผิดกฎหมาย (รวมถึง พ.ร.บ. คอมพิวเตอร์ฯ) ผู้พัฒนาไม่รับผิดชอบต่อความเสียหายหรือผลทางกฎหมายใดๆ จากการใช้งานผิดวัตถุประสงค์ อ่านรายละเอียดเพิ่มเติมใน **[DISCLAIMER.md](DISCLAIMER.md)**
