package com.kaliterm.app.core

import java.io.File

data class AiAgentSpec(
    val id: String,
    val name: String,
    val provider: String,
    val binaryName: String,
    val runtimeLabel: String,
    val tagline: String,
    val authHint: String,
    val accentColor: Int,
    val installCommand: String,
    val uninstallCommand: String,
    val launchCommand: String
) {
    fun isInstalled(rootfsDir: File): Boolean {
        return File(rootfsDir, "usr/local/bin/$binaryName").exists() ||
            File(rootfsDir, "usr/bin/$binaryName").exists() ||
            File(rootfsDir, "root/.local/bin/$binaryName").exists()
    }
}

/**
 * Curated catalog of official Linux CLI AI Agent Terminals installable directly inside KerneX Kali's Kali Linux environment,
 * plus secure API Key vault management stored in /root/.kaliterm_ai_env.
 */
object AiAgentCatalog {

    val API_KEY_FIELDS: List<Pair<String, String>> = listOf(
        "GEMINI_API_KEY" to "Google Gemini API Key (aistudio.google.com)",
        "ANTHROPIC_API_KEY" to "Anthropic Claude API Key (console.anthropic.com)",
        "OPENAI_API_KEY" to "OpenAI / ChatGPT API Key (platform.openai.com)",
        "ZAI_API_KEY" to "Z.ai / ZCode GLM API Key (z.ai)",
        "OPENROUTER_API_KEY" to "OpenRouter API Key (openrouter.ai)",
        "DEEPSEEK_API_KEY" to "DeepSeek API Key (platform.deepseek.com)"
    )

