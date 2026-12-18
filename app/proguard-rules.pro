# JNI symbols in libwg-go.so are bound to these exact class and method names.
-keep class org.amnezia.awg.GoBackend { native <methods>; }
-keep class org.amnezia.awg.backend.GoBackend$VpnService { *; }
-keep class org.amnezia.awg.** { *; }

# OkHttp optional platform integrations.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Keep annotations used by Kotlin/Compose runtime.
-keepattributes *Annotation*, InnerClasses, Signature
