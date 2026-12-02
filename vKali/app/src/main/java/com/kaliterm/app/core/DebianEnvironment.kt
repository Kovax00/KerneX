package com.kaliterm.app.core

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Environment
import java.io.File
import java.net.Inet4Address

data class DebianPackage(
    val name: String,
    val version: String,
    val installedSizeKb: Long,
    val summary: String,
    val section: String
)

data class LaunchSpec(
    val executable: String,
    val cwd: String,
    val args: Array<String>,
    val envVars: Array<String>
)

/**
 * Prepares the Kali Linux Kali Rolling runtime environment, syncs Android DNS, installs KerneX Kali CLI helpers,
 * generates virtual /proc bindings for Android SELinux compatibility, and constructs the PRoot launch spec.
 */
class DebianEnvironment(
    private val context: Context,
    private val installer: DebianInstaller,
    private val prefs: DebTermPreferences
) {
    val nativeLibDir: String get() = context.applicationInfo.nativeLibraryDir
    val prootBinary: File get() = File(nativeLibDir, "libproot.so")
    val prootLoader: File get() = File(nativeLibDir, "libproot_loader.so")
    val prootLoader32: File get() = File(nativeLibDir, "libproot_loader32.so")

    fun prepareRuntime() {
        installer.prootTmpDir.mkdirs()
        installer.procFakeDir.mkdirs()
        syncDnsConfig()
        ensureAptAndHostsConfig()
        installHelperScripts()
        writeVirtualProcFiles()
    }

    /**
     * Dynamically queries Android's active network DNS servers and writes /etc/resolv.conf
     * with reliable fallback resolvers (Cloudflare + Google + Quad9).
     */
    fun getActiveDnsServers(): List<String> {
        val servers = LinkedHashSet<String>()
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val linkProps = if (network != null) cm.getLinkProperties(network) else null
            linkProps?.dnsServers?.forEach { addr ->
                val host = addr.hostAddress
                if (!host.isNullOrBlank() && addr is Inet4Address) {
                    servers.add(host)
                }
            }
        } catch (_: Throwable) {}
        servers.add("1.1.1.1")
        servers.add("8.8.8.8")
        servers.add("9.9.9.9")
        return servers.toList()
    }

    fun syncDnsConfig() {
        val etcDir = File(installer.rootfsDir, "etc")
        if (!etcDir.exists()) return
        val resolv = File(etcDir, "resolv.conf")
        if (DebianInstaller.isSymlink(resolv)) resolv.delete()
        val content = buildString {
            appendLine("# Auto-synced by KerneX Kali from Android ConnectivityManager")
            for (dns in getActiveDnsServers()) {
                appendLine("nameserver $dns")
            }
        }
        try {
            resolv.writeText(content)
            NativePty.chmodPath(resolv.absolutePath, 0x1A4) // 0644
        } catch (_: Throwable) {}
    }

    private fun ensureAptAndHostsConfig() {
        val rootfs = installer.rootfsDir
        val hosts = File(rootfs, "etc/hosts")
        if (!hosts.exists() || hosts.length() == 0L) {
            hosts.writeText("127.0.0.1 localhost kali\n::1 localhost ip6-localhost ip6-loopback kali\n")
        }
        val aptConfDir = File(rootfs, "etc/apt/apt.conf.d").apply { mkdirs() }
        File(aptConfDir, "99kaliterm").writeText(
            "APT::Sandbox::User \"root\";\nAcquire::Languages \"none\";\n"
        )
        val dpkgConfDir = File(rootfs, "etc/dpkg/dpkg.cfg.d").apply { mkdirs() }
        File(dpkgConfDir, "99kaliterm").writeText("force-unsafe-io\n")
    }

    private fun installHelperScripts() {
        val binDir = File(installer.rootfsDir, "usr/local/bin").apply { mkdirs() }

        writeExecutable(
            File(binDir, "kaliterm-banner"),
            """#!/bin/bash
B=${'$'}'\033[1;34m'; C=${'$'}'\033[1;36m'; G=${'$'}'\033[1;32m'; Y=${'$'}'\033[1;33m'; D=${'$'}'\033[0;90m'; W=${'$'}'\033[1;37m'; N=${'$'}'\033[0m'
OS_NAME="Kali GNU/Linux Rolling"
[ -f /etc/os-release ] && OS_NAME=$(. /etc/os-release && echo "${'$'}PRETTY_NAME")
ARCH=$(uname -m)
KERN=$(uname -r | cut -d'-' -f1-2)
CORES=$(nproc 2>/dev/null || echo "?")
PKGS=$(dpkg-query -f '.\n' -W 2>/dev/null | wc -l)

printf "\n"
printf "%s┌────────────────────────────────────────────────────┐%s\n" "${'$'}B" "${'$'}N"
printf "%s│%s %s>_%s %sKerneX-Kali%s • %s%-33.33s%s %s│%s\n" "${'$'}B" "${'$'}N" "${'$'}C" "${'$'}N" "${'$'}W" "${'$'}N" "${'$'}C" "${'$'}OS_NAME" "${'$'}N" "${'$'}B" "${'$'}N"
printf "%s│%s %sCreator:%s %sKovax00 -> https://github.com/Kovax00%s     %s│%s\n" "${'$'}B" "${'$'}N" "${'$'}D" "${'$'}N" "${'$'}W" "${'$'}N" "${'$'}B" "${'$'}N"
printf "%s└────────────────────────────────────────────────────┘%s\n" "${'$'}B" "${'$'}N"
printf " %sKernel:%s %s (%s, %sc) • %s%s pkgs%s\n" "${'$'}D" "${'$'}N" "${'$'}KERN" "${'$'}ARCH" "${'$'}CORES" "${'$'}G" "${'$'}PKGS" "${'$'}N"
printf " %sTools:%s  %sneofetch%s • %sfastfetch%s • %snmap%s • %sgobuster%s • %sAI Hub%s\n\n" "${'$'}D" "${'$'}N" "${'$'}C" "${'$'}N" "${'$'}C" "${'$'}N" "${'$'}G" "${'$'}N" "${'$'}Y" "${'$'}N" "${'$'}B" "${'$'}N"
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-info"),
            """#!/bin/bash
B=${'$'}'\033[1;34m'; W=${'$'}'\033[1;37m'; C=${'$'}'\033[1;36m'; G=${'$'}'\033[1;32m'; D=${'$'}'\033[0;90m'; N=${'$'}'\033[0m'
OS_NAME=$(. /etc/os-release 2>/dev/null && echo "${'$'}PRETTY_NAME" || echo "Kali GNU/Linux Rolling")
KERNEL=$(uname -sr | cut -d'-' -f1-2)
ARCH=$(uname -m)
SHELL_VER="bash ${'$'}{BASH_VERSION%%(*}"
CORES=$(nproc 2>/dev/null || echo "?")
PKGS=$(dpkg-query -f '.\n' -W 2>/dev/null | wc -l)
MEM=$(awk '/MemTotal/{t=${'$'}2}/MemAvailable/{a=${'$'}2}END{if(t>0) printf "%.0f MiB / %.0f MiB", (t-a)/1024, t/1024; else print "N/A"}' /proc/meminfo 2>/dev/null)
UPTIME=$(uptime -p 2>/dev/null || echo "active")
DISK=$(df -h / 2>/dev/null | awk 'NR==2{print ${'$'}3 " / " ${'$'}2 " (" ${'$'}5 ")"}')
IP=$(ip -4 -o addr show scope global 2>/dev/null | awk '{print ${'$'}4}' | head -n1)
[ -z "${'$'}IP" ] && IP="127.0.0.1"
COLS=$(tput cols 2>/dev/null || echo 54)

printf "\n"
if [ "${'$'}COLS" -ge 72 ]; then
    printf "%s..............                 %sroot%s@%skali%s\n" "${'$'}B" "${'$'}W" "${'$'}D" "${'$'}C" "${'$'}N"
    printf "%s            ..,;:ccc,.         %s---------------------------%s\n" "${'$'}B" "${'$'}D" "${'$'}N"
    printf "%s          ......''';lxO.       %sOS:%s       %s (%s)\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}OS_NAME" "${'$'}ARCH"
    printf "%s.....''''..........,:ld;       %sKernel:%s   %s\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}KERNEL"
    printf "%s           .';;;:::;,,.x,      %sShell:%s    %s\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}SHELL_VER"
    printf "%s      ..'''.            0Xxoc  %sPackages:%s %s (dpkg)\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}PKGS"
    printf "%s  ....                ,ONKC;,  %sCPU:%s      %s cores (%s)\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}CORES" "${'$'}ARCH"
    printf "%s .                   OMo       %sMemory:%s   %s\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}MEM"
    printf "%s                    dMc        %sDisk (/):%s %s\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}DISK"
    printf "%s                    :Mo        %sLocal IP:%s %s\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}IP"
    printf "%s                     ;Mk.      %sUptime:%s   %s\n" "${'$'}B" "${'$'}C" "${'$'}N" "${'$'}UPTIME"
    printf "%s                      'W0l.    %s● KerneX-Kali Rolling Runtime Active%s\n" "${'$'}B" "${'$'}G" "${'$'}N"
    printf "%s                        .;lxk.  %sCreator:%s Kovax00 -> https://github.com/Kovax00\n\n" "${'$'}B" "${'$'}D" "${'$'}N"
else
    printf "  %sroot%s@%skali%s  %s(%s)%s\n" "${'$'}W" "${'$'}D" "${'$'}C" "${'$'}N" "${'$'}D" "${'$'}ARCH" "${'$'}N"
    printf "  %s──────────────────────────────────────────%s\n" "${'$'}B" "${'$'}N"
    printf "  %sOS:%s       %s\n" "${'$'}C" "${'$'}N" "${'$'}OS_NAME"
    printf "  %sKernel:%s   %s\n" "${'$'}C" "${'$'}N" "${'$'}KERNEL"
    printf "  %sShell:%s    %s\n" "${'$'}C" "${'$'}N" "${'$'}SHELL_VER"
    printf "  %sPackages:%s %s (dpkg)\n" "${'$'}C" "${'$'}N" "${'$'}PKGS"
    printf "  %sCPU:%s      %s cores (%s)\n" "${'$'}C" "${'$'}N" "${'$'}CORES" "${'$'}ARCH"
    printf "  %sMemory:%s   %s\n" "${'$'}C" "${'$'}N" "${'$'}MEM"
    printf "  %sDisk (/):%s %s\n" "${'$'}C" "${'$'}N" "${'$'}DISK"
    printf "  %sLocal IP:%s %s\n" "${'$'}C" "${'$'}N" "${'$'}IP"
    printf "  %sUptime:%s   %s\n" "${'$'}C" "${'$'}N" "${'$'}UPTIME"
    printf "  %sCreator:%s  Kovax00 -> https://github.com/Kovax00\n" "${'$'}C" "${'$'}N"
    printf "  %s● KerneX-Kali Rolling Runtime Active%s\n\n" "${'$'}G" "${'$'}N"
fi
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-open"),
            """#!/bin/bash
if [ "${'$'}1" = "--" ]; then shift; fi
URL="${'$'}1"
if [ -z "${'$'}URL" ]; then
    echo "Usage: kaliterm-open <https://url>" >&2
    exit 1
fi
if [ -z "${'$'}KALITERM_BRIDGE_PORT" ] || [ -z "${'$'}KALITERM_BRIDGE_TOKEN" ]; then
    echo "KerneX Kali bridge is not active in this session." >&2
    exit 1
fi
printf "%s OPEN %s\n" "${'$'}KALITERM_BRIDGE_TOKEN" "${'$'}URL" | nc -N -w 2 127.0.0.1 "${'$'}KALITERM_BRIDGE_PORT"
"""
        )

        // Bridge xdg-open / sensible-browser / x-www-browser so Gemini CLI, Claude Code, Codex,
        // and OpenCode OAuth logins automatically open Android's native browser & complete localhost callbacks!
        val xdgOpenFile = File(binDir, "xdg-open")
        writeExecutable(
            xdgOpenFile,
            """#!/bin/bash
if [ "${'$'}1" = "--" ]; then shift; fi
TARGET="${'$'}1"
[ -z "${'$'}TARGET" ] && exit 1
case "${'$'}TARGET" in
    http://*|https://*)
        /usr/local/bin/kaliterm-open "${'$'}TARGET" >/dev/null 2>&1
        exit ${'$'}?
        ;;
    *)
        echo "xdg-open: unsupported URI: ${'$'}TARGET" >&2
        exit 1
        ;;
esac
"""
        )
        NativePty.symlinkPath("/usr/local/bin/xdg-open", File(binDir, "sensible-browser").absolutePath)
        NativePty.symlinkPath("/usr/local/bin/xdg-open", File(binDir, "x-www-browser").absolutePath)

        writeExecutable(
            File(binDir, "kaliterm-install-essentials"),
            """#!/bin/bash
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
echo "→ Installing KerneX-Kali v1.4.0 popular Kali & Linux CLI toolkit..."
apt-get update
apt-get install -y --no-install-recommends fastfetch cmatrix git python3 tmux fzf ripgrep bat fd-find ncdu lsof psmisc rsync sqlite3 bc xxd openssh-client traceroute whois bind9-dnsutils net-tools nmap tcpdump gobuster whatweb
if [ ! -x /usr/local/bin/neofetch ]; then
    curl -fsSL https://raw.githubusercontent.com/dylanaraps/neofetch/master/neofetch -o /usr/local/bin/neofetch && chmod 755 /usr/local/bin/neofetch
fi
[ -x /usr/bin/batcat ] && ln -sf /usr/bin/batcat /usr/local/bin/bat
[ -x /usr/bin/fdfind ] && ln -sf /usr/bin/fdfind /usr/local/bin/fd
echo "✅ All KerneX Kali essentials installed! Try: neofetch or fastfetch"
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-gemini-reset"),
            """#!/bin/bash
set -e
rm -f /root/.gemini/oauth_creds.json /root/.gemini/gemini-credentials.json /root/.gemini/google_accounts.json
if [ -f /root/.gemini/settings.json ] && command -v jq >/dev/null 2>&1; then
    TMP_CFG=$(mktemp)
    if jq 'del(.security.auth.selectedType)' /root/.gemini/settings.json > "${'$'}TMP_CFG" 2>/dev/null; then
        mv "${'$'}TMP_CFG" /root/.gemini/settings.json
    else
        rm -f "${'$'}TMP_CFG" /root/.gemini/settings.json
    fi
else
    rm -f /root/.gemini/settings.json
fi
echo "✅ Gemini CLI auth state reset! Run 'gemini' and choose 'Sign in with Google'."
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-toast"),
            """#!/bin/bash
MSG="${'$'}*"
[ -z "${'$'}MSG" ] && MSG="KerneX Kali notification"
if [ -z "${'$'}KALITERM_BRIDGE_PORT" ] || [ -z "${'$'}KALITERM_BRIDGE_TOKEN" ]; then
    echo "KerneX Kali bridge is not active." >&2
    exit 1
fi
printf "%s TOAST %s\n" "${'$'}KALITERM_BRIDGE_TOKEN" "${'$'}MSG" | nc -N -w 2 127.0.0.1 "${'$'}KALITERM_BRIDGE_PORT" >/dev/null
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-clip-set"),
            """#!/bin/bash
if [ -z "${'$'}KALITERM_BRIDGE_PORT" ] || [ -z "${'$'}KALITERM_BRIDGE_TOKEN" ]; then
    echo "KerneX Kali bridge is not active." >&2
    exit 1
fi
{ printf "%s CLIP_SET\n" "${'$'}KALITERM_BRIDGE_TOKEN"; cat; } | nc -N -w 2 127.0.0.1 "${'$'}KALITERM_BRIDGE_PORT" >/dev/null
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-clip-get"),
            """#!/bin/bash
if [ -z "${'$'}KALITERM_BRIDGE_PORT" ] || [ -z "${'$'}KALITERM_BRIDGE_TOKEN" ]; then
    echo "KerneX Kali bridge is not active." >&2
    exit 1
fi
printf "%s CLIP_GET\n" "${'$'}KALITERM_BRIDGE_TOKEN" | nc -N -w 2 127.0.0.1 "${'$'}KALITERM_BRIDGE_PORT"
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-install-node22"),
            """#!/bin/bash
set -euo pipefail
export NODE_OPTIONS="--dns-result-order=ipv4first"
if command -v node >/dev/null 2>&1; then
    CUR_MAJ=$(node -v | sed 's/^v//' | cut -d. -f1)
    if [ "${'$'}{CUR_MAJ:-0}" -ge 22 ]; then
        echo "✓ Node.js $(node -v) & npm $(npm -v) already ready."
        exit 0
    fi
fi

ARCH=$(uname -m)
case "${'$'}ARCH" in
    aarch64|arm64) NODE_ARCH="arm64" ;;
    x86_64|amd64)  NODE_ARCH="x64" ;;
    *) echo "Unsupported architecture: ${'$'}ARCH" >&2; exit 1 ;;
