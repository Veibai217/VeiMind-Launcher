/*
 * VeiMind SDL2 custom video driver ("vml") for embedded JVM on Android.
 *
 * Pure C EGL + GLES bridge to an ANativeWindow owned by the Android UI thread.
 * Contains NO JNI calls whatsoever, so it is safe to run on a HotSpot JVM thread.
 *
 * License: Zlib (same terms as SDL2), VeiMind Launcher integration.
 */
#include "../../SDL_internal.h"

#ifdef SDL_VIDEO_DRIVER_VML

#include "SDL.h"
#include "SDL_video.h"
#include "SDL_mouse.h"
#include "SDL_keyboard.h"
#include "SDL_events.h"
#include "SDL_hints.h"
#include "../SDL_sysvideo.h"
#include "../SDL_egl_c.h"
#include "../../events/SDL_windowevents_c.h"
#include "../../events/SDL_keyboard_c.h"
#include "../../events/SDL_mouse_c.h"
#include "SDL_vmlvideo.h"
#include "vml_shared.h"

#include <android/native_window.h>
#include <android/log.h>
#include <string.h>

#define VMLVID_DRIVER_NAME "vml"
#define LOG_TAG "VML-SDL"

static SDL_Window *g_vml_window = NULL;
static int g_ime_shown = 0;

static int VML_VideoInit(_THIS);
static void VML_VideoQuit(_THIS);
static void VML_PumpEvents(_THIS);
static int VML_CreateWindow(_THIS, SDL_Window *window);
static void VML_DestroyWindow(_THIS, SDL_Window *window);
static void VML_SetWindowTitle(_THIS, SDL_Window *window);

static int VML_GL_LoadLibrary(_THIS, const char *path);
static void VML_GL_UnloadLibrary(_THIS);
static void *VML_GL_GetProcAddress(_THIS, const char *proc);
static SDL_GLContext VML_GL_CreateContext(_THIS, SDL_Window *window);
static int VML_GL_MakeCurrent(_THIS, SDL_Window *window, SDL_GLContext context);
static void VML_GL_DeleteContext(_THIS, SDL_GLContext context);
static int VML_GL_SwapWindow(_THIS, SDL_Window *window);
static void VML_GL_GetDrawableSize(_THIS, SDL_Window *window, int *w, int *h);

static int VML_SetClipboardText(_THIS, const char *text);
static char *VML_GetClipboardText(_THIS);
static SDL_bool VML_HasClipboardText(_THIS);

static void VML_ShowScreenKeyboard(_THIS, SDL_Window *window);
static void VML_HideScreenKeyboard(_THIS, SDL_Window *window);
static SDL_bool VML_HasScreenKeyboardSupport(_THIS);
static SDL_bool VML_IsScreenKeyboardShown(_THIS, SDL_Window *window);
static void VML_StartTextInput(_THIS);
static void VML_StopTextInput(_THIS);


static void VML_NoopWindowCallback(_THIS, SDL_Window *window) { (void)_this; (void)window; }
static void VML_SetWindowSizeNoop(_THIS, SDL_Window *window) {
    (void)_this; (void)window;
    /* Android surface size is controlled by the system; keep logical size in sync on next pump. */
}
static void VML_SetWindowFullscreenNoop(_THIS, SDL_Window *window, SDL_VideoDisplay *display, SDL_bool fullscreen) {
    (void)_this; (void)window; (void)display; (void)fullscreen;
    /* Android activity is already fullscreen landscape; nothing to change. */
}
static int VML_SetDisplayModeNoop(_THIS, SDL_VideoDisplay *display, SDL_DisplayMode *mode) {
    (void)_this; (void)display; (void)mode;
    return 0;
}
static void VML_SetIconNoop(_THIS, SDL_Window *window, SDL_Surface *icon) {
    (void)_this; (void)window; (void)icon;
}
static void VML_SendWakeupNoop(_THIS, SDL_Window *window) {
    (void)_this; (void)window;
}
static void VML_GL_DefaultProfileES(_THIS, int *profile_mask, int *major, int *minor) {
    (void)_this;
    if (profile_mask) *profile_mask = SDL_GL_CONTEXT_PROFILE_ES;
    if (major) *major = 3;
    if (minor) *minor = 0;
}

