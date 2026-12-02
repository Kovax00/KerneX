package com.kaliterm.app.core

import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.util.Log
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.util.zip.Deflater
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream

/**
 * Installs, verifies, backs up, restores, and resets the genuine Kali Linux (Rolling) rootfs.
 * Handles POSIX permissions, symlinks (including Kali Linux usrmerge), hardlinks, and safe cleanup.
 */
class DebianInstaller(private val context: Context) {

    data class Progress(
        val percent: Int,
        val filesExtracted: Int,
        val message: String
    )

    val rootfsDir: File get() = File(context.filesDir, "kali-rootfs")
    val prootTmpDir: File get() = File(context.filesDir, "proot-tmp")
    val procFakeDir: File get() = File(context.filesDir, "proc-fake")
    val markerFile: File get() = File(context.filesDir, ".kali_rolling_ready_v1")

    fun detectDeviceAbi(): String {
        val supported = Build.SUPPORTED_ABIS ?: emptyArray()
        for (abi in supported) {
            if (abi == "arm64-v8a" || abi == "x86_64") return abi
        }
        return supported.firstOrNull() ?: "arm64-v8a"
    }

    fun bundledAssetPath(): String = "rootfs/kali-rolling-${detectDeviceAbi()}.tar.xz"

    fun hasBundledRootfs(): Boolean {
        return try {
            context.assets.open(bundledAssetPath()).use { true }
        } catch (_: Throwable) {
            false
        }
    }

    fun isInstalled(): Boolean {
        if (!markerFile.exists()) return false
        val bashExists = File(rootfsDir, "usr/bin/bash").exists() || File(rootfsDir, "bin/bash").exists()
        val dpkgExists = File(rootfsDir, "usr/bin/dpkg").exists()
        val osReleaseExists = File(rootfsDir, "etc/os-release").exists()
        return bashExists && dpkgExists && osReleaseExists
    }

    fun getRootfsSizeBytes(): Long = computeTreeSizeBytes(rootfsDir)

    /**
     * Extracts the bundled Kali Linux Kali Rolling rootfs archive matching the device ABI.
     */
    fun installBundledRootfs(onProgress: (Progress) -> Unit) {
        val assetPath = bundledAssetPath()
        val abi = detectDeviceAbi()
        onProgress(Progress(1, 0, "Preparing Kali Linux (Rolling) [$abi]..."))

        val totalCompressedBytes = try {
            context.assets.openFd(assetPath).use { it.length }
        } catch (_: Throwable) {
            -1L
        }

        wipeRootfs()
        rootfsDir.mkdirs()
        prootTmpDir.mkdirs()
        procFakeDir.mkdirs()

        context.assets.open(assetPath).use { rawStream ->
            extractTarStream(
                rawStream = rawStream,
                totalCompressedBytes = totalCompressedBytes,
                compression = Compression.XZ,
                onProgress = onProgress
            )
        }

        finalizeInstallation()
        onProgress(Progress(100, -1, "Kali Linux (Rolling) ready!"))
    }

    /**
     * Restores or imports a custom Kali rootfs tarball (.tar.xz or .tar.gz).
     */
    fun importRootfsTarball(
        rawStream: InputStream,
        totalCompressedBytes: Long,
        isXz: Boolean,
        onProgress: (Progress) -> Unit
    ) {
        onProgress(Progress(1, 0, "Importing Kali rootfs archive..."))
        wipeRootfs()
        rootfsDir.mkdirs()
        prootTmpDir.mkdirs()
        procFakeDir.mkdirs()

        extractTarStream(
            rawStream = rawStream,
            totalCompressedBytes = totalCompressedBytes,
            compression = if (isXz) Compression.XZ else Compression.GZIP,
            onProgress = onProgress
        )

        finalizeInstallation()
        onProgress(Progress(100, -1, "RootFS imported successfully!"))
    }

