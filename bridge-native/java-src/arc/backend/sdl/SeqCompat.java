package arc.backend.sdl;

import java.lang.reflect.Method;

/**
 * Compatibility shim for calling arc.struct.Seq.add(Object) across Arc versions.
 *
 * Arc in Mindustry v135 returns void from Seq.add(T) while newer Arc (v146/v157/v160.9)
 * returns Seq&lt;T&gt; (fluent API). Calling .add() directly from Java bytecode binds to a specific
 * JVM method descriptor (Larc/struct/Seq; vs V) and throws NoSuchMethodError on mismatched versions.
 * Reflection Method.invoke resolves by name + parameter types and ignores return type, so it
 * works on both. Used only at startup or per IME composition event (negligible frequency).
 */
final class SeqCompat {
    private static volatile Method cachedAddMethod;

    private SeqCompat() {}

    static void add(Object seq, Object item) {
        if (seq == null) return;
        Method m = cachedAddMethod;
        try {
            if (m == null || !m.getDeclaringClass().isAssignableFrom(seq.getClass())) {
                synchronized (SeqCompat.class) {
                    m = cachedAddMethod;
                    if (m == null || !m.getDeclaringClass().isAssignableFrom(seq.getClass())) {
                        for (Method cand : seq.getClass().getMethods()) {
                            Class<?>[] pt = cand.getParameterTypes();
                            if (cand.getName().equals("add") && pt.length == 1 && pt[0] == Object.class) {
                                m = cand;
                                cachedAddMethod = m;
                                break;
                            }
                        }
                    }
                }
            }
            if (m != null) m.invoke(seq, item);
        } catch (Throwable ignored) {
        }
    }
}
