package io.github.veibai.vml.bridge;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Entry point executed inside the embedded HotSpot JVM before Mindustry's DesktopLauncher.main.
 *
 * Why a bootstrap class instead of invoking {@code -jar Mindustry.jar} directly:
 * 1. Mindustry.jar bundles glibc Linux/Win/macOS native libraries (e.g. libsdl-arc64.so,
 *    libarcarm64.so) that CANNOT be dlopen'd by Android's bionic linker.
 *    By marking our preloaded libraries via SharedLibraryLoader.setLoaded after loading our Android
 *    bionic libraries via System.load(absolutePath), Arc skips extracting glibc binaries.
 * 2. Loading everything through the system AppClassLoader guarantees HotSpot resolves
 *    JNI native methods (arc.util.Buffers, arc.graphics.Pixmap, arc.freetype.FreeType,
 *    arc.backend.sdl.jni.SDL/SDLGL) in the exact classloader that owns the loaded handles.
 * 3. Enforces writable per-instance data directories (mindustry.data.dir, user.home) and
 *    defaults OpenGL ES profile (-gl 3.0) unless the user supplied -gl explicitly.
 */
public final class GameBootstrap {
    private GameBootstrap(){}

    /**
     * Reflectively marks a library as already loaded in arc.util.SharedLibraryLoader so it skips
     * extracting desktop glibc binaries. Uses reflection so older/custom JARs without this class
     * do not fail with NoClassDefFoundError during bootstrap.
     */
    private static void markLibraryLoaded(String name){
        try {
            Class<?> cls = Class.forName("arc.util.SharedLibraryLoader", false, GameBootstrap.class.getClassLoader());
            Method m = cls.getMethod("setLoaded", String.class);
            m.invoke(null, name);
        } catch (ClassNotFoundException cnfe) {
            System.out.println("[VeiMind] arc.util.SharedLibraryLoader not present in this JAR (skipped markLoaded for " + name + ")");
        } catch (Throwable t) {
            System.err.println("[VeiMind] Warning: SharedLibraryLoader.setLoaded(" + name + ") failed: " + t);
        }
    }

    public static void main(String[] args){
        long t0 = System.currentTimeMillis();
        System.out.println("[VeiMind] GameBootstrap starting. Java version: " + System.getProperty("java.version"));

        String nativeLibDir = System.getProperty("vml.nativelib", "");
        String shmProp = System.getProperty("vml.shm", "0");
        String sockProp = System.getProperty("vml.sock", "-1");

        if(nativeLibDir.isEmpty()){
            throw new IllegalStateException("Missing -Dvml.nativelib property required to locate Android bridge libraries");
        }

        long shmAddr = Long.decode(shmProp);
        int sockFd = Integer.parseInt(sockProp);

        // 1. Load SDL + custom "vml" video driver + JNI bridge first.
        loadSo(new File(nativeLibDir, "libsdl-arc.so"));
        BridgeJvm.nativePrepareSdl();
        int attached = BridgeJvm.nativeAttach(shmAddr, sockFd);
        System.out.println("[VeiMind] Bridge JNI attached: " + (attached == 1));

        // 2. Load Arc core bionic natives (stb_image, Buffers memcpy/malloc, NativeUtils, SoLoud OpenSL ES).
        loadSo(new File(nativeLibDir, "libarc.so"));
        markLibraryLoaded("arc");

        // 3. Load FreeType bionic natives for desktop font generation.
        loadSo(new File(nativeLibDir, "libarc-freetype.so"));
        markLibraryLoaded("arc-freetype");

        // 4. Prevent SDL.java <clinit> from extracting desktop glibc libSDL2/libsdl-arc.
        markLibraryLoaded("sdl-arc");

        // 5. Ensure per-instance writable directory layout exists.
        String dataDir = System.getProperty("mindustry.data.dir");
        if(dataDir != null && !dataDir.isEmpty()){
            VmlExitDiagnostics.install(new File(dataDir));
            System.out.println("[VeiMind] JVM exit & uncaught-exception black-box recorder installed.");

            System.setProperty("user.home", dataDir);
            File root = new File(dataDir);
            String[] subdirs = {"", "tmp", "mods", "saves", "maps", "schematics", "screenshots", "crashes", ".local/share"};
            for(String sub : subdirs){
                File dir = sub.isEmpty() ? root : new File(root, sub);
                if(!dir.exists() && !dir.mkdirs()){
                    System.err.println("[VeiMind] Warning: could not create directory " + dir);
                }
            }
        }

        // 6. Default OpenGL ES 3.0 profile unless user explicitly specified -gl.
        List<String> finalArgs = new ArrayList<>(Arrays.asList(args));
        boolean hasGl = false;
        for(String a : finalArgs){
            if("-gl".equalsIgnoreCase(a)) { hasGl = true; break; }
        }
        if(!hasGl){
            finalArgs.add("-gl");
            finalArgs.add("3.0");
        }

        System.out.println("[VeiMind] Android natives loaded in " + (System.currentTimeMillis() - t0) + "ms. Starting DesktopLauncher...");
        BridgeJvm.sendStatus("正在启动 Mindustry 主程序…");

        try{
            ClassLoader cl = GameBootstrap.class.getClassLoader();
            Class<?> launcher = Class.forName("mindustry.desktop.DesktopLauncher", true, cl);
            Method m = launcher.getMethod("main", String[].class);
            m.invoke(null, (Object) finalArgs.toArray(new String[0]));
        }catch(Throwable t){
            Throwable cause = (t instanceof InvocationTargetException && t.getCause() != null) ? t.getCause() : t;
            System.err.println("[VeiMind] Fatal error in DesktopLauncher:");
            cause.printStackTrace(System.err);
            try{
                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                java.io.PrintWriter pw = new java.io.PrintWriter(new java.io.OutputStreamWriter(baos, java.nio.charset.StandardCharsets.UTF_8), true);
                cause.printStackTrace(pw);
                pw.flush();
                String trace = new String(baos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                File outDir = dataDir != null ? new File(new File(dataDir, "crashes"), "") : null;
                if(outDir != null){
                    VmlExitDiagnostics.writeFileSync(new File(outDir, "vml-bootstrap-crash.txt"), trace);
                }
                BridgeJvm.sendStatus("[VML-JVM-CRASH] " + trace.substring(0, Math.min(trace.length(), 7000)));
            }catch(Throwable ignored){}
            BridgeJvm.sendStatus("Mindustry 异常退出: " + cause.getClass().getSimpleName());
            throw new RuntimeException(cause);
        }
    }

    private static void loadSo(File f){
        if(!f.isFile()){
            throw new UnsatisfiedLinkError("Required Android bridge library missing: " + f.getAbsolutePath());
        }
        System.load(f.getAbsolutePath());
        System.out.println("[VeiMind] System.load OK: " + f.getName());
    }
}
