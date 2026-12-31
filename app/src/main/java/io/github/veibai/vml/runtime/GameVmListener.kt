package io.github.veibai.vml.runtime

/**
 * Implemented on the ART (Android Runtime) side and called from native threads inside
 * libvmlrunner.so. Implementations must post to the Android main thread for UI work.
 */
interface GameVmListener {
    fun onLog(line: String)

    fun onEvent(type: String, message: String)
}
