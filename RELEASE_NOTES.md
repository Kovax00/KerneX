# KerneX v1.4.0 — Real Debian 12 & Kali Rolling Linux for Android

Boot a genuine, full-featured **Debian 12 (Bookworm)** or **Kali GNU/Linux Rolling** environment directly on Android — **Zero Root required** (with optional Native Chroot on rooted devices), offline-ready on first launch, and equipped with a **1-click AI Coding Agents Hub**.

Both APKs use independent package IDs (`com.debterm.app` and `com.kaliterm.app`) and can be installed **side-by-side** on the same device.

---

## Highlights in v1.4.0
- **Instant Offline-Ready Linux**: Complete `arm64-v8a` & `x86_64` RootFS bundled directly inside each universal APK.
- **Built-in AI Coding Agents Hub (`✨ AI`)**: 1-tap setup for Gemini CLI, Claude Code, ChatGPT/Codex, OpenCode, Qwen Code, Aider, ShellGPT, LLM CLI, and `code-server` (VS Code) + local API Keys vault.
- **Zero Root PRoot + Optional Native Chroot**: Android-patched PRoot with static `talloc` compiled with NDK r28 for Android 10–15 SELinux compatibility, plus native Chroot support for Magisk / KernelSU.
- **Next-Gen Mobile Terminal UX**:
  - Split-Pane Dual Terminal (`◫`) & integrated `localhost` Web Preview (`🌐`).
  - Dynamic live text reflow on pinch-to-zoom (`A−` / `A+`).
  - Precision 1:1 touch selection handles with auto-scroll & floating action bar.
  - Persistent Foreground Service with `WakeLock` + `WifiLock` and OEM battery survival guides.
  - Visual Package Manager with 1-tap Dev & Kali security stacks, file explorer + code editor, `.tar.gz` RootFS backups, and Android ↔ Linux IPC bridge.

---

## Downloads & SHA-256 Verification

| File | Edition | Arch | Size | SHA-256 |
| :--- | :--- | :---: | :---: | :--- |
| `KerneX-Debian-v1.4.0-universal.apk` | Debian 12 (Bookworm) | `arm64-v8a` + `x86_64` | 175.4 MB | `1A21E2B2E8BCF4DF775BB3E0D53FBEA12E3312AC24CD70B5A2DB3B07273B69E5` |
| `KerneX-Kali-v1.4.0-universal.apk` | Kali GNU/Linux Rolling | `arm64-v8a` + `x86_64` | 210.0 MB | `9263A645508BCC6B538306386CF5CBBE62CEE2D5D52F49C7551201F804A90DB0` |

Verify locally with:
```bash
sha256sum -c checksums-v1.4.0.txt
```

---

## Installation
1. Download `KerneX-Debian-v1.4.0-universal.apk` and/or `KerneX-Kali-v1.4.0-universal.apk` below.
2. Enable **"Install unknown apps"** on your Android device (Android 7.0 / API 24+).
3. Install and launch — the Linux RootFS extracts automatically on first boot (~15–30 seconds).

---

Created by **[Kovax00](https://github.com/Kovax00)** — if you like the project, leave a **Star**!
