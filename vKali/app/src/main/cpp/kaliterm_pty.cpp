#include <jni.h>
#include <android/log.h>

#include <cerrno>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <fcntl.h>
#include <string>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>
#include <vector>

#define LOG_TAG "KaliTermPty"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

std::string jstringToString(JNIEnv* env, jstring jstr) {
    if (!jstr) return "";
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (!chars) return "";
    std::string result(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return result;
}

std::vector<std::string> jstringArrayToVector(JNIEnv* env, jobjectArray arr) {
    std::vector<std::string> out;
    if (!arr) return out;
    jsize len = env->GetArrayLength(arr);
    out.reserve(static_cast<size_t>(len));
    for (jsize i = 0; i < len; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(arr, i));
        out.push_back(jstringToString(env, item));
        if (item) env->DeleteLocalRef(item);
    }
    return out;
}

void closeInheritedFdsAbove2() {
    DIR* dir = opendir("/proc/self/fd");
    if (dir) {
        int dirFd = dirfd(dir);
        struct dirent* entry;
        while ((entry = readdir(dir)) != nullptr) {
            if (entry->d_name[0] == '.') continue;
            char* end = nullptr;
            long fd = strtol(entry->d_name, &end, 10);
            if (end && *end == '\0' && fd > 2 && fd != dirFd) {
                close(static_cast<int>(fd));
            }
        }
        closedir(dir);
    } else {
        long maxFd = sysconf(_SC_OPEN_MAX);
        if (maxFd < 0 || maxFd > 4096) maxFd = 1024;
        for (int fd = 3; fd < static_cast<int>(maxFd); ++fd) {
            close(fd);
        }
    }
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_kaliterm_app_core_NativePty_createSubprocess(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jCmd,
    jstring jCwd,
    jobjectArray jArgs,
    jobjectArray jEnvVars,
    jintArray jProcessIdOut,
    jint rows,
    jint cols
) {
    std::string cmd = jstringToString(env, jCmd);
    std::string cwd = jstringToString(env, jCwd);
    std::vector<std::string> args = jstringArrayToVector(env, jArgs);
    std::vector<std::string> envVars = jstringArrayToVector(env, jEnvVars);

    int ptm = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (ptm < 0) {
        LOGE("open(/dev/ptmx) failed: %s", strerror(errno));
        return -1;
    }

    if (grantpt(ptm) != 0 || unlockpt(ptm) != 0) {
        LOGE("grantpt/unlockpt failed: %s", strerror(errno));
        close(ptm);
        return -1;
    }

    char ptsName[256];
    if (ptsname_r(ptm, ptsName, sizeof(ptsName)) != 0) {
        LOGE("ptsname_r failed: %s", strerror(errno));
        close(ptm);
        return -1;
    }

    // Configure UTF-8 mode and proper terminal defaults (DEL backspace, echo, canonical)
    struct termios tios {};
    if (tcgetattr(ptm, &tios) == 0) {
        tios.c_iflag |= IUTF8;
        tios.c_iflag &= ~(IXON | IXOFF);
        tios.c_cc[VERASE] = 0x7f; // DEL for Backspace (xterm standard)
        tcsetattr(ptm, TCSANOW, &tios);
    }

    struct winsize sz {};
    sz.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    sz.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);
    ioctl(ptm, TIOCSWINSZ, &sz);

    // Prepare null-terminated argv and envp arrays BEFORE fork() so child is async-signal-safe
    std::vector<char*> argv;
    argv.reserve(args.size() + 1);
    for (auto& a : args) {
        argv.push_back(const_cast<char*>(a.c_str()));
    }
    argv.push_back(nullptr);

    std::vector<char*> envp;
    envp.reserve(envVars.size() + 1);
    for (auto& e : envVars) {
        envp.push_back(const_cast<char*>(e.c_str()));
    }
    envp.push_back(nullptr);

    pid_t pid = fork();
    if (pid < 0) {
        LOGE("fork() failed: %s", strerror(errno));
        close(ptm);
        return -1;
    }

    if (pid == 0) {
        // Child process: reset signal mask & default handlers
        sigset_t signals;
        sigemptyset(&signals);
        sigprocmask(SIG_SETMASK, &signals, nullptr);

        signal(SIGCHLD, SIG_DFL);
        signal(SIGHUP, SIG_DFL);
        signal(SIGINT, SIG_DFL);
        signal(SIGQUIT, SIG_DFL);
        signal(SIGPIPE, SIG_DFL);
        signal(SIGTERM, SIG_DFL);
        signal(SIGTSTP, SIG_DFL);
        signal(SIGTTIN, SIG_DFL);
        signal(SIGTTOU, SIG_DFL);

        setsid();

        int pts = open(ptsName, O_RDWR);
        if (pts < 0) {
            _exit(126);
        }

        ioctl(pts, TIOCSCTTY, 0);

        struct termios childTios {};
        if (tcgetattr(pts, &childTios) == 0) {
            childTios.c_iflag |= IUTF8;
            childTios.c_cc[VERASE] = 0x7f;
            tcsetattr(pts, TCSANOW, &childTios);
        }

        dup2(pts, STDIN_FILENO);
        dup2(pts, STDOUT_FILENO);
        dup2(pts, STDERR_FILENO);

        if (pts > STDERR_FILENO) close(pts);
        close(ptm);
        closeInheritedFdsAbove2();

        if (!cwd.empty()) {
            if (chdir(cwd.c_str()) != 0) {
                // Non-fatal fallback
            }
        }

        execve(cmd.c_str(), argv.data(), envp.data());

        // Execve failed: report directly to PTY so user sees clear error
        dprintf(STDERR_FILENO, "\r\n[KaliTerm] execve(%s) failed: %s (errno=%d)\r\n",
                cmd.c_str(), strerror(errno), errno);
        _exit(127);
    }

    if (jProcessIdOut && env->GetArrayLength(jProcessIdOut) >= 1) {
        jint pidVal = static_cast<jint>(pid);
        env->SetIntArrayRegion(jProcessIdOut, 0, 1, &pidVal);
    }

    LOGI("Spawned PTY subprocess pid=%d cmd=%s pts=%s", static_cast<int>(pid), cmd.c_str(), ptsName);
    return ptm;
}