esac

echo "→ Fetching latest Node.js 22 LTS metadata for linux-${'$'}NODE_ARCH..."
SHASUMS=$(curl -fsSL "https://nodejs.org/dist/latest-v22.x/SHASUMS256.txt")
LINE=$(printf "%s\n" "${'$'}SHASUMS" | grep -E "node-v22\.[0-9]+\.[0-9]+-linux-${'$'}NODE_ARCH\.tar\.xz$" | head -n 1)
if [ -z "${'$'}LINE" ]; then
    echo "Failed to locate Node.js 22 LTS tarball for linux-${'$'}NODE_ARCH" >&2
    exit 1
fi
EXPECTED_SHA=$(printf "%s" "${'$'}LINE" | awk '{print ${'$'}1}')
TARBALL=$(printf "%s" "${'$'}LINE" | awk '{print ${'$'}2}')
URL="https://nodejs.org/dist/latest-v22.x/${'$'}TARBALL"

echo "→ Downloading ${'$'}TARBALL..."
curl -fL --progress-bar "${'$'}URL" -o "/tmp/${'$'}TARBALL"
echo "→ Verifying SHA-256 checksum..."
ACTUAL_SHA=$(sha256sum "/tmp/${'$'}TARBALL" | awk '{print ${'$'}1}')
if [ "${'$'}ACTUAL_SHA" != "${'$'}EXPECTED_SHA" ]; then
    rm -f "/tmp/${'$'}TARBALL"
    echo "SHA-256 verification failed!" >&2
    exit 1