static void VML_DeleteDevice(SDL_VideoDevice *device)
{
    SDL_free(device);
}

static SDL_VideoDevice *VML_CreateDevice(void)
{
    SDL_VideoDevice *device = (SDL_VideoDevice *)SDL_calloc(1, sizeof(SDL_VideoDevice));
    if (!device) {
        SDL_OutOfMemory();
        return NULL;
    }

    device->VideoInit = VML_VideoInit;
    device->VideoQuit = VML_VideoQuit;
    device->PumpEvents = VML_PumpEvents;
    device->CreateSDLWindow = VML_CreateWindow;
    device->DestroyWindow = VML_DestroyWindow;
    device->SetWindowTitle = VML_SetWindowTitle;
    device->SetWindowSize = VML_SetWindowSizeNoop;
    device->SetWindowFullscreen = VML_SetWindowFullscreenNoop;
    device->SetDisplayMode = VML_SetDisplayModeNoop;
    device->SetWindowIcon = VML_SetIconNoop;
    device->SendWakeupEvent = VML_SendWakeupNoop;
    device->ShowWindow = VML_NoopWindowCallback;
    device->HideWindow = VML_NoopWindowCallback;
    device->RaiseWindow = VML_NoopWindowCallback;
    device->MaximizeWindow = VML_NoopWindowCallback;
    device->free = VML_DeleteDevice;

    device->SetClipboardText = VML_SetClipboardText;
    device->GetClipboardText = VML_GetClipboardText;
    device->HasClipboardText = VML_HasClipboardText;

    device->HasScreenKeyboardSupport = VML_HasScreenKeyboardSupport;
    device->ShowScreenKeyboard = VML_ShowScreenKeyboard;
    device->HideScreenKeyboard = VML_HideScreenKeyboard;
    device->IsScreenKeyboardShown = VML_IsScreenKeyboardShown;
    device->StartTextInput = VML_StartTextInput;
    device->StopTextInput = VML_StopTextInput;

#ifdef SDL_VIDEO_OPENGL_EGL
    device->GL_DefaultProfileConfig = VML_GL_DefaultProfileES;
    device->GL_LoadLibrary = VML_GL_LoadLibrary;
    device->GL_UnloadLibrary = VML_GL_UnloadLibrary;
    device->GL_GetProcAddress = VML_GL_GetProcAddress;
    device->GL_CreateContext = VML_GL_CreateContext;
    device->GL_MakeCurrent = VML_GL_MakeCurrent;
    device->GL_DeleteContext = VML_GL_DeleteContext;
    device->GL_SwapWindow = VML_GL_SwapWindow;
    device->GL_GetDrawableSize = VML_GL_GetDrawableSize;
    device->GL_SetSwapInterval = SDL_EGL_SetSwapInterval;
    device->GL_GetSwapInterval = SDL_EGL_GetSwapInterval;
#endif

    return device;
}

VideoBootStrap VML_bootstrap = {
    VMLVID_DRIVER_NAME, "VeiMind Android EGL/GLES video bridge",
    VML_CreateDevice,
    NULL /* ShowMessageBox not needed */
};

static int VML_VideoInit(_THIS)
{
    SDL_DisplayMode mode;
    VmlSharedState *shm = vml_bridge_get_shm();
    int w = 1280, h = 720;

    if (shm && __atomic_load_n(&shm->width, __ATOMIC_RELAXED) > 0) {
        w = __atomic_load_n(&shm->width, __ATOMIC_RELAXED);
        h = __atomic_load_n(&shm->height, __ATOMIC_RELAXED);
    }

    SDL_zero(mode);
    mode.format = SDL_PIXELFORMAT_RGBA8888;
    mode.w = w;
    mode.h = h;
    mode.refresh_rate = 60;

    if (SDL_AddBasicVideoDisplay(&mode) < 0) {
        return -1;
    }

    /* Mouse focus is established when creating the single game window. */
    return 0;
}

static void VML_VideoQuit(_THIS)
{
    g_vml_window = NULL;
}

