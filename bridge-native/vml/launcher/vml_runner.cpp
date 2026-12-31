/*
 * VeiMind ART-side JVM launcher & IPC daemon (libvmlrunner.so).
 *
 * Loaded ONLY by Android Runtime (ART) inside the isolated :game process.
 * Responsibilities:
 *  - Create shared mmap page and AF_UNIX socketpair bridging ART and HotSpot.
 *  - Manage ANativeWindow pointers coming from Android SurfaceHolder callbacks.
 *  - dlopen() the bionic OpenJDK runtime and start it via JNI_CreateJavaVM.
 *  - Invoke GameBootstrap.main(String[]) on a dedicated native thread.
 *  - Capture JVM stdout/stderr into <dataDir>/vm_stdout.log and stream to ART.
 *  - Relay HotSpot requests (open URL, IME, clipboard, status) back to ART callbacks.
 */
#include <jni.h>
#include <pthread.h>
#include <poll.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/socket.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <dlfcn.h>
#include <errno.h>
#include <signal.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>

#include <string>
#include <vector>
#include <atomic>
#include <string.h>
#include <dirent.h>
#include <sys/time.h>

#include "vml_shared.h"
#include "jni_utf8.h"

#define LOG_TAG "VML-VmRunner"

namespace {

struct Session {
    VmlSharedState *shm = nullptr;
    int artFd = -1;
    int vmFd = -1;
    pthread_mutex_t writeMutex = PTHREAD_MUTEX_INITIALIZER;
    std::atomic<bool> closed{false};
    std::atomic<bool> jvmStarted{false};
    std::vector<ANativeWindow *> windowRefs;
    std::string lastDataDir;
};

static Session *g_session = nullptr;
static JavaVM *g_artVm = nullptr;
static jobject g_listener = nullptr;
static jmethodID g_onLogMethod = nullptr;
static jmethodID g_onEventMethod = nullptr;

void mkdir_p(const std::string &path) {
    if (path.empty()) return;
    std::string cur;
    cur.reserve(path.size());
    size_t i = 0;
    if (path[0] == '/') { cur.push_back('/'); i = 1; }
    for (; i <= path.size(); ++i) {
        if (i == path.size() || path[i] == '/') {
            if (!cur.empty() && cur.back() != '/') mkdir(cur.c_str(), 0755);
            if (i < path.size()) cur.push_back('/');
        } else {
            cur.push_back(path[i]);
        }
    }
}

JNIEnv *attachArtThread(bool &attachedHere) {
    attachedHere = false;
    if (!g_artVm) return nullptr;
    JNIEnv *env = nullptr;
    if (g_artVm->GetEnv((void **)&env, JNI_VERSION_1_6) == JNI_OK) return env;
    if (g_artVm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
        attachedHere = true;
        return env;
    }
    return nullptr;
}

void detachArtThread(bool attachedHere) {
    if (attachedHere && g_artVm) g_artVm->DetachCurrentThread();
}

void callArtEvent(const char *type, const std::string &message) {
    bool attached = false;
    JNIEnv *env = attachArtThread(attached);
    if (!env) return;
    jobject listener = g_listener;
    jmethodID mid = g_onEventMethod;
    if (listener && mid) {
        jstring jtype = env->NewStringUTF(type);
        jstring jmsg = utf8ToJstring(env, message.c_str(), message.size());
        env->CallVoidMethod(listener, mid, jtype, jmsg);
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(jtype);
        env->DeleteLocalRef(jmsg);
    }
    detachArtThread(attached);
}

void callArtLog(const std::string &text) {
    bool attached = false;
    JNIEnv *env = attachArtThread(attached);
    if (!env) return;
    jobject listener = g_listener;
    jmethodID mid = g_onLogMethod;
    if (listener && mid) {
        jstring jline = utf8ToJstring(env, text.c_str(), text.size());
        env->CallVoidMethod(listener, mid, jline);
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(jline);
    }
    detachArtThread(attached);
}

bool write_full_fd(int fd, const void *buf, size_t n) {
    const char *p = (const char *)buf;
    size_t off = 0;
    while (off < n) {
        ssize_t r = send(fd, p + off, n - off, MSG_NOSIGNAL);
        if (r < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (r == 0) return false;
        off += (size_t)r;
    }
    return true;
}

bool read_full_fd(int fd, void *buf, size_t n) {
    char *p = (char *)buf;
    size_t off = 0;
    while (off < n) {
        ssize_t r = read(fd, p + off, n - off);
        if (r < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (r == 0) return false;
        off += (size_t)r;
    }
    return true;
}

void send_input_msg(int type, const int32_t *args, const char *payload, int payloadLen) {
    Session *s = g_session;
    if (!s || s->closed.load()) return;
    VmlMsg m{};
    m.type = type;
    m.len = payloadLen;
    if (args) {
        for (int i = 0; i < 6; ++i) m.args[i] = args[i];
    }
    pthread_mutex_lock(&s->writeMutex);
    write_full_fd(s->artFd, &m, sizeof(m));
    if (payloadLen > 0 && payload) write_full_fd(s->artFd, payload, (size_t)payloadLen);
    pthread_mutex_unlock(&s->writeMutex);
}

void update_shm_clipboard(const std::string &text) {
    if (!g_session || !g_session->shm) return;
    VmlSharedState *shm = g_session->shm;
    size_t len = text.size();
    if (len >= VML_CLIPBOARD_MAX) len = VML_CLIPBOARD_MAX - 1;
    vml_seqlock_write_begin(&shm->clipboardSeq);
    if (len > 0) memcpy(shm->clipboard, text.data(), len);
    shm->clipboard[len] = '\0';
    __atomic_store_n(&shm->clipboardLen, (uint32_t)len, __ATOMIC_RELAXED);
    vml_seqlock_write_end(&shm->clipboardSeq);
}

void *art_bridge_reader_thread(void *) {
    while (g_session && !g_session->closed.load()) {
        int fd = g_session->artFd;
        if (fd < 0) break;

        struct pollfd pfd{};
        pfd.fd = fd;
        pfd.events = POLLIN;
        int pr = poll(&pfd, 1, 500);
        if (pr < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (pr == 0) continue;
        if (!(pfd.revents & (POLLIN | POLLHUP | POLLERR))) continue;

        VmlMsg msg{};
        if (!read_full_fd(fd, &msg, sizeof(msg))) break;
        if (msg.len < 0 || msg.len > VML_MAX_MSG_PAYLOAD) break;
        std::string payload((size_t)msg.len, '\0');
        if (msg.len > 0 && !read_full_fd(fd, payload.data(), (size_t)msg.len)) break;

        switch (msg.type) {
            case VML_MSG_OPEN_URL:
                callArtEvent("openUrl", payload);
                break;
            case VML_MSG_OPEN_FOLDER:
                callArtEvent("openFolder", payload);
                break;
            case VML_MSG_IME_SHOW:
                callArtEvent("imeShow", "");
                break;
            case VML_MSG_IME_HIDE:
                callArtEvent("imeHide", "");
                break;
            case VML_MSG_SET_CLIPBOARD:
                callArtEvent("setClipboard", payload);
                break;
            case VML_MSG_STATUS_TEXT:
                callArtEvent("status", payload);
                break;
            case VML_MSG_GAME_EXITING:
                callArtEvent("exiting", "");
                break;
            default:
                break;
        }
    }
    return nullptr;
}

std::atomic<bool> g_pump_done{false};

void *vm_log_pump_thread(void *arg) {
    // arg: pointer to heap-allocated pair<int, int> (readFd, logFdOwned)
    int readFd = -1;
    int logFd = -1;
    if (arg) {
        int *pair = static_cast<int *>(arg);
        readFd = pair[0];
        logFd = pair[1];
        delete[] pair;
    }

    std::string lineBuf;
    lineBuf.reserve(2048);
    char buf[4096];
    while (true) {
        ssize_t r = read(readFd, buf, sizeof(buf));
        if (r < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (r == 0) break;

        // 1) Immediately persist to vm_stdout.log so sudden native crashes lose nothing already read.
        if (logFd >= 0) {
            ssize_t off = 0;
            while (off < r) {
                ssize_t w = write(logFd, buf + off, static_cast<size_t>(r - off));
                if (w <= 0) {
                    if (w < 0 && errno == EINTR) continue;
                    break;
                }
                off += w;
            }
        }

        // 2) Write to logcat with WARN level immediately so filtered LogHound exports include JVM logs.
        std::string logChunk(buf, static_cast<size_t>(r));
        for (char &ch : logChunk) { if (ch == '\0') ch = ' '; }
        __android_log_write(ANDROID_LOG_WARN, "VML-JVM", logChunk.c_str());

        // 3) Stream to Compose HUD in reasonably small newline batches.
        lineBuf.append(buf, static_cast<size_t>(r));
        if (lineBuf.size() >= 1024 || lineBuf.find('\n') != std::string::npos) {
            callArtLog(lineBuf);
            lineBuf.clear();
        }
    }
    if (!lineBuf.empty()) {
        callArtLog(lineBuf);
    }
    if (logFd >= 0) {
        fsync(logFd);
        close(logFd);
    }
    close(readFd);
    g_pump_done.store(true);
    return nullptr;
}

// Locate the newest hs_err_pid*.log written by HotSpot VMError handler and build a readable summary.
std::string collectJvmCrashSummary(const std::string &dataDir, const std::string &vmStdoutPath) {
    std::string out;
    std::string newestHsErr;
    long newestMtime = 0;

    DIR *dir = opendir(dataDir.c_str());
    if (dir) {
        struct dirent *ent;
        while ((ent = readdir(dir)) != nullptr) {
            std::string name(ent->d_name);
            if (name.rfind("hs_err_pid", 0) == 0 && name.size() > 4 && name.substr(name.size() - 4) == ".log") {
                std::string full = dataDir + "/" + name;
                struct stat st{};
                if (stat(full.c_str(), &st) == 0 && st.st_mtime >= newestMtime) {
                    newestMtime = st.st_mtime;
                    newestHsErr = full;
                }
            }
        }
        closedir(dir);
    }

    if (!newestHsErr.empty()) {
        FILE *fp = fopen(newestHsErr.c_str(), "r");
        if (fp) {
            std::string fullText;
            char buf[2048];
            size_t n;
            while ((n = fread(buf, 1, sizeof(buf), fp)) > 0 && fullText.size() < 256 * 1024) {
                fullText.append(buf, n);
            }
            fclose(fp);

            out += "[HotSpot Crash Report] " + newestHsErr + "\n";
            // Extract first ~35 lines (contains signal, pid, problematic frame, so library)
            size_t pos = 0;
            int lines = 0;
            while (pos < fullText.size() && lines < 35) {
                size_t nl = fullText.find('\n', pos);
                std::string line = (nl == std::string::npos) ? fullText.substr(pos) : fullText.substr(pos, nl - pos);
                out += line + "\n";
                if (nl == std::string::npos) break;
                pos = nl + 1;
                lines++;
            }
            // Also extract the native stack frames section snippet
            size_t framesIdx = fullText.find("Native frames:");
            if (framesIdx != std::string::npos) {
                out += "\n--- Native frames ---\n" + fullText.substr(framesIdx, 1500) + "\n";
            }
            __android_log_print(ANDROID_LOG_ERROR, "VML-Crash", "%s", out.c_str());

            // Save summary into crashes/ directory for easy export from launcher
            mkdir_p((dataDir + "/crashes").c_str());
            FILE *sumFp = fopen((dataDir + "/crashes/vml-native-crash-latest.txt").c_str(), "w");
            if (sumFp) {
                fwrite(out.data(), 1, out.size(), sumFp);
                fclose(sumFp);
            }
        }
    } else {
        // No hs_err: append tail of vm_stdout.log so Java/native errors are visible
        FILE *fp = fopen(vmStdoutPath.c_str(), "rb");
        if (fp) {
            fseek(fp, 0, SEEK_END);
            long sz = ftell(fp);
            long start = sz > 60000 ? sz - 60000 : 0;
            fseek(fp, start, SEEK_SET);
            std::string tail;
            char buf[2048];
            size_t n;
            while ((n = fread(buf, 1, sizeof(buf), fp)) > 0 && tail.size() < 90000) {
                tail.append(buf, n);
            }
            fclose(fp);
            // Take last 80 lines
            std::vector<std::string> linesVec;
            size_t pos = 0;
            while (pos <= tail.size()) {
                size_t nl = tail.find('\n', pos);
                std::string ln = (nl == std::string::npos) ? tail.substr(pos) : tail.substr(pos, nl - pos);
                if (!ln.empty()) linesVec.push_back(ln);
                if (nl == std::string::npos) break;
                pos = nl + 1;
            }
            out += "[Last JVM output (vm_stdout.log tail)]\n";
            size_t from = linesVec.size() > 80 ? linesVec.size() - 80 : 0;
            for (size_t i = from; i < linesVec.size(); ++i) out += linesVec[i] + "\n";
        }
    }
    return out;
}

struct JvmThreadArgs {
    std::string jreHome;
    std::string libJvmPath;
    std::string classpath;
    std::string dataDir;
    std::string tmpDir;
    std::string nativeLibDir;
    int minHeapMb;
    int maxHeapMb;
    std::vector<std::string> extraJvmArgs;
    std::vector<std::string> gameArgs;
    std::string localeLang = "en";
    std::string localeCountry = "US";
};

void *jvm_main_thread(void *raw) {
    JvmThreadArgs cfg = *static_cast<JvmThreadArgs *>(raw);
    delete static_cast<JvmThreadArgs *>(raw);

    // Redirect stdout/stderr into a pipe BEFORE loading HotSpot so all C/JVM writes are captured.
    fflush(stdout);
    fflush(stderr);
    int savedOut = dup(STDOUT_FILENO);
    int savedErr = dup(STDERR_FILENO);
    int logPipe[2];
    pthread_t pumpTid;
    bool pumpStarted = false;
    std::string vmStdoutPath = cfg.dataDir + "/vm_stdout.log";

    mkdir_p(cfg.dataDir.c_str());
    mkdir_p(cfg.tmpDir.c_str());
    std::string xdgDir = cfg.dataDir + "/.local/share";
    mkdir_p(xdgDir.c_str());
    mkdir_p((cfg.dataDir + "/crashes").c_str());

    int logFileFd = open(vmStdoutPath.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (pipe(logPipe) == 0) {
        int *pair = new int[2]{logPipe[0], logFileFd};
        if (pthread_create(&pumpTid, nullptr, vm_log_pump_thread, pair) == 0) {
            pumpStarted = true;
            dup2(logPipe[1], STDOUT_FILENO);
            dup2(logPipe[1], STDERR_FILENO);
            close(logPipe[1]);
        } else {
            delete[] pair;
            close(logPipe[0]);
            close(logPipe[1]);
            logPipe[1] = -1;
            if (logFileFd >= 0) close(logFileFd);
        }
    }

    auto logErrBoth = [](const std::string &msg) {
        fprintf(stderr, "%s\n", msg.c_str());
        fflush(stderr);
        __android_log_print(ANDROID_LOG_ERROR, "VML-VmRunner", "%s", msg.c_str());
    };

    auto failEarly = [&](const std::string &msg, const char *codeStr) {
        logErrBoth(msg);
        fflush(stdout);
        fflush(stderr);
        if (logPipe[1] >= 0) {
            dup2(savedOut, STDOUT_FILENO);
            dup2(savedErr, STDERR_FILENO);
            close(logPipe[1]);
            if (pumpStarted) pthread_join(pumpTid, nullptr);
        }
        if (savedOut >= 0) close(savedOut);
        if (savedErr >= 0) close(savedErr);
        callArtEvent("error", msg);
        callArtEvent("exit", codeStr);
        return static_cast<void *>(nullptr);
    };

    // Ensure all POSIX environment variables are set BEFORE HotSpot/JLI caches env.
    setenv("JAVA_HOME", cfg.jreHome.c_str(), 1);
    setenv("HOME", cfg.dataDir.c_str(), 1);
    setenv("TMPDIR", cfg.tmpDir.c_str(), 1);
    setenv("XDG_DATA_HOME", xdgDir.c_str(), 1);
    setenv("MINDUSTRY_DATA_DIR", cfg.dataDir.c_str(), 1);
    setenv("ANDROID_DATA", "/data", 1);
    setenv("USER", "veimind", 1);
    setenv("LOGNAME", "veimind", 1);

    std::string oldPath = getenv("PATH") ? getenv("PATH") : "/system/bin:/system/xbin";
    setenv("PATH", (cfg.jreHome + "/bin:" + oldPath).c_str(), 1);
    std::string ldPath = cfg.jreHome + "/lib/server:" + cfg.jreHome + "/lib:" + cfg.nativeLibDir +
                         ":/system/lib64:/system/lib:/vendor/lib64:/vendor/lib";
    setenv("LD_LIBRARY_PATH", ldPath.c_str(), 1);
    chdir(cfg.dataDir.c_str());

    // Provide a writable resolv.conf for Java InetAddress (Android has no /etc/resolv.conf).
    std::string resolvPath = cfg.dataDir + "/.local/resolv.conf";
    FILE *rf = fopen(resolvPath.c_str(), "w");
    if (rf) {
        fputs("nameserver 223.5.5.5\nnameserver 119.29.29.29\nnameserver 8.8.8.8\nnameserver 1.1.1.1\n", rf);
        fclose(rf);
    }

    // Preload JRE shared libraries with RTLD_LAZY | RTLD_GLOBAL (Zalith/Pojav approach).
    // CRITICAL: NEVER preload libjsig.so - it interposes sigaction and corrupts ART/HotSpot signal chains.
    std::string jliRel = "lib/libjli.so";
    if (access((cfg.jreHome + "/" + jliRel).c_str(), F_OK) != 0) {
        if (access((cfg.jreHome + "/lib/jli/libjli.so").c_str(), F_OK) == 0) jliRel = "lib/jli/libjli.so";
    }
    std::string jliFull = cfg.jreHome + "/" + jliRel;
    std::string jvmFull = cfg.jreHome + "/lib/server/libjvm.so";

    void *jliHandle = dlopen(jliFull.c_str(), RTLD_LAZY | RTLD_GLOBAL);
    if (!jliHandle) {
        const char *err = dlerror();
        return failEarly(std::string("Failed to load libjli.so: ") + (err ? err : "unknown"), "-2");
    }
    void *jvmHandle = dlopen(jvmFull.c_str(), RTLD_LAZY | RTLD_GLOBAL);
    if (!jvmHandle) {
        const char *err = dlerror();
        return failEarly(std::string("Failed to load libjvm.so: ") + (err ? err : "unknown"), "-2");
    }

    const char *optionalLibs[] = {
        "lib/libverify.so", "lib/libjava.so", "lib/libzip.so",
        "lib/libjimage.so", "lib/libnet.so", "lib/libnio.so"
    };
    for (size_t i = 0; i < sizeof(optionalLibs) / sizeof(optionalLibs[0]); ++i) {
        std::string full = cfg.jreHome + "/" + optionalLibs[i];
        if (access(full.c_str(), F_OK) == 0) {
            void *h = dlopen(full.c_str(), RTLD_LAZY | RTLD_GLOBAL);
            if (!h) {
                const char *err = dlerror();
                __android_log_print(ANDROID_LOG_WARN, "VML-VmRunner", "Optional pre-dlopen failed for %s: %s",
                                    optionalLibs[i], err ? err : "unknown");
            }
        }
    }

    typedef int (*JLILaunchFn)(int argc, char **argv,
                               int jargc, const char **jargv,
                               int appclassc, const char **appclassv,
                               const char *fullversion, const char *dotversion,
                               const char *pname, const char *lname,
                               jboolean javaargs, jboolean cpwildcard,
                               jboolean javaw, jint ergo);
    JLILaunchFn jliLaunch = reinterpret_cast<JLILaunchFn>(dlsym(jliHandle, "JLI_Launch"));
    if (!jliLaunch) {
        return failEarly("Symbol JLI_Launch not found in " + jliFull, "-3");
    }

    // Clear ART signal handlers (sigchain / FaultManager) before HotSpot installs its own handlers,
    // preventing HotSpot from chaining SIGSEGV into ART's runtime (which aborts on non-ART threads).
    // Android libsigchain natively chains ART and HotSpot SIGSEGV handlers when HotSpot calls sigaction:
    // HotSpot's handler is prepended and delegates unknown non-Java faults to ART's handler.
    // Wiping ART's handlers for all signals breaks ART threads; instead only isolate SIGQUIT
    // (avoid ART Signal Catcher stealing JVM thread dumps) and ignore SIGPIPE.
    struct sigaction clean_sa;
    memset(&clean_sa, 0, sizeof(clean_sa));
    clean_sa.sa_flags = 0;
    sigemptyset(&clean_sa.sa_mask);
    clean_sa.sa_handler = SIG_DFL;
    sigaction(SIGQUIT, &clean_sa, nullptr);
    clean_sa.sa_handler = SIG_IGN;
    sigaction(SIGPIPE, &clean_sa, nullptr);

    std::vector<std::string> argsStorage;
    argsStorage.reserve(128);
    auto addArg = [&](const std::string &s) { argsStorage.push_back(s); };

    // argv[0] must end with "/java" (absolute path) so Mojo JRE's SetExecname derives java.home correctly.
    addArg(cfg.jreHome + "/bin/java");

    if (cfg.minHeapMb > 0) addArg("-Xms" + std::to_string(cfg.minHeapMb) + "m");
    addArg("-Xmx" + std::to_string(cfg.maxHeapMb > 0 ? cfg.maxHeapMb : 1024) + "m");
    addArg("-Xss2m");
    addArg("-XX:MaxMetaspaceSize=384m");
    addArg("-XX:ReservedCodeCacheSize=64m");
    addArg("-XX:-UsePerfData");
    addArg("-XX:-UseContainerSupport");
    long cpuCount = sysconf(_SC_NPROCESSORS_ONLN);
    if (cpuCount <= 0) cpuCount = 4;
    addArg("-XX:ActiveProcessorCount=" + std::to_string(cpuCount));

    addArg("-Djava.home=" + cfg.jreHome);
    addArg("-Djava.library.path=" + cfg.jreHome + "/lib/server:" + cfg.jreHome + "/lib:" + cfg.nativeLibDir);
    addArg("-Djava.io.tmpdir=" + cfg.tmpDir);
    addArg("-Duser.home=" + cfg.dataDir);
    addArg("-Duser.dir=" + cfg.dataDir);
    addArg("-Duser.language=" + (cfg.localeLang.empty() ? "en" : cfg.localeLang));
    addArg("-Duser.country=" + (cfg.localeCountry.empty() ? "US" : cfg.localeCountry));
    addArg("-Dfile.encoding=UTF-8");
    addArg("-Dsun.jnu.encoding=UTF-8");
    addArg("-Djava.awt.headless=true");
    addArg("-Dnodiscord=true");
    addArg("-Djdk.lang.Process.launchMechanism=FORK");
    addArg("-Dext.net.resolvPath=" + resolvPath);
    addArg("-Dmindustry.data.dir=" + cfg.dataDir);
    addArg("-Dvml.nativelib=" + cfg.nativeLibDir);

    char numBuf[64];
    if (g_session && g_session->shm) {
        snprintf(numBuf, sizeof(numBuf), "0x%llx", static_cast<unsigned long long>(reinterpret_cast<uintptr_t>(g_session->shm)));
        addArg(std::string("-Dvml.shm=") + numBuf);
    }
    if (g_session) {
        snprintf(numBuf, sizeof(numBuf), "%d", g_session->vmFd);
        addArg(std::string("-Dvml.sock=") + numBuf);
    }

    addArg("--add-opens=java.base/java.nio=ALL-UNNAMED");
    addArg("--add-opens=java.base/java.lang=ALL-UNNAMED");
    addArg("--add-opens=java.base/sun.nio.ch=ALL-UNNAMED");
    addArg("--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED");

    // Extra user JVM args (strip -cp/-classpath/-jar so main class selection stays deterministic)
    for (size_t i = 0; i < cfg.extraJvmArgs.size(); ++i) {
        const std::string &a = cfg.extraJvmArgs[i];
        if (a.empty()) continue;
        if (a == "-cp" || a == "-classpath" || a == "--class-path" || a == "-jar") {
            ++i; // skip its value token too
            continue;
        }
        addArg(a);
    }

    addArg("-cp");
    addArg(cfg.classpath);
    addArg("io.github.veibai.vml.bridge.GameBootstrap");
    for (const auto &ga : cfg.gameArgs) addArg(ga);

    std::vector<char *> argv(argsStorage.size());
    for (size_t i = 0; i < argsStorage.size(); ++i) {
        argv[i] = const_cast<char *>(argsStorage[i].c_str());
    }

    callArtEvent("jvm_starting", cfg.jreHome);
    fprintf(stdout, "[VeiMind] Launching via JLI_Launch (argc=%zu, java.home=%s)\n", argsStorage.size(), cfg.jreHome.c_str());
    for (size_t i = 0; i < argsStorage.size(); ++i) {
        fprintf(stdout, "  arg[%zu] = %s\n", i, argsStorage[i].c_str());
    }
    fflush(stdout);
    __android_log_print(ANDROID_LOG_WARN, "VML-VmRunner", "Calling JLI_Launch with %zu args", argsStorage.size());

    int jliRc = jliLaunch(static_cast<int>(argsStorage.size()), argv.data(),
                          0, nullptr, 0, nullptr,
                          "21", "21", "java", "openjdk",
                          JNI_FALSE, JNI_TRUE, JNI_FALSE, 0);

    fflush(stdout);
    fflush(stderr);
    __android_log_print(ANDROID_LOG_WARN, "VML-VmRunner", "JLI_Launch returned exit code %d", jliRc);

    // Restore stdout/stderr and wait for log pump to flush everything to vm_stdout.log
    if (savedOut >= 0) dup2(savedOut, STDOUT_FILENO);
    if (savedErr >= 0) dup2(savedErr, STDERR_FILENO);
    if (logPipe[1] >= 0) close(logPipe[1]);
    if (pumpStarted) pthread_join(pumpTid, nullptr);
    if (savedOut >= 0) close(savedOut);
    if (savedErr >= 0) close(savedErr);

    std::string crashSummary;
    if (jliRc != 0) {
        crashSummary = collectJvmCrashSummary(cfg.dataDir, vmStdoutPath);
        if (!crashSummary.empty()) {
            callArtEvent("crashDetail", crashSummary);
        }
    }

    // Do not call exit() from native code if JLI already handled it; notify ART host cleanly.
    std::string codeStr = std::to_string(jliRc);
    callArtEvent("exit", codeStr);
    return nullptr;
}

std::string getStringArrayElement(JNIEnv *env, jobjectArray arr, jsize idx) {
    if (!arr) return std::string();
    jstring s = static_cast<jstring>(env->GetObjectArrayElement(arr, idx));
    if (!s) return std::string();
    std::string out = jstringToUtf8(env, s);
    env->DeleteLocalRef(s);
    return out;
}

} // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *) {
    g_artVm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeSetListener(JNIEnv *env, jclass, jobject listener) {
    if (g_listener) {
        env->DeleteGlobalRef(g_listener);
        g_listener = nullptr;
        g_onLogMethod = nullptr;
        g_onEventMethod = nullptr;
    }
    if (listener) {
        g_listener = env->NewGlobalRef(listener);
        jclass cls = env->GetObjectClass(listener);
        g_onLogMethod = env->GetMethodID(cls, "onLog", "(Ljava/lang/String;)V");
        g_onEventMethod = env->GetMethodID(cls, "onEvent", "(Ljava/lang/String;Ljava/lang/String;)V");
        env->DeleteLocalRef(cls);
    }
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeCreateSession(JNIEnv *env, jclass, jstring dataDir) {
    delete g_session;
    g_session = new Session();

    void *mem = mmap(nullptr, VML_SHM_BYTES, PROT_READ | PROT_WRITE, MAP_SHARED | MAP_ANONYMOUS, -1, 0);
    if (mem == MAP_FAILED) {
        delete g_session;
        g_session = nullptr;
        return nullptr;
    }
    memset(mem, 0, sizeof(VmlSharedState));
    ((VmlSharedState *)mem)->magic = VML_MAGIC;
    g_session->shm = static_cast<VmlSharedState *>(mem);
    g_session->lastDataDir = jstringToUtf8(env, dataDir);
    mkdir_p(g_session->lastDataDir);

    int sv[2];
    if (socketpair(AF_UNIX, SOCK_STREAM, 0, sv) != 0) {
        munmap(mem, VML_SHM_BYTES);
        delete g_session;
        g_session = nullptr;
        return nullptr;
    }
    g_session->artFd = sv[0];
    g_session->vmFd = sv[1];

    pthread_t tid;
    pthread_create(&tid, nullptr, art_bridge_reader_thread, nullptr);
    pthread_detach(tid);

    jlongArray out = env->NewLongArray(3);
    jlong values[3] = {(jlong)(uintptr_t)mem, (jlong)sv[0], (jlong)sv[1]};
    env->SetLongArrayRegion(out, 0, 3, values);
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeSetSurface(JNIEnv *env, jclass, jobject surface, jint w, jint h) {
    if (!g_session || !g_session->shm) return;
    ANativeWindow *nw = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    if (nw) {
        // Keep reference alive for the session so HotSpot never dereferences a stale ANativeWindow*.
        g_session->windowRefs.push_back(nw);
    }

    VmlSharedState *shm = g_session->shm;
    vml_seqlock_write_begin(&shm->surfaceSeq);
    shm->width = w;
    shm->height = h;
    __atomic_store_n(&shm->nativeWindow, (uint64_t)(uintptr_t)nw, __ATOMIC_RELAXED);
    vml_seqlock_write_end(&shm->surfaceSeq);
    __atomic_add_fetch(&shm->surfaceGeneration, 1u, __ATOMIC_SEQ_CST);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeSetClipboard(JNIEnv *env, jclass, jstring text) {
    update_shm_clipboard(jstringToUtf8(env, text));
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeSendInput(
    JNIEnv *env, jclass, jint type, jint a, jint b, jint c, jint d, jstring text) {
    int32_t args[6] = {(int32_t)a, (int32_t)b, (int32_t)c, (int32_t)d, 0, 0};
    std::string bytes = jstringToUtf8(env, text);
    int len = (type == VML_MSG_TEXT) ? (int)bytes.size() : 0;
    send_input_msg((int)type, args, len > 0 ? bytes.data() : nullptr, len);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeSetPaused(JNIEnv *, jclass, jboolean paused) {
    if (!g_session || !g_session->shm) return;
    __atomic_store_n(&g_session->shm->paused, paused ? 1u : 0u, __ATOMIC_RELEASE);
    send_input_msg(paused ? VML_MSG_PAUSE : VML_MSG_RESUME, nullptr, nullptr, 0);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeRequestQuit(JNIEnv *, jclass) {
    if (!g_session || !g_session->shm) return;
    __atomic_store_n(&g_session->shm->quitRequested, 1u, __ATOMIC_RELEASE);
    send_input_msg(VML_MSG_QUIT, nullptr, nullptr, 0);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeStartJvm(
    JNIEnv *env, jclass, jobjectArray config, jobjectArray extraJvmArgs, jobjectArray gameArgs) {
    if (!g_session || g_session->jvmStarted.exchange(true)) return JNI_FALSE;

    auto *args = new JvmThreadArgs();
    args->jreHome = getStringArrayElement(env, config, 0);
    args->libJvmPath = getStringArrayElement(env, config, 1);
    args->classpath = getStringArrayElement(env, config, 2);
    args->dataDir = getStringArrayElement(env, config, 3);
    args->tmpDir = getStringArrayElement(env, config, 4);
    args->nativeLibDir = getStringArrayElement(env, config, 5);
    args->minHeapMb = atoi(getStringArrayElement(env, config, 6).c_str());
    args->maxHeapMb = atoi(getStringArrayElement(env, config, 7).c_str());

    // Optional config slots 7 = locale language, 8 = locale country
    if (config && env->GetArrayLength(config) > 8) {
        args->localeLang = getStringArrayElement(env, config, 8);
    }
    if (config && env->GetArrayLength(config) > 9) {
        args->localeCountry = getStringArrayElement(env, config, 9);
    }

    if (extraJvmArgs) {
        jsize n = env->GetArrayLength(extraJvmArgs);
        for (jsize i = 0; i < n; ++i) args->extraJvmArgs.push_back(getStringArrayElement(env, extraJvmArgs, i));
    }
    if (gameArgs) {
        jsize n = env->GetArrayLength(gameArgs);
        for (jsize i = 0; i < n; ++i) args->gameArgs.push_back(getStringArrayElement(env, gameArgs, i));
    }

    pthread_t tid;
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    // 8 MB native stack for the thread calling JLI_Launch (bionic default is only 1 MB).
    pthread_attr_setstacksize(&attr, 8 * 1024 * 1024);
    int rc = pthread_create(&tid, &attr, jvm_main_thread, args);
    pthread_attr_destroy(&attr);
    if (rc != 0) {
        delete args;
        return JNI_FALSE;
    }
    pthread_detach(tid);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_runtime_NativeVmBridge_nativeDestroySession(JNIEnv *, jclass) {
    if (!g_session) return;
    g_session->closed.store(true);
    if (g_session->artFd >= 0) {
        shutdown(g_session->artFd, SHUT_RDWR);
        close(g_session->artFd);
        g_session->artFd = -1;
    }
    // Do NOT munmap or free ANativeWindow refs if JVM is still running; kernel reclaims on process death.
    // We only release the session wrapper when no JVM has started.
    if (!g_session->jvmStarted.load()) {
        for (ANativeWindow *nw : g_session->windowRefs) {
            if (nw) ANativeWindow_release(nw);
        }
        g_session->windowRefs.clear();
        if (g_session->shm) {
            munmap(g_session->shm, VML_SHM_BYTES);
            g_session->shm = nullptr;
        }
        if (g_session->vmFd >= 0) { close(g_session->vmFd); g_session->vmFd = -1; }
        delete g_session;
        g_session = nullptr;
    }
}
