package com.kaliterm.app.core

/**
 * JNI bridge to native libkaliterm_pty.so providing POSIX PTY management,
 * subprocess spawning, TIOCSWINSZ resize, process-group signaling, and POSIX fs primitives.
 */
object NativePty {
    init {
        System.loadLibrary("kaliterm_pty")
    }

    external fun createSubprocess(
        cmd: String,
        cwd: String,
        args: Array<String>,
        envVars: Array<String>,
        processIdOut: IntArray,
        rows: Int,
        cols: Int
    ): Int

    external fun setPtyWindowSize(
        fd: Int,
        rows: Int,
        cols: Int,
        cellWidth: Int,
        cellHeight: Int
    )

    external fun waitFor(pid: Int): Int

    external fun killProcessGroup(pid: Int, sig: Int): Int

    external fun closeFd(fd: Int)

    external fun chmodPath(path: String, mode: Int): Int

    external fun symlinkPath(target: String, linkPath: String): Int

    external fun hardlinkOrSymlink(target: String, linkPath: String): Int
}