    /**
     * Exports the current Kali rootfs to a portable .tar.gz backup archive.
     */
    fun exportBackupTarGz(destFile: File, onProgress: (Int, String) -> Unit): File {
        destFile.parentFile?.mkdirs()
        var count = 0
        val gzipParams = GzipParameters().apply {
            compressionLevel = Deflater.BEST_SPEED
        }
        val copyBuf = ByteArray(65536)
        FileOutputStream(destFile).use { fos ->
            BufferedOutputStream(fos, 262144).use { bos ->
                GzipCompressorOutputStream(bos, gzipParams).use { gzos ->
                    // Buffer BEFORE GzipCompressorOutputStream so 512-byte TAR blocks coalesce into 256KB JNI deflate calls!
                    BufferedOutputStream(gzos, 262144).use { preGzipBuf ->
                        TarArchiveOutputStream(preGzipBuf).use { taos ->
                            taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                            taos.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)

                            fun addRecursive(file: File, relPath: String) {
                                // Skip transient caches / virtual mounts BEFORE calling lstat/listFiles!
                                if (relPath == "tmp" || relPath.startsWith("tmp/") ||
                                    relPath == "proc" || relPath.startsWith("proc/") ||
                                    relPath == "sys" || relPath.startsWith("sys/") ||
                                    relPath == "dev" || relPath.startsWith("dev/") ||
                                    relPath == "root/.npm" || relPath.startsWith("root/.npm/") ||
                                    relPath == "root/.cache" || relPath.startsWith("root/.cache/") ||
                                    relPath == "var/cache/apt" || relPath.startsWith("var/cache/apt/") ||
                                    relPath == "var/lib/apt/lists" || relPath.startsWith("var/lib/apt/lists/")
                                ) {
                                    return
                                }
                                val st = try {
                                    Os.lstat(file.absolutePath)
                                } catch (_: Throwable) {
                                    return
                                }

                                val mode = st.st_mode
                                when {
                                    OsConstants.S_ISLNK(mode) -> {
                                        val target = Os.readlink(file.absolutePath)
                                        val entry = TarArchiveEntry(relPath, TarArchiveEntry.LF_SYMLINK)
                                        entry.linkName = target
                                        taos.putArchiveEntry(entry)
                                        taos.closeArchiveEntry()
                                        count++
                                    }
                                    OsConstants.S_ISDIR(mode) -> {
                                        if (relPath.isNotEmpty()) {
                                            val entry = TarArchiveEntry("$relPath/")
                                            entry.mode = mode and 0x0FFF
                                            taos.putArchiveEntry(entry)
                                            taos.closeArchiveEntry()
                                            count++
                                        }
                                        val children = file.listFiles() ?: return
                                        for (child in children) {
                                            val childRel = if (relPath.isEmpty()) child.name else "$relPath/${child.name}"
                                            addRecursive(child, childRel)
                                        }
                                    }
                                    OsConstants.S_ISREG(mode) -> {
                                        val entry = TarArchiveEntry(relPath)
                                        entry.mode = mode and 0x0FFF
                                        entry.size = st.st_size
                                        entry.setModTime(st.st_mtime * 1000L)
                                        taos.putArchiveEntry(entry)
                                        FileInputStream(file).use { fis ->
                                            while (true) {
                                                val n = fis.read(copyBuf)
                                                if (n <= 0) break
                                                taos.write(copyBuf, 0, n)
                                            }
                                        }
                                        taos.closeArchiveEntry()
                                        count++
                                        if (count % 400 == 0) {
                                            onProgress(count, "Backing up: $count entries...")
                                        }
                                    }
                                }
                            }

                            addRecursive(rootfsDir, "")
                            taos.finish()
                        }
                    }
                }
            }
        }
        onProgress(count, "Backup saved (${formatSize(destFile.length())})")
        return destFile
    }

    fun wipeRootfs() {
        markerFile.delete()
        if (rootfsDir.exists() || isSymlink(rootfsDir)) {
            deleteTreeSafely(rootfsDir)
        }
        if (prootTmpDir.exists()) {
            deleteTreeSafely(prootTmpDir)
        }
    }

    private enum class Compression { XZ, GZIP }

    private fun extractTarStream(
        rawStream: InputStream,
        totalCompressedBytes: Long,
        compression: Compression,
        onProgress: (Progress) -> Unit
    ) {
        val counting = CountingInputStream(BufferedInputStream(rawStream, 65536))
        val decompressed: InputStream = when (compression) {
            Compression.XZ -> XZCompressorInputStream(counting)
            Compression.GZIP -> GzipCompressorInputStream(counting)
        }

        val deferredHardLinks = ArrayList<Pair<String, File>>()
        val deferredDirModes = ArrayList<Pair<File, Int>>()
        val copyBuf = ByteArray(65536)
        var fileCount = 0
        var lastReportedPct = -1

        TarArchiveInputStream(BufferedInputStream(decompressed, 65536)).use { tis ->
            while (true) {
                val entry: TarArchiveEntry = tis.nextEntry ?: break
                val rel = sanitizeTarPath(entry.name) ?: continue
                if (rel.isEmpty() || rel == ".") continue

                // Never try to create device nodes inside unprivileged Android app storage
                if (entry.isBlockDevice || entry.isCharacterDevice || entry.isFIFO) continue

                val outFile = File(rootfsDir, rel)
                val mode = entry.mode and 0x0FFF

                when {
                    entry.isDirectory -> {
                        if (!isSymlink(outFile)) {
                            outFile.mkdirs()
                            // Temporarily ensure owner rwx so nested files can be created
                            NativePty.chmodPath(outFile.absolutePath, mode or 0x1C0) // 0700
                            deferredDirModes.add(outFile to mode)
                        }
                    }
                    entry.isSymbolicLink -> {
                        outFile.parentFile?.mkdirs()
                        if (outFile.exists() && !isSymlink(outFile) && outFile.isDirectory) {
                            deleteTreeSafely(outFile)
                        }
                        val rc = NativePty.symlinkPath(entry.linkName, outFile.absolutePath)
                        if (rc != 0) {
                            Log.w(TAG, "symlink failed ($rc): ${outFile.absolutePath} -> ${entry.linkName}")
                        }
                    }
                    entry.isLink -> {
                        outFile.parentFile?.mkdirs()
                        val targetRel = sanitizeTarPath(entry.linkName)
                        if (targetRel != null) {
                            val targetFile = File(rootfsDir, targetRel)
                            if (targetFile.exists()) {
                                NativePty.hardlinkOrSymlink(targetFile.absolutePath, outFile.absolutePath)
                            } else {
                                deferredHardLinks.add(targetRel to outFile)
                            }
                        }
                    }
                    entry.isFile -> {
                        outFile.parentFile?.mkdirs()
                        if (isSymlink(outFile) || outFile.exists()) {
                            outFile.delete()
                        }
                        FileOutputStream(outFile).use { fos ->
                            var remaining = entry.size
                            while (remaining > 0) {
                                val toRead = minOf(copyBuf.size.toLong(), remaining).toInt()
                                val n = tis.read(copyBuf, 0, toRead)
                                if (n <= 0) break
                                fos.write(copyBuf, 0, n)
                                remaining -= n
                            }
                        }
                        NativePty.chmodPath(outFile.absolutePath, if (mode != 0) mode else 0x1A4) // 0644
                    }
                }

                fileCount++
                if (fileCount % 120 == 0) {
                    val pct = if (totalCompressedBytes > 0) {
                        ((counting.bytesRead * 96L) / totalCompressedBytes).toInt().coerceIn(2, 96)
                    } else {
                        minOf(95, 5 + fileCount / 150)
                    }
                    if (pct != lastReportedPct || fileCount % 600 == 0) {
                        lastReportedPct = pct
                        onProgress(Progress(pct, fileCount, "Extracting Kali Linux Kali Rolling ($fileCount files)..."))
                    }
                }
            }
        }

        // Resolve deferred hardlinks
        for ((targetRel, linkFile) in deferredHardLinks) {
            val targetFile = File(rootfsDir, targetRel)
            if (targetFile.exists()) {
                NativePty.hardlinkOrSymlink(targetFile.absolutePath, linkFile.absolutePath)
            }
        }

        // Restore exact directory permissions in reverse (deepest first)
        for (i in deferredDirModes.indices.reversed()) {
            val (dir, mode) = deferredDirModes[i]
            if (mode != 0) {
                NativePty.chmodPath(dir.absolutePath, mode)
            }
        }

        onProgress(Progress(98, fileCount, "Configuring Kali Linux environment ($fileCount files)..."))
    }

    private fun finalizeInstallation() {
        File(rootfsDir, "tmp").apply {
            mkdirs()
            NativePty.chmodPath(absolutePath, 0x3FF) // 01777
        }
        File(rootfsDir, "var/tmp").apply {
            mkdirs()
            NativePty.chmodPath(absolutePath, 0x3FF)
        }
        File(rootfsDir, "dev").mkdirs()
        File(rootfsDir, "proc").mkdirs()
        File(rootfsDir, "sys").mkdirs()
        File(rootfsDir, "sdcard").mkdirs()
        File(rootfsDir, "mnt/sdcard").mkdirs()
        File(rootfsDir, "root").mkdirs()

        prootTmpDir.mkdirs()
        NativePty.chmodPath(prootTmpDir.absolutePath, 0x1FF) // 0777
        procFakeDir.mkdirs()

        markerFile.writeText("kali-rolling-12:${detectDeviceAbi()}:${System.currentTimeMillis()}\n")
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        @Volatile
        var bytesRead: Long = 0
            private set

        override fun read(): Int {
            val b = super.read()
            if (b != -1) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) bytesRead += n
            return n
        }
    }

    companion object {
        private const val TAG = "DebianInstaller"

        fun sanitizeTarPath(raw: String): String? {
            var p = raw.replace('\\', '/')
            while (p.startsWith("./")) p = p.substring(2)
            while (p.startsWith("/")) p = p.substring(1)
            if (p.endsWith("/")) p = p.dropLast(1)
            if (p.isEmpty() || p == ".") return ""
            val segments = p.split('/')
            for (seg in segments) {
                if (seg == "..") return null // Reject path traversal
            }
            return p
        }

        fun isSymlink(file: File): Boolean {
            return try {
                val st = Os.lstat(file.absolutePath)
                OsConstants.S_ISLNK(st.st_mode)
            } catch (_: Throwable) {
                false
            }
        }

        fun deleteTreeSafely(target: File) {
            val st = try {
                Os.lstat(target.absolutePath)
            } catch (_: Throwable) {
                target.delete()
                return
            }
            // CRITICAL: never recurse into symlinks!
            if (OsConstants.S_ISLNK(st.st_mode)) {
                target.delete()
                return
            }
            if (OsConstants.S_ISDIR(st.st_mode)) {
                // Ensure owner can list & unlink read-only Kali Linux dirs before deleting
                NativePty.chmodPath(target.absolutePath, 0x1C0) // 0700
                target.listFiles()?.forEach { child ->
                    deleteTreeSafely(child)
                }
            }
            target.delete()
        }

        fun computeTreeSizeBytes(dir: File): Long {
            var total = 0L
            fun walk(f: File) {
                val st = try {
                    Os.lstat(f.absolutePath)
                } catch (_: Throwable) {
                    return
                }
                if (OsConstants.S_ISLNK(st.st_mode)) return
                if (OsConstants.S_ISREG(st.st_mode)) {
                    total += st.st_size
                } else if (OsConstants.S_ISDIR(st.st_mode)) {
                    f.listFiles()?.forEach { walk(it) }
                }
            }
            walk(dir)
            return total
        }

        fun formatSize(bytes: Long): String {
            return when {
                bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
                bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
                bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
                else -> "$bytes B"
            }
        }
    }
}