    val AGENTS: List<AiAgentSpec> = listOf(
        AiAgentSpec(
            id = "antigravity",
            name = "Antigravity CLI (agy)",
            provider = "Google Antigravity",
            binaryName = "agy",
            runtimeLabel = "Native Go",
            tagline = "Official Google Antigravity agentic terminal CLI with subagents, skills & MCP (agy)",
            authHint = "Login via Google Account (abre Chrome vía xdg-open) • Binario nativo sin Node.js",
            accentColor = 0xFF6366F1.toInt(),
            installCommand = "rm -f /usr/local/bin/agy /root/.local/bin/agy && curl -fsSL https://antigravity.google/cli/install.sh | bash -s -- --dir /usr/local/bin && echo '' && echo '✅ Antigravity CLI ready ('\$(agy --version 2>/dev/null || echo installed)')! Run: agy'",
            uninstallCommand = "rm -f /usr/local/bin/agy /root/.local/bin/agy && echo 'Removed Antigravity CLI'",
            launchCommand = "agy"
        ),
        AiAgentSpec(
            id = "zcode",
            name = "ZCode CLI (zcode)",
            provider = "Z.ai / GLM",
            binaryName = "zcode",
            runtimeLabel = "Node.js 22",
            tagline = "Terminal AI coding agent for ZCode & Z.ai GLM models (zcode-app-cli)",
            authHint = "Interactive /setup wizard on first run (Z.ai Coding Plan, GLM API Key o OpenAI-compatible)",
            accentColor = 0xFF14B8A6.toInt(),
            installCommand = "kaliterm-install-node22 && npm install -g --no-audit --no-fund --loglevel=http zcode-app-cli@latest && echo '' && echo '✅ ZCode CLI ready! Run: zcode'",
            uninstallCommand = "npm uninstall -g zcode-app-cli && echo 'Removed ZCode CLI'",
            launchCommand = "zcode"
        ),
        AiAgentSpec(
            id = "gemini",
            name = "Gemini CLI",
            provider = "Google",
            binaryName = "gemini",
            runtimeLabel = "Node.js 22",
            tagline = "Official Google Gemini agentic terminal (@google/gemini-cli)",
            authHint = "Login via Google Account (abre Chrome vía xdg-open) o GEMINI_API_KEY • Reset: kaliterm-gemini-reset",
            accentColor = 0xFF4285F4.toInt(),
            installCommand = "kaliterm-install-node22 && npm install -g --no-audit --no-fund --loglevel=http @google/gemini-cli && echo '' && echo '✅ Gemini CLI ready ('\$(gemini --version)')! Run: gemini'",
            uninstallCommand = "npm uninstall -g @google/gemini-cli && echo 'Removed Gemini CLI'",
            launchCommand = "gemini"
        ),
        AiAgentSpec(
            id = "claude",
            name = "Claude Code",
            provider = "Anthropic",
            binaryName = "claude",
            runtimeLabel = "Node.js 22",
            tagline = "Official Anthropic Claude agentic coding terminal (@anthropic-ai/claude-code)",
            authHint = "Login via Claude Pro/Max/Console OAuth or ANTHROPIC_API_KEY",
            accentColor = 0xFFD97757.toInt(),
            installCommand = "kaliterm-install-node22 && npm install -g --no-audit --no-fund --loglevel=http @anthropic-ai/claude-code && echo '' && echo '✅ Claude Code ready ('\$(claude --version)')! Run: claude'",
            uninstallCommand = "npm uninstall -g @anthropic-ai/claude-code && echo 'Removed Claude Code'",
            launchCommand = "claude"
        ),
        AiAgentSpec(
            id = "codex",
            name = "ChatGPT / Codex CLI",
            provider = "OpenAI",
            binaryName = "codex",
            runtimeLabel = "Node.js 22",
            tagline = "Official OpenAI Codex & ChatGPT terminal agent (@openai/codex)",
            authHint = "Login via ChatGPT Plus/Pro OAuth or OPENAI_API_KEY",
            accentColor = 0xFF10A37F.toInt(),
            installCommand = "kaliterm-install-node22 && npm install -g --no-audit --no-fund --loglevel=http @openai/codex && echo '' && echo '✅ OpenAI Codex CLI ready! Run: codex'",
            uninstallCommand = "npm uninstall -g @openai/codex && echo 'Removed OpenAI Codex CLI'",
            launchCommand = "codex"
        ),
        AiAgentSpec(
            id = "opencode",
            name = "OpenCode AI",
            provider = "Multi-Model",
            binaryName = "opencode",
            runtimeLabel = "Node.js 22",
            tagline = "Open-source terminal coding agent for Claude, Gemini, GPT, DeepSeek & Ollama",
            authHint = "Supports Anthropic, Google, OpenAI, OpenRouter & local models",
            accentColor = 0xFFA855F7.toInt(),
            installCommand = "kaliterm-install-node22 && npm install -g --no-audit --no-fund --loglevel=http opencode-ai && echo '' && echo '✅ OpenCode AI ready! Run: opencode'",
            uninstallCommand = "npm uninstall -g opencode-ai && echo 'Removed OpenCode AI'",
            launchCommand = "opencode"
        ),
        AiAgentSpec(
            id = "qwen",
            name = "Qwen Code CLI",
            provider = "Alibaba Qwen",
            binaryName = "qwen",
            runtimeLabel = "Node.js 22",
            tagline = "Official Qwen3-Coder terminal agent (@qwen-code/qwen-code)",
            authHint = "Free Qwen OAuth login or OpenAI-compatible API key",
            accentColor = 0xFF06B6D4.toInt(),
            installCommand = "kaliterm-install-node22 && npm install -g --no-audit --no-fund --loglevel=http @qwen-code/qwen-code && echo '' && echo '✅ Qwen Code CLI ready! Run: qwen'",
            uninstallCommand = "npm uninstall -g @qwen-code/qwen-code && echo 'Removed Qwen Code CLI'",
            launchCommand = "qwen"
        ),
        AiAgentSpec(
            id = "aider",
            name = "Aider AI Coder",
            provider = "Python / Git",
            binaryName = "aider",
            runtimeLabel = "Python 3",
            tagline = "Git-integrated AI pair programmer for Gemini, Claude, ChatGPT & DeepSeek",
            authHint = "Auto-detects GEMINI_API_KEY, ANTHROPIC_API_KEY, or OPENAI_API_KEY",
            accentColor = 0xFFF43F5E.toInt(),
            installCommand = "kaliterm-install-python-ai && mkdir -p /opt/kaliterm-ai && python3 -m venv /opt/kaliterm-ai/aider && /opt/kaliterm-ai/aider/bin/pip install --upgrade pip aider-chat && ln -sf /opt/kaliterm-ai/aider/bin/aider /usr/local/bin/aider && echo '' && echo '✅ Aider installed! Run: aider'",
            uninstallCommand = "rm -rf /opt/kaliterm-ai/aider /usr/local/bin/aider && echo 'Removed Aider'",
            launchCommand = "aider"
        ),
        AiAgentSpec(
            id = "sgpt",
            name = "ShellGPT (ChatGPT)",
            provider = "Python / OpenAI",
            binaryName = "sgpt",
            runtimeLabel = "Python 3",
            tagline = "Lightweight ChatGPT terminal assistant & shell command generator (sgpt)",
            authHint = "Requires OPENAI_API_KEY (interactive REPL or shell command mode)",
            accentColor = 0xFFF59E0B.toInt(),
            installCommand = "kaliterm-install-python-ai && mkdir -p /opt/kaliterm-ai && python3 -m venv /opt/kaliterm-ai/sgpt && /opt/kaliterm-ai/sgpt/bin/pip install --upgrade pip shell-gpt && ln -sf /opt/kaliterm-ai/sgpt/bin/sgpt /usr/local/bin/sgpt && echo '' && echo '✅ ShellGPT installed! Run: sgpt --repl chat'",
            uninstallCommand = "rm -rf /opt/kaliterm-ai/sgpt /usr/local/bin/sgpt && echo 'Removed ShellGPT'",
            launchCommand = "sgpt --repl kaliterm"
        ),
        AiAgentSpec(
            id = "llm",
            name = "LLM Multi-CLI",
            provider = "Python / Universal",
            binaryName = "llm",
            runtimeLabel = "Python 3",
            tagline = "Universal CLI for Gemini, Claude & GPT with pipe support & conversation history",
            authHint = "Includes llm-gemini & llm-anthropic plugins; uses configured API keys",
            accentColor = 0xFF6366F1.toInt(),
            installCommand = "kaliterm-install-python-ai && mkdir -p /opt/kaliterm-ai && python3 -m venv /opt/kaliterm-ai/llm && /opt/kaliterm-ai/llm/bin/pip install --upgrade pip llm llm-gemini llm-anthropic && ln -sf /opt/kaliterm-ai/llm/bin/llm /usr/local/bin/llm && echo '' && echo '✅ LLM CLI installed! Run: llm chat'",
            uninstallCommand = "rm -rf /opt/kaliterm-ai/llm /usr/local/bin/llm && echo 'Removed LLM CLI'",
            launchCommand = "llm chat"
        ),
        AiAgentSpec(
            id = "vscode",
            name = "VS Code (code-server)",
            provider = "Browser IDE",
            binaryName = "code-server",
            runtimeLabel = "Native / Web",
            tagline = "Full Visual Studio Code running inside Kali Linux on http://127.0.0.1:8081",
            authHint = "Launch and open http://127.0.0.1:8081 in your browser (KerneX-Kali)",
            accentColor = 0xFF007ACC.toInt(),
            installCommand = "curl -fsSL https://code-server.dev/install.sh | sh && echo '' && echo '✅ VS Code (code-server) installed! Launch and open 🌐 127.0.0.1:8081'",
            uninstallCommand = "rm -rf /usr/lib/code-server /usr/bin/code-server && echo 'Removed code-server'",
            launchCommand = "code-server --bind-addr 127.0.0.1:8081 --auth none /root"
        )
    )