extern "C" JNIEXPORT void JNICALL
Java_com_kaliterm_app_core_NativePty_setPtyWindowSize(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint fd,
    jint rows,
    jint cols,
    jint cellWidth,
    jint cellHeight
) {
    if (fd < 0) return;
    struct winsize sz {};
    sz.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    sz.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);
    sz.ws_xpixel = static_cast<unsigned short>(cols * (cellWidth > 0 ? cellWidth : 0));
    sz.ws_ypixel = static_cast<unsigned short>(rows * (cellHeight > 0 ? cellHeight : 0));
    ioctl(fd, TIOCSWINSZ, &sz);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_kaliterm_app_core_NativePty_waitFor(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint pid
) {
    if (pid <= 0) return -1;
    int status = 0;
    while (true) {
        pid_t r = waitpid(static_cast<pid_t>(pid), &status, 0);
        if (r < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        break;
    }
    if (WIFEXITED(status)) {
        return WEXITSTATUS(status);
    }
    if (WIFSIGNALED(status)) {
        return -WTERMSIG(status);
    }
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_kaliterm_app_core_NativePty_killProcessGroup(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint pid,
    jint sig
) {
    if (pid <= 0) return -1;
    int r1 = kill(-static_cast<pid_t>(pid), sig);
    int r2 = kill(static_cast<pid_t>(pid), sig);
    return (r1 == 0 || r2 == 0) ? 0 : -errno;
}

extern "C" JNIEXPORT void JNICALL
Java_com_kaliterm_app_core_NativePty_closeFd(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint fd
) {
    if (fd >= 0) {
        close(fd);
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_kaliterm_app_core_NativePty_chmodPath(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jPath,
    jint mode
) {
    std::string path = jstringToString(env, jPath);
    if (chmod(path.c_str(), static_cast<mode_t>(mode)) == 0) {
        return 0;
    }
    return -errno;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_kaliterm_app_core_NativePty_symlinkPath(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jTarget,
    jstring jLinkPath
) {
    std::string target = jstringToString(env, jTarget);
    std::string linkPath = jstringToString(env, jLinkPath);
    unlink(linkPath.c_str());
    if (symlink(target.c_str(), linkPath.c_str()) == 0) {
        return 0;
    }
    return -errno;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_kaliterm_app_core_NativePty_hardlinkOrSymlink(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jTarget,
    jstring jLinkPath
) {
    std::string target = jstringToString(env, jTarget);
    std::string linkPath = jstringToString(env, jLinkPath);
    unlink(linkPath.c_str());
    if (link(target.c_str(), linkPath.c_str()) == 0) {
        return 0;
    }
    // Fallback to symlink (matches PRoot --link2symlink semantics on Android filesystems)
    if (symlink(target.c_str(), linkPath.c_str()) == 0) {
        return 0;
    }
    return -errno;
}
