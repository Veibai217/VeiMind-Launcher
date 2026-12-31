/*
 * VeiMind Launcher - Shared IPC protocol between ART host and embedded HotSpot JVM.
 *
 * Design constraints:
 * - ART (Android Runtime) and HotSpot (OpenJDK on bionic) are two separate JavaVMs
 *   living inside the same Linux process address space.
 * - We NEVER pass jobject / JNIEnv / JavaVM pointers across the two VMs.
 * - The ONLY shared state is:
 *     1) A POSIX mmap(MAP_SHARED|MAP_ANONYMOUS) page (pointer address is process-global).
 *     2) A full-duplex AF_UNIX socketpair (FD integers are process-global).
 *     3) ANativeWindow* C pointers (native C structs, never Java objects).
 * - All cross-thread/cross-namespace counters use GCC/Clang __atomic builtins so
 *   both C11 and C++17 translation units share identical semantics.
 */
#ifndef VML_SHARED_H
#define VML_SHARED_H

#include <stdint.h>
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

#define VML_MAGIC 0x564D4C31u /* "VML1" */
#define VML_CLIPBOARD_MAX 16384
#define VML_MAX_MSG_PAYLOAD (256 * 1024)
#define VML_SHM_BYTES (64 * 1024)

typedef struct VmlMsg {
    int32_t type;
    int32_t len;      /* payload byte count after header (0 <= len <= VML_MAX_MSG_PAYLOAD) */
    int32_t args[6];  /* fixed inline arguments */
} VmlMsg;             /* sizeof == 32 bytes */

enum {
    /* ART -> HotSpot */
    VML_MSG_TOUCH_DOWN       = 1, /* args: x, y, sdlButton(1=left,3=right), unused */
    VML_MSG_TOUCH_MOVE       = 2, /* args: x, y */
    VML_MSG_TOUCH_UP         = 3, /* args: x, y, sdlButton */
    VML_MSG_MOUSE_MOVE       = 4, /* args: x, y */
    VML_MSG_MOUSE_BUTTON     = 5, /* args: x, y, sdlButton, down(1/0) */
    VML_MSG_MOUSE_WHEEL      = 6, /* args: scrollX, scrollY */
    VML_MSG_KEY              = 7, /* args: sdlScancode, down(1/0), repeat(1/0) */
    VML_MSG_TEXT             = 8, /* payload: UTF-8 bytes, args[0] = byte length */
    VML_MSG_PAUSE            = 9, /* lifecycle pause requested */
    VML_MSG_RESUME           = 10,/* lifecycle resume requested */
    VML_MSG_QUIT             = 11,/* graceful quit (also sets shm->quitRequested) */

    /* HotSpot -> ART */
    VML_MSG_OPEN_URL         = 101, /* payload: UTF-8 URL */
    VML_MSG_OPEN_FOLDER      = 102, /* payload: UTF-8 absolute path */
    VML_MSG_IME_SHOW         = 103,
    VML_MSG_IME_HIDE         = 104,
    VML_MSG_STATUS_TEXT      = 105, /* payload: UTF-8 status message for launcher HUD */
    VML_MSG_GAME_EXITING     = 106, /* game loop finished */
    VML_MSG_SET_CLIPBOARD    = 107  /* payload: UTF-8 text to put on Android clipboard */
};

typedef struct VmlSharedState {
    uint32_t magic;
    int32_t width;
    int32_t height;
    uint64_t nativeWindow;          /* ANativeWindow* address (read under surfaceSeq seqlock) */
    uint32_t surfaceSeq;            /* seqlock: odd=writing, even=stable */
    uint32_t surfaceGeneration;     /* bumped on every surface create/resize/destroy */
    uint32_t paused;                /* 1 when app backgrounded */
    uint32_t quitRequested;         /* 1 to inject SDL_QUIT */
    uint32_t clipboardSeq;          /* seqlock for clipboard string */
    uint32_t clipboardLen;
    char clipboard[VML_CLIPBOARD_MAX];
} VmlSharedState;

static inline void vml_seqlock_write_begin(uint32_t *seq) {
    __atomic_add_fetch(seq, 1u, __ATOMIC_SEQ_CST);
}
static inline void vml_seqlock_write_end(uint32_t *seq) {
    __atomic_add_fetch(seq, 1u, __ATOMIC_SEQ_CST);
}

#ifdef __cplusplus
} /* extern "C" */
#endif

#endif /* VML_SHARED_H */
