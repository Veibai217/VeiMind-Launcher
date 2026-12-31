/*
 * JNI bridge inside libsdl-arc.so, loaded ONLY by the embedded HotSpot JVM.
 * Connects shared memory + socketpair to SDL2 event queue ("vml" video driver).
 */
#include <jni.h>
#include <pthread.h>
#include <unistd.h>
#include <sys/socket.h>
#include <errno.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include <android/log.h>

#include <string>
#include <vector>

#include <SDL.h>
#include "vml_shared.h"
#include <SDL.h>

extern "C" void SDL_InitMainThread(void);
#include "jni_utf8.h"

#define LOG_TAG "VML-BridgeJvm"

static VmlSharedState *g_shm = nullptr;
static int g_hotspotFd = -1;
static pthread_mutex_t g_sendMutex = PTHREAD_MUTEX_INITIALIZER;

extern "C" VmlSharedState *vml_bridge_get_shm(void) {
    return g_shm;
}

static ssize_t write_full(int fd, const void *buf, size_t n) {
    const char *p = (const char *)buf;
    size_t off = 0;
    while (off < n) {
        ssize_t r = send(fd, p + off, n - off, MSG_NOSIGNAL);
        if (r < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (r == 0) return -1;
        off += (size_t)r;
    }
    return (ssize_t)off;
}

static bool read_full(int fd, void *buf, size_t n) {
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

static void send_to_art_locked(VmlMsg msg, const void *payload, int len) {
    int fd = __atomic_load_n(&g_hotspotFd, __ATOMIC_ACQUIRE);
    if (fd < 0) return;
    msg.len = len;
    pthread_mutex_lock(&g_sendMutex);
    write_full(fd, &msg, sizeof(msg));
    if (len > 0 && payload != nullptr) write_full(fd, payload, (size_t)len);
    pthread_mutex_unlock(&g_sendMutex);
}

extern "C" void vml_bridge_notify_art(int type, const void *payload, int payloadLen) {
    VmlMsg m{};
    m.type = type;
    m.len = payloadLen > 0 ? payloadLen : 0;
    send_to_art_locked(m, payload, payloadLen > 0 ? payloadLen : 0);
}

static Uint32 currentWindowId(void) {
    SDL_Window *w = SDL_GetKeyboardFocus();
    if (!w) w = SDL_GetMouseFocus();
    return w ? SDL_GetWindowID(w) : 1u;
}

static void push_mouse_motion(int x, int y) {
    static int lastX = -99999, lastY = -99999;
    if (x == lastX && y == lastY) return;
    lastX = x;
    lastY = y;
    SDL_Event e{};
    e.type = SDL_MOUSEMOTION;
    e.motion.windowID = currentWindowId();
    e.motion.x = x;
    e.motion.y = y;
    e.motion.state = SDL_GetMouseState(NULL, NULL);
    SDL_PushEvent(&e);
}

static void push_mouse_button(int x, int y, int button, bool down) {
    push_mouse_motion(x, y);
    SDL_Event e{};
    e.type = down ? SDL_MOUSEBUTTONDOWN : SDL_MOUSEBUTTONUP;
    e.button.windowID = currentWindowId();
    e.button.button = (Uint8)(button > 0 ? button : SDL_BUTTON_LEFT);
    e.button.state = down ? SDL_PRESSED : SDL_RELEASED;
    e.button.clicks = 1;
    e.button.x = x;
    e.button.y = y;
    SDL_PushEvent(&e);
}

static void push_text_input(const char *utf8, int len) {
    int offset = 0;
    while (offset < len) {
        /* Split into chunks <= 31 bytes without cutting multi-byte UTF-8 sequences. */
        int chunk = 0;
        while (offset + chunk < len && chunk < 31) {
            unsigned char c = (unsigned char)utf8[offset + chunk];
            int charLen = (c < 0x80) ? 1 : ((c & 0xE0) == 0xC0 ? 2 : ((c & 0xF0) == 0xE0 ? 3 : 4));
            if (chunk + charLen > 31 || offset + chunk + charLen > len) break;
            chunk += charLen;
        }
        if (chunk <= 0) chunk = (len - offset > 31) ? 31 : (len - offset);

        SDL_Event e{};
        e.type = SDL_TEXTINPUT;
        e.text.windowID = currentWindowId();
        memcpy(e.text.text, utf8 + offset, (size_t)chunk);
        e.text.text[chunk] = '\0';
        SDL_PushEvent(&e);
        offset += chunk;
    }
}

static void *input_reader_loop(void *) {
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "Input reader thread started");
    while (true) {
        int fd = __atomic_load_n(&g_hotspotFd, __ATOMIC_ACQUIRE);
        if (fd < 0) break;

        VmlMsg msg{};
        if (!read_full(fd, &msg, sizeof(msg))) {
            __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "Input socket closed by host");
            break;
        }
        if (msg.len < 0 || msg.len > VML_MAX_MSG_PAYLOAD) {
            __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "Invalid message length %d, dropping connection", msg.len);
            break;
        }
        std::vector<char> payload((size_t)msg.len + 1, 0);
        if (msg.len > 0 && !read_full(fd, payload.data(), (size_t)msg.len)) {
            break;
        }

        switch (msg.type) {
            case VML_MSG_TOUCH_DOWN:
                push_mouse_button(msg.args[0], msg.args[1], msg.args[2] > 0 ? msg.args[2] : SDL_BUTTON_LEFT, true);
                break;
            case VML_MSG_TOUCH_MOVE:
            case VML_MSG_MOUSE_MOVE:
                push_mouse_motion(msg.args[0], msg.args[1]);
                break;
            case VML_MSG_TOUCH_UP:
                push_mouse_button(msg.args[0], msg.args[1], msg.args[2] > 0 ? msg.args[2] : SDL_BUTTON_LEFT, false);
                break;
            case VML_MSG_MOUSE_BUTTON:
                push_mouse_button(msg.args[0], msg.args[1], msg.args[2], msg.args[3] != 0);
                break;
            case VML_MSG_MOUSE_WHEEL: {
                SDL_Event e{};
                e.type = SDL_MOUSEWHEEL;
                e.wheel.windowID = currentWindowId();
                e.wheel.x = msg.args[0];
                e.wheel.y = msg.args[1];
                e.wheel.direction = SDL_MOUSEWHEEL_NORMAL;
                SDL_PushEvent(&e);
                break;
            }
            case VML_MSG_KEY: {
                SDL_Event e{};
                bool down = msg.args[1] != 0;
                SDL_Scancode sc = (SDL_Scancode)msg.args[0];
                e.type = down ? SDL_KEYDOWN : SDL_KEYUP;
                e.key.windowID = currentWindowId();
                e.key.state = down ? SDL_PRESSED : SDL_RELEASED;
                e.key.repeat = (Uint8)(msg.args[2] ? 1 : 0);
                e.key.keysym.scancode = sc;
                e.key.keysym.sym = SDL_GetKeyFromScancode(sc);
                SDL_PushEvent(&e);
                break;
            }
            case VML_MSG_TEXT:
                if (msg.len > 0) push_text_input(payload.data(), msg.len);
                break;
            case VML_MSG_PAUSE:
            case VML_MSG_RESUME: {
                SDL_Event e{};
                e.type = SDL_WINDOWEVENT;
                e.window.windowID = currentWindowId();
                e.window.event = (msg.type == VML_MSG_PAUSE) ? SDL_WINDOWEVENT_FOCUS_LOST : SDL_WINDOWEVENT_FOCUS_GAINED;
                SDL_PushEvent(&e);
                break;
            }
            case VML_MSG_QUIT: {
                SDL_Event e{};
                e.type = SDL_QUIT;
                SDL_PushEvent(&e);
                break;
            }
            default:
                break;
        }
    }
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)vm; (void)reserved;
    return JNI_VERSION_1_6;
}

