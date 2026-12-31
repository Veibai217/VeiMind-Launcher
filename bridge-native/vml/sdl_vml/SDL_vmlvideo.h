/* VeiMind custom SDL2 Android EGL video driver ("vml") - pure C, zero Java JNI dependency. */
#ifndef SDL_vmlvideo_h_
#define SDL_vmlvideo_h_

#include "../../SDL_internal.h"

#ifdef SDL_VIDEO_DRIVER_VML

#include "../SDL_sysvideo.h"
#include "../SDL_egl_c.h"
#include <android/native_window.h>
#include "vml_shared.h"

#ifdef __cplusplus
extern "C" {
#endif

typedef struct SDL_WindowData
{
#ifdef SDL_VIDEO_OPENGL_EGL
    EGLSurface egl_surface;
    EGLContext egl_context;
#endif
    ANativeWindow *native_window;
    uint32_t last_surface_gen;
} SDL_WindowData;

extern VideoBootStrap VML_bootstrap;

/* Hooks implemented by bridge_jni.cpp (linked into the same libsdl-arc.so). */
extern VmlSharedState *vml_bridge_get_shm(void);
extern void vml_bridge_notify_art(int type, const void *payload, int payloadLen);

#ifdef __cplusplus
}
#endif

#endif /* SDL_VIDEO_DRIVER_VML */
#endif /* SDL_vmlvideo_h_ */