static void VML_PumpEvents(_THIS)
{
    SDL_Window *window = g_vml_window;
    VmlSharedState *shm = vml_bridge_get_shm();

    if (!window || !window->driverdata) return;
    SDL_WindowData *data = (SDL_WindowData *)window->driverdata;

    if (shm) {
        static int quit_sent = 0;
        if (__atomic_load_n(&shm->quitRequested, __ATOMIC_ACQUIRE) && !quit_sent) {
            quit_sent = 1;
            SDL_Event e;
            SDL_zero(e);
            e.type = SDL_QUIT;
            SDL_PushEvent(&e);
        }

        uint32_t gen = __atomic_load_n(&shm->surfaceGeneration, __ATOMIC_ACQUIRE);
        if (gen != data->last_surface_gen) {
            data->last_surface_gen = gen;

            uint32_t s1, s2;
            uint64_t nwAddr = 0;
            int w = 0, h = 0;
            do {
                s1 = __atomic_load_n(&shm->surfaceSeq, __ATOMIC_ACQUIRE);
                if (s1 & 1u) continue;
                nwAddr = __atomic_load_n(&shm->nativeWindow, __ATOMIC_RELAXED);
                w = __atomic_load_n(&shm->width, __ATOMIC_RELAXED);
                h = __atomic_load_n(&shm->height, __ATOMIC_RELAXED);
                s2 = __atomic_load_n(&shm->surfaceSeq, __ATOMIC_ACQUIRE);
            } while (s1 != s2);

            ANativeWindow *nw = (ANativeWindow *)(uintptr_t)nwAddr;

            if (nw != data->native_window || (nw != NULL && data->egl_surface == EGL_NO_SURFACE)) {
#ifdef SDL_VIDEO_OPENGL_EGL
                if (data->egl_surface != EGL_NO_SURFACE) {
                    SDL_GL_MakeCurrent(window, NULL);
                    SDL_EGL_DestroySurface(_this, data->egl_surface);
                    data->egl_surface = EGL_NO_SURFACE;
                }
#endif
                data->native_window = nw;
                if (nw != NULL) {
                    int ew = ANativeWindow_getWidth(nw);
                    int eh = ANativeWindow_getHeight(nw);
                    if (ew > 0 && eh > 0) { w = ew; h = eh; }
#ifdef SDL_VIDEO_OPENGL_EGL
                    data->egl_surface = (EGLSurface)(uintptr_t)SDL_EGL_CreateSurface(_this, (NativeWindowType)nw);
                    if (data->egl_surface != EGL_NO_SURFACE && data->egl_context != NULL) {
                        SDL_EGL_MakeCurrent(_this, data->egl_surface, data->egl_context);
                    }
#endif
                }

                if (w > 0 && h > 0) {
                    window->w = w;
                    window->h = h;
                    SDL_SendWindowEvent(window, SDL_WINDOWEVENT_SIZE_CHANGED, w, h);
                }
            }
        }

        if (__atomic_load_n(&shm->paused, __ATOMIC_ACQUIRE) || data->egl_surface == EGL_NO_SURFACE) {
            /* Avoid busy-spinning while backgrounded or without a valid surface. */
            SDL_Delay(30);
        }
    }
}

