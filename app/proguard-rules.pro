# Called from C++ or by name.
-keep class io.github.joynix28.camera.hunt.ShellService { public <init>(android.content.Context); }
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