    fun isNode22Installed(rootfsDir: File): Boolean {
        return File(rootfsDir, "usr/local/bin/node").exists() &&
            File(rootfsDir, "usr/local/bin/npm").exists()
    }

    fun envFile(rootfsDir: File): File = File(rootfsDir, "root/.kaliterm_ai_env")

    fun readApiKeys(rootfsDir: File): Map<String, String> {
        val file = envFile(rootfsDir)
        if (!file.exists()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        val lineRegex = Regex("""^export\s+([A-Z0-9_]+)=['"]?(.*?)['"]?$""")
        try {
            for (line in file.readLines(Charsets.UTF_8)) {
                val m = lineRegex.matchEntire(line.trim()) ?: continue
                val key = m.groupValues[1]
                val rawVal = m.groupValues[2].replace("'\"'\"'", "'")
                if (rawVal.isNotEmpty()) {
                    result[key] = rawVal
                }
            }
        } catch (_: Throwable) {}
        return result
    }

    fun saveApiKeys(rootfsDir: File, keys: Map<String, String>) {
        val file = envFile(rootfsDir)
        file.parentFile?.mkdirs()
        val content = buildString {
            appendLine("# KerneX Kali AI Agent API Keys (mode 0600)")
            for ((k, v) in keys) {
                val clean = v.trim()
                if (clean.isNotEmpty() && k.matches(Regex("[A-Z0-9_]+"))) {
                    val escaped = clean.replace("'", "'\"'\"'")
                    appendLine("export $k='$escaped'")
                }
            }
        }
        file.writeText(content, Charsets.UTF_8)
        try {
            NativePty.chmodPath(file.absolutePath, 0x180) // 0600 owner read/write only
        } catch (_: Throwable) {}
    }
}
