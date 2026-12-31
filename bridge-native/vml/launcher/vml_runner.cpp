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

void *vm_log_pump_thread(void *arg) {
    int readFd = (int)(intptr_t)arg;
    int logFd = -1;
    // Retrieve log path from session
    std::string logPath = (g_session && !g_session->lastDataDir.empty())
        ? (g_session->lastDataDir + "/vm_stdout.log") : std::string();
    if (!logPath.empty()) {
        logFd = open(logPath.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0644);
    }

    std::string batch;
    batch.reserve(4096);
    char buf[4096];
    while (true) {
        ssize_t r = read(readFd, buf, sizeof(buf));
        if (r < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (r == 0) break;
        if (logFd >= 0) {
            ssize_t off = 0;
            while (off < r) {
                ssize_t w = write(logFd, buf + off, (size_t)(r - off));
                if (w <= 0) break;
                off += w;
            }
        }
        batch.append(buf, (size_t)r);
        // Emit batches on newline or when buffer is large enough
        if (batch.find('\n') != std::string::npos || batch.size() >= 3000) {
            __android_log_write(ANDROID_LOG_INFO, "VML-JVM", batch.c_str());
            callArtLog(batch);
            batch.clear();
        }
    }
    if (!batch.empty()) {
        __android_log_write(ANDROID_LOG_INFO, "VML-JVM", batch.c_str());
        callArtLog(batch);
    }
    if (logFd >= 0) close(logFd);
    close(readFd);
    return nullptr;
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
};

void *jvm_main_thread(void *raw) {
    JvmThreadArgs cfg = *static_cast<JvmThreadArgs *>(raw);
    delete static_cast<JvmThreadArgs *>(raw);

    // Redirect stdout/stderr into a pipe BEFORE creating the JVM so HotSpot writes are captured.
    int savedOut = dup(STDOUT_FILENO);
    int savedErr = dup(STDERR_FILENO);
    int logPipe[2];
    if (pipe(logPipe) == 0) {
        pthread_t pumpTid;
        pthread_create(&pumpTid, nullptr, vm_log_pump_thread, (void *)(intptr_t)logPipe[0]);
        pthread_detach(pumpTid);
        dup2(logPipe[1], STDOUT_FILENO);
        dup2(logPipe[1], STDERR_FILENO);
        close(logPipe[1]);
        fflush(stdout);
        fflush(stderr);
    }

    mkdir_p(cfg.dataDir);
    mkdir_p(cfg.tmpDir);
    std::string xdgDir = cfg.dataDir + "/.local/share";
    mkdir_p(xdgDir);

    // Ensure all POSIX environment variables are set BEFORE HotSpot caches env.
    setenv("XDG_DATA_HOME", xdgDir.c_str(), 1);
    setenv("MINDUSTRY_DATA_DIR", cfg.dataDir.c_str(), 1);
    std::string ldPath = cfg.jreHome + "/lib/server:" + cfg.jreHome + "/lib:" + cfg.nativeLibDir;
    setenv("LD_LIBRARY_PATH", ldPath.c_str(), 1);
    chdir(cfg.dataDir.c_str());

    // Preload HotSpot JVM shared libraries in dependency order with RTLD_GLOBAL so
    // internal System.loadLibrary("java"/"net"/"nio"/"zip") resolves already-loaded SONAMEs.
    const char *relLibs[] = {
        "lib/server/libjvm.so",
        "lib/server/libjsig.so",
        "lib/libverify.so",
        "lib/libjava.so",
        "lib/libzip.so",
        "lib/libjimage.so",
        "lib/libnet.so",
        "lib/libnio.so",
        "lib/libjli.so"
    };
    void *jvmHandle = nullptr;
    for (size_t i = 0; i < sizeof(relLibs) / sizeof(relLibs[0]); ++i) {
        std::string full = cfg.jreHome + "/" + relLibs[i];
        void *h = dlopen(full.c_str(), RTLD_NOW | RTLD_GLOBAL);
        if (!h) {
            const char *err = dlerror();
            std::string msg = std::string("dlopen failed: ") + relLibs[i] + " -> " + (err ? err : "unknown");
            fprintf(stderr, "%s\n", msg.c_str());
            fflush(stderr);
            __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "%s", msg.c_str());
            if (i == 0) {
                callArtEvent("error", msg);
                callArtEvent("exit", "-2");
                if (savedOut >= 0) { dup2(savedOut, STDOUT_FILENO); close(savedOut); }
                if (savedErr >= 0) { dup2(savedErr, STDERR_FILENO); close(savedErr); }
                return nullptr;
            }
        } else if (i == 0) {
            jvmHandle = h;
        }
    }

    if (!jvmHandle) {
        jvmHandle = dlopen(cfg.libJvmPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    }
    typedef jint (*CreateJavaVMFn)(JavaVM **, void **, void *);
    CreateJavaVMFn createVm = reinterpret_cast<CreateJavaVMFn>(dlsym(jvmHandle, "JNI_CreateJavaVM"));
    if (!createVm) {
        callArtEvent("error", "Symbol JNI_CreateJavaVM not found in libjvm.so");
        callArtEvent("exit", "-3");
        return nullptr;
    }

    std::vector<std::string> optStorage;
    optStorage.reserve(128);
    auto addOpt = [&](const std::string &s) { optStorage.push_back(s); };

    addOpt("-Djava.class.path=" + cfg.classpath);
    addOpt("-Djava.home=" + cfg.jreHome);
    addOpt("-Djava.library.path=" + cfg.jreHome + "/lib/server:" + cfg.jreHome + "/lib:" + cfg.nativeLibDir);
    addOpt("-Djava.io.tmpdir=" + cfg.tmpDir);
    addOpt("-Duser.home=" + cfg.dataDir);
    addOpt("-Duser.dir=" + cfg.dataDir);
    addOpt("-Dfile.encoding=UTF-8");
    addOpt("-Dsun.jnu.encoding=UTF-8");
    addOpt("-Djava.awt.headless=true");
    addOpt("-Dnodiscord=true");
    addOpt("-DSDL2_STATIC=true");
    addOpt("-Dmindustry.data.dir=" + cfg.dataDir);
    addOpt("-Dvml.nativelib=" + cfg.nativeLibDir);

    char numBuf[64];
    if (g_session && g_session->shm) {
        snprintf(numBuf, sizeof(numBuf), "0x%llx", (unsigned long long)(uintptr_t)g_session->shm);
        addOpt(std::string("-Dvml.shm=") + numBuf);
    }
    if (g_session) {
        snprintf(numBuf, sizeof(numBuf), "%d", g_session->vmFd);
        addOpt(std::string("-Dvml.sock=") + numBuf);
    }

    if (cfg.minHeapMb > 0) {
        addOpt("-Xms" + std::to_string(cfg.minHeapMb) + "m");
    }
    addOpt("-Xmx" + std::to_string(cfg.maxHeapMb > 0 ? cfg.maxHeapMb : 1024) + "m");
    addOpt("-XX:MaxMetaspaceSize=512m");
    long cpuCount = sysconf(_SC_NPROCESSORS_ONLN);
    if (cpuCount > 0) addOpt("-XX:ActiveProcessorCount=" + std::to_string(cpuCount));
    addOpt("--add-opens=java.base/java.nio=ALL-UNNAMED");
    addOpt("--add-opens=java.base/java.lang=ALL-UNNAMED");
    addOpt("--add-opens=java.base/sun.nio.ch=ALL-UNNAMED");
    addOpt("--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED");

    for (const auto &a : cfg.extraJvmArgs) {
        if (!a.empty()) addOpt(a);
    }

    std::vector<JavaVMOption> options(optStorage.size());
    for (size_t i = 0; i < optStorage.size(); ++i) {
        options[i].optionString = const_cast<char *>(optStorage[i].c_str());
        options[i].extraInfo = nullptr;
    }

    JavaVMInitArgs vmArgs{};
    vmArgs.version = 0x00010008; /* JNI_VERSION_1_8 (not defined by NDK jni.h) */
    vmArgs.options = options.empty() ? nullptr : options.data();
    vmArgs.nOptions = (jint)options.size();
    vmArgs.ignoreUnrecognized = JNI_TRUE;

    JavaVM *gameVm = nullptr;
    JNIEnv *gameEnv = nullptr;
    callArtEvent("jvm_starting", cfg.jreHome);
    jint res = createVm(&gameVm, (void **)&gameEnv, &vmArgs);

    if (res != JNI_OK || !gameVm || !gameEnv) {
        std::string msg = "JNI_CreateJavaVM failed with code " + std::to_string(res);
        fprintf(stderr, "%s\n", msg.c_str());
        fflush(stderr);
        callArtEvent("error", msg);
        callArtEvent("exit", "-1");
        return nullptr;
    }

    callArtEvent("jvm_created", "");

    jclass cls = gameEnv->FindClass("io/github/veibai/vml/bridge/GameBootstrap");
    if (!cls || gameEnv->ExceptionCheck()) {
        if (gameEnv->ExceptionCheck()) { gameEnv->ExceptionDescribe(); gameEnv->ExceptionClear(); }
        callArtEvent("error", "GameBootstrap class not found on classpath: " + cfg.classpath);
        callArtEvent("exit", "-4");
        return nullptr;
    }

    jmethodID mainMid = gameEnv->GetStaticMethodID(cls, "main", "([Ljava/lang/String;)V");
    if (!mainMid) {
        if (gameEnv->ExceptionCheck()) { gameEnv->ExceptionDescribe(); gameEnv->ExceptionClear(); }
        callArtEvent("error", "GameBootstrap.main([Ljava/lang/String;)V not found");
        callArtEvent("exit", "-5");
        return nullptr;
    }

    jclass strCls = gameEnv->FindClass("java/lang/String");
    jobjectArray jargs = gameEnv->NewObjectArray((jsize)cfg.gameArgs.size(), strCls, nullptr);
    for (size_t i = 0; i < cfg.gameArgs.size(); ++i) {
        jstring s = utf8ToJstring(gameEnv, cfg.gameArgs[i].c_str(), cfg.gameArgs[i].size());
        gameEnv->SetObjectArrayElement(jargs, (jsize)i, s);
        gameEnv->DeleteLocalRef(s);
    }

    callArtEvent("game_starting", "");
    fprintf(stdout, "[VeiMind] Invoking GameBootstrap.main with %zu args...\n", cfg.gameArgs.size());
    fflush(stdout);

    gameEnv->CallStaticVoidMethod(cls, mainMid, jargs);

    int exitCode = 0;
    if (gameEnv->ExceptionCheck()) {
        fprintf(stderr, "[VeiMind] Uncaught Java exception escaped from main():\n");
        fflush(stderr);
        gameEnv->ExceptionDescribe();
        gameEnv->ExceptionClear();
        exitCode = 1;
    }

    // Notify host from inside HotSpot side cleanly via raw socket (prevents ART callback cross-VM confusion).
    if (g_session && g_session->vmFd >= 0) {
        VmlMsg m{};
        m.type = VML_MSG_GAME_EXITING;
        write_full_fd(g_session->vmFd, &m, sizeof(m));
    }

    fprintf(stdout, "[VeiMind] GameBootstrap.main returned, exitCode=%d\n", exitCode);
    fflush(stdout);

    if (savedOut >= 0) { dup2(savedOut, STDOUT_FILENO); close(savedOut); }
    if (savedErr >= 0) { dup2(savedErr, STDERR_FILENO); close(savedErr); }

    std::string codeStr = std::to_string(exitCode);
    callArtEvent("exit", codeStr);
    // Do not call DestroyJavaVM() - non-daemon threads spawned by mods can hang shutdown.
    // The isolated :game process is terminated by GameActivity after exit is reported.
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

    if (extraJvmArgs) {
        jsize n = env->GetArrayLength(extraJvmArgs);
        for (jsize i = 0; i < n; ++i) args->extraJvmArgs.push_back(getStringArrayElement(env, extraJvmArgs, i));
    }
    if (gameArgs) {
        jsize n = env->GetArrayLength(gameArgs);
        for (jsize i = 0; i < n; ++i) args->gameArgs.push_back(getStringArrayElement(env, gameArgs, i));
    }

    pthread_t tid;
    int rc = pthread_create(&tid, nullptr, jvm_main_thread, args);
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
