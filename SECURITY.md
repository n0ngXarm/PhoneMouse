# Security Policy

## Security Architecture & Privacy Guarantees

PhoneMouse (BT Touchpad) is designed with a **local-first, zero-telemetry architecture**:

- **100% Offline & Local:** No cloud servers, no analytics, no tracking, no advertisements, and no third-party SDKs.
- **Zero External Dependencies:**
  - The Android app is compiled purely against the official Android SDK (`android-35`) with zero third-party libraries.
  - The Windows companion is compiled with pure Go standard library (`CGO_ENABLED=0`) calling native Win32 APIs.
- **Standard Protocols Only:**
  - Bluetooth mode uses the official **Bluetooth HID 1.11** standard (`BluetoothHidDevice` API on Android 9+).
  - Optional LAN/USB modes communicate strictly on your local network or USB loopback (`127.0.0.1`).
- **Verifiable Integrity:** All pre-built binaries include cryptographic SHA-256 hashes in [SHA256SUMS.txt](SHA256SUMS.txt) and can be rebuilt reproducibly from source via GitHub Actions ([.github/workflows/build.yml](.github/workflows/build.yml)).

## Reporting a Vulnerability

If you discover a security vulnerability, please **do not** open a public issue with exploit details. Instead, report it privately via GitHub Security Advisories on this repository so it can be reviewed and patched responsibly.

## Authorized Use Notice

Please review [DISCLAIMER.md](DISCLAIMER.md). This software must only be used on devices you own or have explicit permission to control.