/* ---- JNI methods for io.github.veibai.vml.bridge.BridgeJvm (called inside HotSpot) ---- */
void vml_prepare_sdl_runtime() {
    // SDL on Android defaults SDL_MainIsReady to SDL_FALSE (expects SDLActivity nativeInit).
    // Since we bootstrap SDL inside embedded HotSpot without SDLActivity, mark main ready.
    SDL_SetMainReady();
    SDL_InitMainThread();
    SDL_SetHint("SDL_VIDEODRIVER", "vml");
    SDL_SetHint("SDL_VIDEO_DRIVER", "vml");
    SDL_SetHint("SDL_TOUCH_MOUSE_EVENTS", "0");
    SDL_SetHint("SDL_ANDROID_BLOCK_ON_PAUSE", "0");
}


extern "C" JNIEXPORT jint JNICALL
Java_io_github_veibai_vml_bridge_BridgeJvm_nativePrepareSdl(JNIEnv *, jclass) {
    vml_prepare_sdl_runtime();
    __android_log_print(ANDROID_LOG_WARN, "VML-BridgeJvm", "nativePrepareSdl: SDL_SetMainReady() called");
    return 1;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_veibai_vml_bridge_BridgeJvm_nativeAttach(JNIEnv *, jclass, jlong shmAddr, jint sockFd) {
    vml_prepare_sdl_runtime();
    g_shm = (VmlSharedState *)(uintptr_t)shmAddr;
    __atomic_store_n(&g_hotspotFd, (int)sockFd, __ATOMIC_RELEASE);
    if (g_shm && g_shm->magic != VML_MAGIC) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "Shared memory magic mismatch");
    }

    pthread_t tid;
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
    int rc = pthread_create(&tid, &attr, input_reader_loop, nullptr);
    pthread_attr_destroy(&attr);
    return rc == 0 ? 1 : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_veibai_vml_bridge_BridgeJvm_nativeSend(JNIEnv *env, jclass, jint type, jstring text) {
    std::string bytes = jstringToUtf8(env, text);
    VmlMsg m{};
    m.type = type;
    if (type == VML_MSG_OPEN_URL || type == VML_MSG_OPEN_FOLDER) {
        send_to_art_locked(m, bytes.data(), (int)bytes.size());
    } else {
        send_to_art_locked(m, nullptr, 0);
    }
}