static int VML_CreateWindow(_THIS, SDL_Window *window)
{
    SDL_WindowData *data;
    VmlSharedState *shm = vml_bridge_get_shm();

    int w = window->w > 0 ? window->w : 1280;
    int h = window->h > 0 ? window->h : 720;
    ANativeWindow *nw = NULL;

    if (shm) {
        uint32_t s1, s2;
        uint64_t nwAddr = 0;
        do {
            s1 = __atomic_load_n(&shm->surfaceSeq, __ATOMIC_ACQUIRE);
            if (s1 & 1u) continue;
            nwAddr = __atomic_load_n(&shm->nativeWindow, __ATOMIC_RELAXED);
            if (__atomic_load_n(&shm->width, __ATOMIC_RELAXED) > 0) {
                w = __atomic_load_n(&shm->width, __ATOMIC_RELAXED);
                h = __atomic_load_n(&shm->height, __ATOMIC_RELAXED);
            }
            s2 = __atomic_load_n(&shm->surfaceSeq, __ATOMIC_ACQUIRE);
        } while (s1 != s2);
        nw = (ANativeWindow *)(uintptr_t)nwAddr;
    }

    if (nw) {
        int ew = ANativeWindow_getWidth(nw);
        int eh = ANativeWindow_getHeight(nw);
        if (ew > 0 && eh > 0) { w = ew; h = eh; }
    }

    window->x = 0;
    window->y = 0;
    window->w = w;
    window->h = h;
    window->flags &= ~SDL_WINDOW_HIDDEN;
    window->flags |= SDL_WINDOW_SHOWN;
    SDL_SetMouseFocus(window);
    SDL_SetKeyboardFocus(window);

    data = (SDL_WindowData *)SDL_calloc(1, sizeof(SDL_WindowData));
    if (!data) {
        return SDL_OutOfMemory();
    }
    data->native_window = nw;
    data->last_surface_gen = shm ? __atomic_load_n(&shm->surfaceGeneration, __ATOMIC_RELAXED) : 0;

#ifdef SDL_VIDEO_OPENGL_EGL
    if ((window->flags & SDL_WINDOW_OPENGL) && nw != NULL) {
        /* Match ANativeWindow buffer format to chosen EGLConfig visual id (prevents EGL_BAD_MATCH). */
        if (SDL_EGL_ChooseConfig(_this) == 0 && _this->egl_data != NULL) {
            EGLint visualId = 1;
            _this->egl_data->eglGetConfigAttrib(_this->egl_data->egl_display, _this->egl_data->egl_config, EGL_NATIVE_VISUAL_ID, &visualId);
            ANativeWindow_setBuffersGeometry(nw, 0, 0, visualId);
        }
        data->egl_surface = SDL_EGL_CreateSurface(_this, (NativeWindowType)nw);
        if (data->egl_surface == EGL_NO_SURFACE) {
            __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "SDL_EGL_CreateSurface failed: %s", SDL_GetError());
        }
    }
#endif

    window->driverdata = data;
    g_vml_window = window;
    __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "Created vml window %dx%d (nw=%p)", w, h, (void *)nw);
    return 0;
}

static void VML_DestroyWindow(_THIS, SDL_Window *window)
{
    if (!window || !window->driverdata) return;
    SDL_WindowData *data = (SDL_WindowData *)window->driverdata;
#ifdef SDL_VIDEO_OPENGL_EGL
    if (data->egl_surface != EGL_NO_SURFACE) {
        SDL_GL_MakeCurrent(window, NULL);
        SDL_EGL_DestroySurface(_this, data->egl_surface);
        data->egl_surface = EGL_NO_SURFACE;
    }
#endif
    SDL_free(data);
    window->driverdata = NULL;
    if (g_vml_window == window) g_vml_window = NULL;
}

static void VML_SetWindowTitle(_THIS, SDL_Window *window)
{
    (void)window;
}

static int VML_GL_LoadLibrary(_THIS, const char *path)
{
    return SDL_EGL_LoadLibrary(_this, path, (NativeDisplayType)0, (EGLenum)0);
}

static void VML_GL_UnloadLibrary(_THIS)
{
    SDL_EGL_UnloadLibrary(_this);
}

static void *VML_GL_GetProcAddress(_THIS, const char *proc)
{
    return SDL_EGL_GetProcAddress(_this, proc);
}

static SDL_GLContext VML_GL_CreateContext(_THIS, SDL_Window *window)
{
    SDL_WindowData *data = (SDL_WindowData *)window->driverdata;
    if (!data || data->egl_surface == EGL_NO_SURFACE) {
        SDL_SetError("Cannot create GL context without valid Android surface");
        return NULL;
    }
    SDL_GLContext ctx = SDL_EGL_CreateContext(_this, data->egl_surface);
    if (ctx) {
        data->egl_context = ctx;
        SDL_EGL_MakeCurrent(_this, data->egl_surface, ctx);
    }
    return ctx;
}

static int VML_GL_MakeCurrent(_THIS, SDL_Window *window, SDL_GLContext context)
{
    if (!window || !context) {
        return SDL_EGL_MakeCurrent(_this, EGL_NO_SURFACE, NULL);
    }
    SDL_WindowData *data = (SDL_WindowData *)window->driverdata;
    if (!data || data->egl_surface == EGL_NO_SURFACE) {
        /* Surface temporarily unavailable; report success without touching EGL. */
        return 0;
    }
    return SDL_EGL_MakeCurrent(_this, data->egl_surface, context);
}

