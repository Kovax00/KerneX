package com.kaliterm.app

import com.kaliterm.app.core.AiAgentCatalog
import com.kaliterm.app.core.BackgroundExecutionHelper
import com.kaliterm.app.core.DebianEnvironment
import com.kaliterm.app.core.DebianInstaller
import com.kaliterm.app.core.RootChrootEngine
import com.kaliterm.app.terminal.TerminalColors
import com.kaliterm.app.terminal.TerminalView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DebianCoreTest {

    @Test
    fun testDpkgStatusParsing() {
        val sample = """
            Package: bash
            Status: install ok installed
            Priority: required
            Section: shells
            Installed-Size: 3820
            Version: 5.2.15-2+b7
            Description: GNU Bourne Again SHell
             Bash is an sh-compatible command language interpreter.

            Package: removed-pkg
            Status: deinstall ok config-files
            Section: utils
            Installed-Size: 120
            Version: 1.0
            Description: Should not appear

            Package: apt
            Status: install ok installed
            Section: admin
            Installed-Size: 4200
            Version: 2.6.1
            Description: commandline package manager
        """.trimIndent()

        val pkgs = DebianEnvironment.parseDpkgStatus(sample)
        assertEquals(2, pkgs.size)
        assertEquals("apt", pkgs[0].name)
        assertEquals("2.6.1", pkgs[0].version)
        assertEquals(4200L, pkgs[0].installedSizeKb)
        assertEquals("bash", pkgs[1].name)
        assertEquals("GNU Bourne Again SHell", pkgs[1].summary)
    }

    @Test
    fun testSanitizeTarPathBlocksTraversal() {
        assertEquals("usr/bin/bash", DebianInstaller.sanitizeTarPath("./usr/bin/bash"))
        assertEquals("etc/os-release", DebianInstaller.sanitizeTarPath("/etc/os-release"))
        assertEquals("", DebianInstaller.sanitizeTarPath("./"))
        assertNull(DebianInstaller.sanitizeTarPath("../etc/passwd"))
        assertNull(DebianInstaller.sanitizeTarPath("usr/../../escape"))
    }

    @Test
    fun testCtrlCharEncoding() {
        assertEquals(0x03.toByte(), TerminalView.encodeCtrlChar('c'))
        assertEquals(0x03.toByte(), TerminalView.encodeCtrlChar('C'))
        assertEquals(0x04.toByte(), TerminalView.encodeCtrlChar('d'))
        assertEquals(0x1A.toByte(), TerminalView.encodeCtrlChar('z'))
        assertEquals(0x0C.toByte(), TerminalView.encodeCtrlChar('l'))
    }

    @Test
    fun testColorThemesAndPalette() {
        assertEquals(6, TerminalColors.ALL_THEMES.size)
        for (theme in TerminalColors.ALL_THEMES) {
            assertEquals(16, theme.ansi16.size)
            assertEquals(theme, TerminalColors.byId(theme.id))
        }
        val tc = TerminalColors.encodeTrueColor(0xAB, 0xCD, 0xEF)
        val resolved = TerminalColors.resolveColor(tc, TerminalColors.DEBIAN_DARK, isForeground = true)
        assertEquals(0xFFABCDEF.toInt(), resolved)
        assertTrue(DebianInstaller.formatSize(1024 * 1024 * 45L).contains("MB"))
    }

    @Test
    fun testAiAgentCatalogAndApiKeyVault() {
        val ids = AiAgentCatalog.AGENTS.map { it.id }
        assertTrue(ids.containsAll(listOf("antigravity", "zcode", "gemini", "claude", "codex", "opencode", "qwen", "aider", "sgpt", "llm")))
        for (agent in AiAgentCatalog.AGENTS) {
            assertTrue(agent.installCommand.isNotBlank())
            assertTrue(agent.launchCommand.isNotBlank())
            assertTrue(agent.binaryName.isNotBlank())
        }

        val tmpRoot = File(System.getProperty("java.io.tmpdir"), "debterm_ai_test_${System.nanoTime()}")
        try {
            val saved = mapOf(
                "GEMINI_API_KEY" to "AIzaSyTest12345",
                "ANTHROPIC_API_KEY" to "sk-ant-test-999",
                "OPENAI_API_KEY" to "sk-proj-test-abc"
            )
            AiAgentCatalog.saveApiKeys(tmpRoot, saved)
            val loaded = AiAgentCatalog.readApiKeys(tmpRoot)
            assertEquals("AIzaSyTest12345", loaded["GEMINI_API_KEY"])
            assertEquals("sk-ant-test-999", loaded["ANTHROPIC_API_KEY"])
            assertEquals("sk-proj-test-abc", loaded["OPENAI_API_KEY"])
        } finally {
            tmpRoot.deleteRecursively()
        }
    }

    @Test
    fun testMultiOemBackgroundDetectionAndGuides() {
        assertEquals(BackgroundExecutionHelper.OemFamily.HUAWEI_HONOR, BackgroundExecutionHelper.detectOem("HUAWEI", "HUAWEI"))
        assertEquals(BackgroundExecutionHelper.OemFamily.HUAWEI_HONOR, BackgroundExecutionHelper.detectOem("HONOR", "HONOR"))
        assertEquals(BackgroundExecutionHelper.OemFamily.XIAOMI, BackgroundExecutionHelper.detectOem("Xiaomi", "Redmi"))
        assertEquals(BackgroundExecutionHelper.OemFamily.XIAOMI, BackgroundExecutionHelper.detectOem("Xiaomi", "POCO"))
        assertEquals(BackgroundExecutionHelper.OemFamily.SAMSUNG, BackgroundExecutionHelper.detectOem("samsung", "samsung"))
        assertEquals(BackgroundExecutionHelper.OemFamily.OPPO_REALME_ONEPLUS, BackgroundExecutionHelper.detectOem("OPPO", "realme"))
        assertEquals(BackgroundExecutionHelper.OemFamily.OPPO_REALME_ONEPLUS, BackgroundExecutionHelper.detectOem("OnePlus", "OnePlus"))
        assertEquals(BackgroundExecutionHelper.OemFamily.VIVO, BackgroundExecutionHelper.detectOem("vivo", "iQOO"))
        assertEquals(BackgroundExecutionHelper.OemFamily.TRANSSION, BackgroundExecutionHelper.detectOem("TECNO", "TECNO"))
        assertEquals(BackgroundExecutionHelper.OemFamily.ASUS, BackgroundExecutionHelper.detectOem("asus", "asus"))
        assertEquals(BackgroundExecutionHelper.OemFamily.MOTOROLA, BackgroundExecutionHelper.detectOem("motorola", "motorola"))
        assertEquals(BackgroundExecutionHelper.OemFamily.GENERIC_ANDROID, BackgroundExecutionHelper.detectOem("Google", "google"))

        // Verify exact Huawei/Honor guide text requested by user
        val huaweiGuide = BackgroundExecutionHelper.getGuide(BackgroundExecutionHelper.OemFamily.HUAWEI_HONOR)
        assertTrue(huaweiGuide.requiresManualOemSteps)
        val joined = huaweiGuide.steps.joinToString("\n")
        assertTrue(joined.contains("Inicio de aplicaciones"))
        assertTrue(joined.contains("Gestión automática"))
        assertTrue(joined.contains("Inicio automático"))
        assertTrue(joined.contains("Inicio secundario"))
        assertTrue(joined.contains("Ejecutar en segundo plano"))
        assertTrue(huaweiGuide.deepLinkIntents.isNotEmpty())

        // Ensure every OEM family has non-empty steps and actionable labels
        for (fam in BackgroundExecutionHelper.OemFamily.values()) {
            val g = BackgroundExecutionHelper.getGuide(fam)
            assertTrue(g.headline.isNotBlank())
            assertTrue(g.steps.size >= 3)
            assertTrue(g.primaryButtonLabel.isNotBlank())
        }
    }
}
