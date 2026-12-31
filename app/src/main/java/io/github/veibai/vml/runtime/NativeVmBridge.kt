package io.github.veibai.vml.runtime

import android.view.Surface

/**
 * JNI declarations backed by libvmlrunner.so (bundled in jniLibs).
 * Every JNI method is kept by R8 ProGuard rules (see app/proguard-rules.pro).
 */
object NativeVmBridge {

    var nativeLibraryLoadError: String? = null
        private set

    val isNativeLibraryLoaded: Boolean get() = nativeLibraryLoadError == null

    init {
        try {
            System.loadLibrary("vmlrunner")
        } catch (t: Throwable) {
            nativeLibraryLoadError = t.message ?: t.toString()
        }
    }

    @JvmStatic external fun nativeSetListener(listener: GameVmListener?)

    /** Returns [shmAddr, artFd, vmFd] or null on failure. */
    @JvmStatic external fun nativeCreateSession(dataDir: String): LongArray?

    @JvmStatic external fun nativeSetSurface(surface: Surface?, width: Int, height: Int)

    @JvmStatic external fun nativeSetClipboard(text: String)

    @JvmStatic external fun nativeSendInput(type: Int, a: Int, b: Int, c: Int, d: Int, text: String?)

    @JvmStatic external fun nativeSetPaused(paused: Boolean)

    @JvmStatic external fun nativeRequestQuit()

    @JvmStatic external fun nativeStartJvm(config: Array<String>, extraJvmArgs: Array<String>, gameArgs: Array<String>): Boolean

    @JvmStatic external fun nativeDestroySession()

    // Protocol constants matching vml_shared.h
    const val MSG_TOUCH_DOWN = 1
    const val MSG_TOUCH_MOVE = 2
    const val MSG_TOUCH_UP = 3
    const val MSG_MOUSE_MOVE = 4
    const val MSG_MOUSE_BUTTON = 5
    const val MSG_MOUSE_WHEEL = 6
    const val MSG_KEY = 7
    const val MSG_TEXT = 8

    const val SDL_BUTTON_LEFT = 1
    const val SDL_BUTTON_MIDDLE = 2
    const val SDL_BUTTON_RIGHT = 3
}
