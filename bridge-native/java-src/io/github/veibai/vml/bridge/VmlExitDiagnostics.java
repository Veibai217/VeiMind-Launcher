package io.github.veibai.vml.bridge;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.Permission;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * In-JVM crash & exit black-box recorder.
 *
 * Why this exists:
 * Mindustry's CrashHandler (and ErrorDialog) call System.exit(...) right after handling an
 * error. HotSpot's Shutdown.exit -> halt() terminates the whole Linux process immediately,
 * which previously meant:
 *   1) The native stdout pipe pump thread and ART handler never flushed the last lines into vm_stdout.log.
 *   2) running_game.json was never cleared, so the launcher misreported every exit (even exit 0) as an unclean crash.
 *   3) Mindustry's own crash_<date>.txt written into .local/share/Mindustry/ was never read by the launcher.
 *
 * This helper intercepts System.exit via SecurityManager.checkExit (enabled with
 * -Djava.security.manager=allow), wraps the thread default UncaughtExceptionHandler, and registers
 * a JVM shutdown hook. Every report is BOTH written directly to a synced file on disk AND pushed
 * over the bridge socketpair IPC to ART, so neither pipe loss nor process death can hide the cause.
 */
final class VmlExitDiagnostics {
    private static final Object LOCK = new Object();
    private static final Set<Throwable> reportedThrowables =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<Throwable, Boolean>()));

    private VmlExitDiagnostics() {}

    static void install(final File dataDir) {
        final File crashDir = new File(dataDir, "crashes");
        crashDir.mkdirs();

        // 1. Shutdown hook: runs synchronously before JVM halt on any orderly exit (never on SIGKILL).
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        StringBuilder sb = new StringBuilder();
                        sb.append("JVM orderly shutdown hook executed at ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new Date())).append('\n');
                        File mc = findLatestMindustryCrash(dataDir);
                        if (mc != null && System.currentTimeMillis() - mc.lastModified() < 5L * 60_000L) {
                            sb.append("\n=== Mindustry crash report: ").append(mc.getAbsolutePath()).append(" ===\n");
                            sb.append(readCapped(mc, 40_000));
                        }
                        writeFileSync(new File(crashDir, "vml-shutdown-hook.txt"), sb.toString());
                    } catch (Throwable ignored) {}
                }
            }, "VML-ShutdownHook"));
        } catch (Throwable ignored) {}

        // 2. Keep our uncaught-exception wrapper outermost even if Mindustry replaces default handler later.
        Thread watcher = new Thread(new Runnable() {
            @Override public void run() {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        Thread.UncaughtExceptionHandler cur = Thread.getDefaultUncaughtExceptionHandler();
                        if (!(cur instanceof VmlUncaughtWrapper)) {
                            synchronized (VmlExitDiagnostics.class) {
                                Thread.UncaughtExceptionHandler latest = Thread.getDefaultUncaughtExceptionHandler();
                                if (!(latest instanceof VmlUncaughtWrapper)) {
                                    Thread.setDefaultUncaughtExceptionHandler(new VmlUncaughtWrapper(latest, dataDir, crashDir));
                                }
                            }
                        }
                        Thread.sleep(150L);
                    } catch (InterruptedException ie) {
                        return;
                    } catch (Throwable ignored) {}
                }
            }
        }, "VML-UncaughtWatcher");
        watcher.setDaemon(true);
        watcher.start();

        // 3. Intercept System.exit(status) before shutdown hooks / halt() run.
        try {
            final File fDataDir = dataDir;
            final File fCrashDir = crashDir;
            System.setSecurityManager(new SecurityManager() {
                @Override public void checkPermission(Permission perm) {}
                @Override public void checkPermission(Permission perm, Object context) {}
                @Override public void checkPackageAccess(String pkg) {}
                @Override public void checkPackageDefinition(String pkg) {}

                @Override public void checkExit(int status) {
                    try {
                        reportSystemExit(status, fDataDir, fCrashDir);
                    } catch (Throwable t) {
                        System.err.println("[VeiMind] Exit diagnostic failed: " + t);
                    }
                    // Always allow the exit to proceed normally afterwards (no infinite loops).
                }
            });
        } catch (Throwable t) {
            System.out.println("[VeiMind] SecurityManager exit interceptor unavailable: " + t);
        }
    }

    private static void reportSystemExit(int status, File dataDir, File crashDir) throws Exception {
        synchronized (LOCK) {
            File existing = new File(crashDir, "vml-jvm-exit.txt");
            if (existing.isFile() && System.currentTimeMillis() - existing.lastModified() < 1500L) {
                return; // Already recorded this exact exit moment
            }

            Throwable callerProbe = new Throwable("System.exit(" + status + ") caller stack");
            StackTraceElement[] rawFrames = callerProbe.getStackTrace();
            List<StackTraceElement> frames = new ArrayList<>();
            for (StackTraceElement f : rawFrames) {
                String cn = f.getClassName();
                if (cn.equals("java.lang.SecurityManager")
                        || cn.startsWith("io.github.veibai.vml.bridge.VmlExitDiagnostics")
                        || (cn.equals("java.lang.Runtime") && f.getMethodName().equals("exit"))
                        || (cn.equals("java.lang.System") && f.getMethodName().equals("exit"))) {
                    continue;
                }
                frames.add(f);
            }

            StringBuilder traceSb = new StringBuilder();
            for (int i = 0; i < Math.min(frames.size(), 48); i++) {
                traceSb.append("    at ").append(frames.get(i).toString()).append('\n');
            }

            File mc = findLatestMindustryCrash(dataDir);
            String mcText = null;
            if (mc != null && System.currentTimeMillis() - mc.lastModified() < 5L * 60_000L) {
                mcText = readCapped(mc, 48_000);
            }

            StringBuilder full = new StringBuilder();
            full.append("VeiMind intercepted System.exit(").append(status).append(") at ")
                .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new Date())).append('\n');
            full.append("Exit caller thread: ").append(Thread.currentThread().getName()).append('\n');
            full.append("\n=== System.exit caller stack trace ===\n").append(traceSb);
            if (mcText != null) {
                full.append("\n=== Mindustry crash report file: ").append(mc.getAbsolutePath()).append(" ===\n").append(mcText);
            }
            String fullText = full.toString();
            writeFileSync(new File(crashDir, "vml-jvm-exit.txt"), fullText);
            if (mcText != null) {
                writeFileSync(new File(crashDir, "vml-mindustry-crash-latest.txt"), mcText);
            }

            // Send concise copy to ART over the bridge socketpair immediately.
            StringBuilder ipc = new StringBuilder();
            ipc.append("code=").append(status).append(", thread=").append(Thread.currentThread().getName()).append('\n');
            ipc.append(traceSb);
            if (mcText != null) {
                ipc.append("\n--- Mindustry crash report (").append(mc.getName()).append(") ---\n");
                ipc.append(mcText, 0, Math.min(mcText.length(), 3600));
            }
            String ipcText = ipc.length() > 7500 ? ipc.substring(0, 7500) : ipc.toString();
            BridgeJvm.sendStatus("[VML-JVM-EXIT] " + ipcText);
            System.err.flush();
            System.out.flush();
        }
    }

    private static final class VmlUncaughtWrapper implements Thread.UncaughtExceptionHandler {
        private final Thread.UncaughtExceptionHandler delegate;
        private final File dataDir;
        private final File crashDir;

        VmlUncaughtWrapper(Thread.UncaughtExceptionHandler delegate, File dataDir, File crashDir) {
            this.delegate = delegate;
            this.dataDir = dataDir;
            this.crashDir = crashDir;
        }

        @Override public void uncaughtException(Thread t, Throwable e) {
            try {
                boolean first = reportedThrowables.add(e);
                if (first) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    PrintWriter pw = new PrintWriter(new OutputStreamWriter(baos, StandardCharsets.UTF_8), true);
                    pw.append("VeiMind uncaught exception on thread: ").append(t.getName()).append('\n');
                    e.printStackTrace(pw);
                    pw.flush();
                    String trace = new String(baos.toByteArray(), StandardCharsets.UTF_8);

                    writeFileSync(new File(crashDir, "vml-uncaught-latest.txt"), trace);
                    String msg = trace.length() > 7000 ? trace.substring(0, 7000) : trace;
                    BridgeJvm.sendStatus("[VML-JVM-CRASH] " + msg);
                }
            } catch (Throwable ignored) {}

            if (delegate != null && delegate != this) {
                try {
                    delegate.uncaughtException(t, e);
                    return;
                } catch (Throwable inner) {
                    inner.printStackTrace(System.err);
                }
            }
            System.err.println("[VeiMind] Uncaught exception (default fallback):");
            e.printStackTrace(System.err);
        }
    }

    static File findLatestMindustryCrash(File dataDir) {
        List<File> candidates = new ArrayList<>();
        String xdg = System.getenv("XDG_DATA_HOME");

        File[] dirs = new File[]{
            new File(dataDir, ".local/share/Mindustry"),
            new File(dataDir, ".local/share/Mindustry/crashes"),
            new File(dataDir, "crashes"),
            xdg != null ? new File(xdg, "Mindustry") : null,
            dataDir
        };

        for (File dir : dirs) {
            if (dir == null || !dir.isDirectory()) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile() || !f.getName().endsWith(".txt")) continue;
                String n = f.getName();
                // Match Mindustry's crash_MM_dd_yyyy_HH_mm_ss.txt and crashes/crash-report-*.txt,
                // excluding our own vml-* diagnostic files.
                if (n.startsWith("vml-")) continue;
                if (n.startsWith("crash_") || n.startsWith("crash-report") || n.startsWith("crash-")) {
                    candidates.add(f);
                }
            }
        }
        File best = null;
        for (File f : candidates) {
            if (best == null || f.lastModified() > best.lastModified()) best = f;
        }
        return best;
    }

    static String readCapped(File f, int maxChars) {
        try {
            byte[] bytes = Files.readAllBytes(f.toPath());
            String s = new String(bytes, StandardCharsets.UTF_8);
            if (s.length() > maxChars) {
                // Keep both the beginning (message & top stack frames) and end (caused-by tail)
                int head = maxChars * 2 / 3;
                int tail = maxChars / 3;
                return s.substring(0, head) + "\n...(truncated)...\n" + s.substring(s.length() - tail);
            }
            return s;
        } catch (Throwable t) {
            return "(failed to read file: " + t + ")";
        }
    }

    static void writeFileSync(File target, String content) {
        FileOutputStream fos = null;
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            fos = new FileOutputStream(target, false);
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            try { fos.getFD().sync(); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Throwable ignored) {}
            }
        }
    }
}
