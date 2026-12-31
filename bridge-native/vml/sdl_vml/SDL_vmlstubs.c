/*
 * Minimal no-op replacements for SDL's Android JNI helper functions referenced from
 * generic C files (SDL_systhread.c, SDL_video.c, SDL_getenv.c) via #ifdef __ANDROID__.
 * Our "vml" driver runs on HotSpot threads without ART SDLActivity, so these JNI
 * helpers are intentionally inert.
 */
#include "../../SDL_internal.h"

#ifdef SDL_VIDEO_DRIVER_VML

#include "SDL.h"

SDL_bool Android_JNI_ShouldMinimizeOnFocusLoss(void)
{
    return SDL_FALSE;
}

void Android_JNI_GetManifestEnvironmentVariables(void)
{
    /* Environment variables are already set via setenv() before JVM creation. */
}

int Android_JNI_SetupThread(void)
{
    /* Thread naming via JNI is only relevant for ART threads. */
    return 0;
}

#endif /* SDL_VIDEO_DRIVER_VML */