/* ---- Cross-version Arc JNI compatibility shims (loaded from libsdl-arc.so) ----
 * Older Arc (bundled in Mindustry v135/v146) declares:
 *   Soloud.wavLoad(byte[], int)   -> newer libarc.so exports wavLoadBytes(byte[], int)
 *   Soloud.streamLoad(String)     -> newer libarc.so exports streamLoadFile(String)
 * libarc.so and libsdl-arc.so are both System.load()'d by GameBootstrap under AppClassLoader,
 * so HotSpot resolves these JNI symbols from libsdl-arc.so for arc.audio.Soloud as well.
 * FileDialogs desktop native dialogs are unavailable on Android; returning NULL cancels safely
 * instead of throwing UnsatisfiedLinkError.
 */
#include <dlfcn.h>

namespace {
void *arcLibHandle() {
    static void *h = []() -> void * {
        void *p = dlopen("libarc.so", RTLD_LAZY | RTLD_NOLOAD);
        if (!p) p = dlopen("libarc.so", RTLD_LAZY);
        return p;
    }();
    return h;
}
} // namespace

typedef jlong (JNICALL *WavLoadBytesFn)(JNIEnv *, jclass, jbyteArray, jint);
typedef jlong (JNICALL *StreamLoadFileFn)(JNIEnv *, jclass, jstring);

extern "C" JNIEXPORT jlong JNICALL
Java_arc_audio_Soloud_wavLoad(JNIEnv *env, jclass cls, jbyteArray data, jint len) {
    static void *h = arcLibHandle();
    static WavLoadBytesFn fn = h ? reinterpret_cast<WavLoadBytesFn>(
        dlsym(h, "Java_arc_audio_Soloud_wavLoadBytes")) : nullptr;
    if (fn && arcLibHandle()) return fn(env, cls, data, len);
    __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "Soloud wavLoad shim: wavLoadBytes not found");
    return 0;
}

extern "C" JNIEXPORT jlong JNICALL
Java_arc_audio_Soloud_streamLoad(JNIEnv *env, jclass cls, jstring path) {
    static void *h = arcLibHandle();
    static StreamLoadFileFn fn = h ? reinterpret_cast<StreamLoadFileFn>(
        dlsym(h, "Java_arc_audio_Soloud_streamLoadFile")) : nullptr;
    if (fn && arcLibHandle()) return fn(env, cls, path);
    __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "Soloud streamLoad shim: streamLoadFile not found");
    return 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_arc_filedialogs_FileDialogs_saveFileDialog(JNIEnv *, jclass, jstring, jstring, jobjectArray, jstring) {
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_arc_filedialogs_FileDialogs_openFileDialog(JNIEnv *, jclass, jstring, jstring, jobjectArray, jstring, jboolean) {
    return nullptr;
}