fi

echo "→ Installing Node.js 22 LTS into /usr/local..."
tar -xJf "/tmp/${'$'}TARBALL" -C /usr/local --strip-components=1 --no-same-owner \
    --exclude='*/include/*' --exclude='*/share/doc/*' --exclude='*/share/man/*'
rm -f "/tmp/${'$'}TARBALL"
npm config set prefix /usr/local >/dev/null 2>&1 || true
npm config set audit false >/dev/null 2>&1 || true
npm config set fund false >/dev/null 2>&1 || true
npm config set update-notifier false >/dev/null 2>&1 || true
echo "✅ Installed Node.js $(node -v) and npm $(npm -v)"
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-install-python-ai"),
            """#!/bin/bash
set -euo pipefail
if command -v python3 >/dev/null 2>&1 && python3 -m venv --help >/dev/null 2>&1 && command -v git >/dev/null 2>&1; then
    echo "✓ Python $(python3 --version) & venv already ready."
    exit 0
fi
echo "→ Installing Python 3, pip, venv & git via Kali Linux APT..."
export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y --no-install-recommends python3 python3-pip python3-venv git
echo "✅ Python AI runtime ready: $(python3 --version)"
"""
        )

        writeExecutable(
            File(binDir, "kaliterm-ai"),
            """#!/bin/bash
set -euo pipefail
[ -f /root/.kaliterm_ai_env ] && . /root/.kaliterm_ai_env
PROVIDER=""
while [ "${'$'}#" -gt 0 ]; do
    case "${'$'}1" in
        -p|--provider) PROVIDER="${'$'}2"; shift 2 ;;
        -h|--help)
            echo "Usage: kaliterm-ai [-p gemini|claude|openai] <prompt>"
            echo "Configure keys in the KerneX Kali AI Hub (🔑 API Keys) or /root/.kaliterm_ai_env."
            exit 0 ;;
        *) break ;;
    esac
done
PROMPT="${'$'}*"
if [ ! -t 0 ]; then
    STDIN_DATA=$(cat)
    PROMPT="${'$'}PROMPT"$'\n\n'"${'$'}STDIN_DATA"
fi
if [ -z "${'$'}PROMPT" ]; then
    echo "Usage: kaliterm-ai [-p gemini|claude|openai] <prompt>" >&2
    exit 1
fi

if [ -z "${'$'}PROVIDER" ]; then
    if [ -n "${'$'}{GEMINI_API_KEY:-}" ]; then PROVIDER="gemini"
    elif [ -n "${'$'}{ANTHROPIC_API_KEY:-}" ]; then PROVIDER="claude"
    elif [ -n "${'$'}{OPENAI_API_KEY:-}" ]; then PROVIDER="openai"
    else
        echo "No API key configured. Tap the AI button in KerneX Kali -> 🔑 API Keys, or install gemini / claude / codex." >&2
        exit 1
    fi
fi

case "${'$'}PROVIDER" in
    gemini)
        BODY=$(jq -n --arg p "${'$'}PROMPT" '{contents:[{parts:[{text:${'$'}p}]}]}')
        curl -fsSL "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${'$'}GEMINI_API_KEY" \
            -H 'Content-Type: application/json' -d "${'$'}BODY" | jq -r '.candidates[0].content.parts[0].text // .error.message'
        ;;
    claude)
        BODY=$(jq -n --arg p "${'$'}PROMPT" '{model:"claude-sonnet-4-20250514",max_tokens:2048,messages:[{role:"user",content:${'$'}p}]}')
        curl -fsSL "https://api.anthropic.com/v1/messages" \
            -H "x-api-key: ${'$'}ANTHROPIC_API_KEY" -H "anthropic-version: 2023-06-01" \
            -H 'Content-Type: application/json' -d "${'$'}BODY" | jq -r '.content[0].text // .error.message'
        ;;
    openai|chatgpt)
        BODY=$(jq -n --arg p "${'$'}PROMPT" '{model:"gpt-4o-mini",messages:[{role:"user",content:${'$'}p}]}')
        curl -fsSL "https://api.openai.com/v1/chat/completions" \
            -H "Authorization: Bearer ${'$'}OPENAI_API_KEY" \
            -H 'Content-Type: application/json' -d "${'$'}BODY" | jq -r '.choices[0].message.content // .error.message'
        ;;
    *) echo "Unknown provider: ${'$'}PROVIDER (use gemini, claude, or openai)" >&2; exit 1 ;;
esac
"""
        )

        // Ensure /root/.bashrc auto-sources /root/.kaliterm_ai_env & enables OAuth browser + file storage for AI CLIs
        val bashrc = File(installer.rootfsDir, "root/.bashrc")
        if (bashrc.exists()) {
            val text = bashrc.readText(Charsets.UTF_8)
            if (!text.contains(".kaliterm_ai_env")) {
                bashrc.appendText(
                    "\n# Load KerneX Kali AI Agent API keys if configured\n" +
                        "if [ -f /root/.kaliterm_ai_env ]; then\n" +
                        "    . /root/.kaliterm_ai_env\n" +
                        "fi\n"
                )
            }
            if (!text.contains("GEMINI_FORCE_FILE_STORAGE")) {
                bashrc.appendText(
                    "\n# Enable seamless Android browser OAuth (via xdg-open -> kaliterm-open) & local file token storage\n" +
                        "export DISPLAY=\"\${DISPLAY:-:0}\"\n" +
                        "export GEMINI_FORCE_FILE_STORAGE=true\n"
                )
            }
        }
    }

    private fun writeExecutable(file: File, content: String) {
        file.writeText(content)
        NativePty.chmodPath(file.absolutePath, 0x1ED) // 0755
    }

    /**
     * Generates virtual /proc entries matching proot-distro so tools like htop, top, uptime, free,
     * and ps work smoothly on Android 10-15 kernels that restrict host /proc via SELinux.
     */
    private fun writeVirtualProcFiles() {
        val dir = installer.procFakeDir.apply { mkdirs() }
        val cpus = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val statText = buildString {
            appendLine("cpu  12040 420 6820 842100 120 0 85 0 0 0")
            for (i in 0 until cpus) {
                appendLine("cpu$i ${12040 / cpus} ${420 / cpus} ${6820 / cpus} ${842100 / cpus} 12 0 8 0 0 0")
            }
            appendLine("intr 150230 0 0 0 0 0 0 0 0 0")
            appendLine("ctxt 982140")
            appendLine("btime ${System.currentTimeMillis() / 1000 - 3600}")
            appendLine("processes 4096")
            appendLine("procs_running 2")
            appendLine("procs_blocked 0")
            appendLine("softirq 42100 0 12000 10 8000 0 0 100 9000 0 12990")
        }

        val fakeFiles = mapOf(
            "stat" to statText,
            "loadavg" to "0.18 0.14 0.10 1/248 1024\n",
            "uptime" to "3600.00 14200.00\n",
            "vmstat" to "nr_free_pages 65536\nnr_active_anon 32768\nnr_inactive_anon 16384\npgpgin 1024\npgpgout 2048\n",
            "version" to "Linux version ${System.getProperty("os.version") ?: "6.1.0-android"} (kaliterm@kali) (gcc 12.2.0) #1 SMP PREEMPT\n",
            "filesystems" to "nodev\tsysfs\nnodev\tproc\nnodev\ttmpfs\n\text4\n\tf2fs\n",
            "modules" to ""
        )

        for ((name, body) in fakeFiles) {
            val f = File(dir, name)
            f.writeText(body)
            NativePty.chmodPath(f.absolutePath, 0x1A4)
        }
    }

    /**
     * Constructs the complete PRoot invocation launching a real interactive Kali Linux bash shell
     * (or an arbitrary Kali Linux command when [commandArgs] is supplied).
     */
    fun buildProotLaunchSpec(
        workingDir: String = "/root",
        bridgePort: Int = -1,
        bridgeToken: String = "",
        commandArgs: List<String> = listOf("/bin/bash", "--login")
    ): LaunchSpec {
        val rootfs = installer.rootfsDir.absolutePath
        val args = mutableListOf<String>()

        args.add("proot")
        args.add("--link2symlink")
        args.add("--kill-on-exit")
        args.add("--sysvipc")
        args.add("-0")
        args.add("-r")
        args.add(rootfs)
        args.add("-w")
        args.add(workingDir)

        // Core Linux virtual filesystem mounts
        args.add("-b"); args.add("/dev")
        args.add("-b"); args.add("/dev/urandom:/dev/random")
        args.add("-b"); args.add("/proc")
        args.add("-b"); args.add("/proc/self/fd:/dev/fd")
        args.add("-b"); args.add("/proc/self/fd/0:/dev/stdin")
        args.add("-b"); args.add("/proc/self/fd/1:/dev/stdout")
        args.add("-b"); args.add("/proc/self/fd/2:/dev/stderr")
        args.add("-b"); args.add("/sys")
        args.add("-b"); args.add("$rootfs/tmp:/dev/shm")

        // Bind fake /proc entries only when host Android kernel restricts reading them
        val procCandidates = listOf("stat", "loadavg", "uptime", "vmstat", "version", "filesystems", "modules")
        for (pName in procCandidates) {
            val hostProc = File("/proc/$pName")
            val fakeProc = File(installer.procFakeDir, pName)
            if (fakeProc.exists() && !isReadableNonEmpty(hostProc)) {
                args.add("-b")
                args.add("${fakeProc.absolutePath}:/proc/$pName")
            }
        }

        // Bind Android shared storage (/sdcard) if enabled and available
        if (prefs.mountSdcard) {
            val sdcard = Environment.getExternalStorageDirectory()
            if (sdcard != null && sdcard.exists()) {
                args.add("-b"); args.add("${sdcard.absolutePath}:/sdcard")
                args.add("-b"); args.add("${sdcard.absolutePath}:/mnt/sdcard")
            }
        }

        // Clean guest Kali Linux environment via /usr/bin/env -i
        args.add("/usr/bin/env")
        args.add("-i")
        args.add("HOME=/root")
        args.add("USER=root")
        args.add("LOGNAME=root")
        args.add("SHELL=/bin/bash")
        args.add("TERM=xterm-256color")
        args.add("COLORTERM=truecolor")
        args.add("LANG=C.UTF-8")
        args.add("LC_ALL=C.UTF-8")
        args.add("DEBIAN_FRONTEND=readline")
        args.add("PATH=/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
        args.add("DISPLAY=:0")
        args.add("BROWSER=/usr/local/bin/kaliterm-open")
        args.add("GEMINI_FORCE_FILE_STORAGE=true")
        args.add("UV_USE_IO_URING=0")
        args.add("NODE_OPTIONS=--dns-result-order=ipv4first")
        args.add("KALITERM_VERSION=1.4.0-kali")
        args.add("ANDROID_ABI=${installer.detectDeviceAbi()}")
        for ((k, v) in AiAgentCatalog.readApiKeys(installer.rootfsDir)) {
            args.add("$k=$v")
        }
        if (bridgePort > 0 && bridgeToken.isNotEmpty()) {
            args.add("KALITERM_BRIDGE_PORT=$bridgePort")
            args.add("KALITERM_BRIDGE_TOKEN=$bridgeToken")
        }
        args.addAll(commandArgs)

        val hostEnv = mutableListOf(
            "PROOT_LOADER=${prootLoader.absolutePath}",
            "PROOT_LOADER_32=${prootLoader32.absolutePath}",
            "PROOT_TMP_DIR=${installer.prootTmpDir.absolutePath}",
            "TMPDIR=${installer.prootTmpDir.absolutePath}",
            "HOME=$rootfs/root",
            "TERM=xterm-256color",
            "LANG=C.UTF-8"
        )
        if (prefs.disableSeccomp) {
            hostEnv.add("PROOT_NO_SECCOMP=1")
        }

        return LaunchSpec(
            executable = prootBinary.absolutePath,
            cwd = context.filesDir.absolutePath,
            args = args.toTypedArray(),
            envVars = hostEnv.toTypedArray()
        )
    }

    private fun isReadableNonEmpty(file: File): Boolean {
        return try {
            file.canRead() && file.inputStream().use { it.read() != -1 }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Parses /var/lib/dpkg/status directly for instant visual package listing in APT Manager.
     */
    fun readInstalledPackages(): List<DebianPackage> {
        val statusFile = File(installer.rootfsDir, "var/lib/dpkg/status")
        if (!statusFile.exists()) return emptyList()
        return parseDpkgStatus(statusFile.readText(Charsets.UTF_8))
    }

    fun readDebianPrettyName(): String {
        val osRelease = File(installer.rootfsDir, "etc/os-release")
        if (!osRelease.exists()) return "Kali GNU/Linux Rolling"
        return try {
            val line = osRelease.readLines().firstOrNull { it.startsWith("PRETTY_NAME=") }
            line?.substringAfter("PRETTY_NAME=")?.trim('"', '\'') ?: "Kali GNU/Linux Rolling"
        } catch (_: Throwable) {
            "Kali GNU/Linux Rolling"
        }
    }

    companion object {
        fun parseDpkgStatus(content: String): List<DebianPackage> {
            val packages = ArrayList<DebianPackage>()
            val blocks = content.split("\n\n")
            for (block in blocks) {
                if (block.isBlank()) continue
                var name = ""
                var status = ""
                var version = ""
                var sizeKb = 0L
                var summary = ""
                var section = ""

                for (line in block.lineSequence()) {
                    when {
                        line.startsWith("Package:") -> name = line.substringAfter(':').trim()
                        line.startsWith("Status:") -> status = line.substringAfter(':').trim()
                        line.startsWith("Version:") -> version = line.substringAfter(':').trim()
                        line.startsWith("Installed-Size:") -> sizeKb = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                        line.startsWith("Section:") -> section = line.substringAfter(':').trim()
                        line.startsWith("Description:") -> summary = line.substringAfter(':').trim()
                    }
                }
                if (name.isNotEmpty() && status.contains("install ok installed")) {
                    packages.add(DebianPackage(name, version, sizeKb, summary, section))
                }
            }
            return packages.sortedBy { it.name }
        }
    }
}
