# Lumen R8 keep rules (WP6).
# The app relies heavily on reflection, hidden-API bypass, Shizuku and AIDL — keep those entry points.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn org.lsposed.hiddenapibypass.**
-dontwarn rikka.shizuku.**

# Shizuku runtime (API + provider) — must not be renamed/stripped
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

# Hidden-API bypass used to call @hide framework methods
-keep class org.lsposed.hiddenapibypass.** { *; }

# Our platform layer is reflective/AIDL-driven; keep names and Binder/AIDL stubs
-keep class dev.lumen.core.** { *; }
-keep class * extends android.os.Binder { *; }
