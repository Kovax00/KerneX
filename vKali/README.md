# KerneX Kali (`com.kaliterm.app`)

Terminal **Kali GNU/Linux Rolling** completo y autónomo para Android (`arm64-v8a` y `x86_64`), con rootfs oficial de Kali Rolling incluido en la APK y listo para usar sin root (PRoot) o con **Chroot Nativo** opcional en dispositivos con `su` (Magisk / KernelSU).

> Se instala de forma independiente junto a `KerneX Debian` (`com.kaliterm.app` vs `com.debterm.app`).

## Características principales
- **Kali GNU/Linux Rolling real** (`http.kali.org/kali`, `kali-archive-keyring`, `dpkg`, `bash`, `nmap`, `dig`, `whois`, `netcat`, `openssh-client`, `curl`, `htop`, `jq`, `vim`, `nano`, `iproute2`).
- **Kali Tools & Package Manager visual**: stacks de 1 toque (`Kali Top 10`, `Web Recon`, `Net & Sniff`, `Passwords`, `Forensics`, `Python 3`, `C/C++ GCC`, `Pro CLI`) + buscador de paquetes instalados.
- **Hub de Agentes de IA (`✨ AI`)**: instalación en 1 clic de Gemini CLI, Claude Code, ChatGPT/Codex, OpenCode, Qwen Code, Aider, ShellGPT, LLM CLI, VS Code (`code-server`) y bóveda local de API Keys.
- **Selección libre de texto con tiradores táctiles**: pulsación larga + arrastre continuo o tiradores de Inicio/Fin con precisión 1:1, auto-scroll y barra `Copiar | Línea | Todo | Pegar | URL | ✕` con auto-posicionamiento sin solapamiento.
- **Reflujo dinámico en vivo al hacer zoom** (`A−` / `A+` / pinch-to-zoom).
- **Ejecución real en segundo plano**: Foreground Service persistente, `WakeLock` + `WifiLock` automáticos y guía multi-fabricante (Huawei/Honor, Xiaomi/POCO, Samsung, OPPO/Realme/OnePlus, Vivo, Motorola, Asus, Android estándar).
- **Split-Pane dual (`◫`)**, **Web Preview `localhost` integrado (`🌐`)**, **explorador/editor de archivos**, **panel de sistema + backups `.tar.gz`** y **puente IPC Android ↔ Kali** (`kaliterm-clip-get/set`, `kaliterm-open`, `kaliterm-toast`, `kaliterm-info`).

## Compilación
```powershell
.\gradlew.bat testDebugUnitTest assembleRelease
```
