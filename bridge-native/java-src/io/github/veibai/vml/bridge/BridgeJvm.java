package io.github.veibai.vml.bridge;

/**
 * Native IPC methods implemented inside libsdl-arc.so.
 *
 * This class is loaded by HotSpot's AppClassLoader from veimind-bridge.jar, the same
 * classloader that later loads SDL.java / Buffers.java from Mindustry.jar, ensuring
 * JNI library ownership is bound to the correct classloader.
 */
public final class BridgeJvm {
    private BridgeJvm(){}

    public static final int MSG_OPEN_URL = 101;
    public static final int MSG_OPEN_FOLDER = 102;
    public static final int MSG_STATUS_TEXT = 105;

    public static native int nativeAttach(long shmAddr, int sockFd);
    public static native int nativePrepareSdl();

    public static native void nativeSend(int type, String text);

    public static void sendOpenUrl(String url){
        nativeSend(MSG_OPEN_URL, url);
    }

    public static void sendOpenFolder(String path){
        nativeSend(MSG_OPEN_FOLDER, path);
    }

    public static void sendStatus(String text){
        nativeSend(MSG_STATUS_TEXT, text);
    }
}