static void VML_GL_DeleteContext(_THIS, SDL_GLContext context)
{
    SDL_WindowData *data = g_vml_window ? (SDL_WindowData *)g_vml_window->driverdata : NULL;
    if (data && data->egl_context == context) {
        data->egl_context = NULL;
    }
    SDL_EGL_DeleteContext(_this, context);
}

static int VML_GL_SwapWindow(_THIS, SDL_Window *window)
{
    SDL_WindowData *data = (SDL_WindowData *)window->driverdata;
    if (!data || data->egl_surface == EGL_NO_SURFACE) {
        return 0;
    }
    return SDL_EGL_SwapBuffers(_this, data->egl_surface);
}

static void VML_GL_GetDrawableSize(_THIS, SDL_Window *window, int *w, int *h)
{
    SDL_WindowData *data = (SDL_WindowData *)window->driverdata;
    if (data && data->native_window) {
        int nw = ANativeWindow_getWidth(data->native_window);
        int nh = ANativeWindow_getHeight(data->native_window);
        if (nw > 0 && nh > 0) {
            if (w) *w = nw;
            if (h) *h = nh;
            return;
        }
    }
    if (w) *w = window->w;
    if (h) *h = window->h;
}

static int VML_SetClipboardText(_THIS, const char *text)
{
    VmlSharedState *shm = vml_bridge_get_shm();
    if (text && shm) {
        uint32_t len = (uint32_t)strlen(text);
        if (len >= VML_CLIPBOARD_MAX) len = VML_CLIPBOARD_MAX - 1;
        vml_seqlock_write_begin(&shm->clipboardSeq);
        memcpy(shm->clipboard, text, len);
        shm->clipboard[len] = '\0';
        __atomic_store_n(&shm->clipboardLen, len, __ATOMIC_RELAXED);
        vml_seqlock_write_end(&shm->clipboardSeq);

        vml_bridge_notify_art(VML_MSG_SET_CLIPBOARD, text, (int)len);
    }
    return 0;
}

static char *VML_GetClipboardText(_THIS)
{
    char buf[VML_CLIPBOARD_MAX];
    buf[0] = '\0';
    VmlSharedState *shm = vml_bridge_get_shm();
    if (shm) {
        uint32_t s1, s2;
        uint32_t len = 0;
        do {
            s1 = __atomic_load_n(&shm->clipboardSeq, __ATOMIC_ACQUIRE);
            if (s1 & 1u) continue;
            len = __atomic_load_n(&shm->clipboardLen, __ATOMIC_RELAXED);
            if (len >= VML_CLIPBOARD_MAX) len = VML_CLIPBOARD_MAX - 1;
            if (len > 0) memcpy(buf, shm->clipboard, len);
            buf[len] = '\0';
            s2 = __atomic_load_n(&shm->clipboardSeq, __ATOMIC_ACQUIRE);
        } while (s1 != s2);
    }
    return SDL_strdup(buf);
}

static SDL_bool VML_HasClipboardText(_THIS)
{
    VmlSharedState *shm = vml_bridge_get_shm();
    return (shm && __atomic_load_n(&shm->clipboardLen, __ATOMIC_RELAXED) > 0) ? SDL_TRUE : SDL_FALSE;
}

static SDL_bool VML_HasScreenKeyboardSupport(_THIS)
{
    return SDL_TRUE;
}

static void VML_ShowScreenKeyboard(_THIS, SDL_Window *window)
{
    (void)window;
    g_ime_shown = 1;
    vml_bridge_notify_art(VML_MSG_IME_SHOW, NULL, 0);
}

static void VML_HideScreenKeyboard(_THIS, SDL_Window *window)
{
    (void)window;
    g_ime_shown = 0;
    vml_bridge_notify_art(VML_MSG_IME_HIDE, NULL, 0);
}

static SDL_bool VML_IsScreenKeyboardShown(_THIS, SDL_Window *window)
{
    (void)window;
    return g_ime_shown ? SDL_TRUE : SDL_FALSE;
}

static void VML_StartTextInput(_THIS)
{
    g_ime_shown = 1;
    vml_bridge_notify_art(VML_MSG_IME_SHOW, NULL, 0);
}

static void VML_StopTextInput(_THIS)
{
    g_ime_shown = 0;
    vml_bridge_notify_art(VML_MSG_IME_HIDE, NULL, 0);
}

#endif /* SDL_VIDEO_DRIVER_VML */
