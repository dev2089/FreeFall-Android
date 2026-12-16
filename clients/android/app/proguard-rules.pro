# Keep Android component entry points and standard annotations/stack traces.
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature, SourceFile, LineNumberTable
-keep class run.freefall.android.MainActivity { *; }
-keep class run.freefall.android.accessibility.PhoneAccessibilityService { *; }
-keep class run.freefall.android.service.AgentForegroundService { *; }

# Suppress harmless warnings from optional OkHttp/Conscrypt/BouncyCastle platform hooks.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
