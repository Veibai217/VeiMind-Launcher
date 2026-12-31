# VeiMind Launcher ProGuard / R8 rules.

# Keep JNI bridge methods and classes called from native code via JNI Invocation API.
-keep class io.github.veibai.vml.runtime.NativeVmBridge { *; }
-keep class io.github.veibai.vml.runtime.GameVmListener { *; }
-keep class * implements io.github.veibai.vml.runtime.GameVmListener { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep data classes used by org.json reflective construction if any (we parse manually, safe default).
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Suppress warnings for optional Java modules inside runtime tooling (not bundled in APK).
-dontwarn java.awt.**
-dontwarn org.lwjgl.**
