-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes *Annotation*
-keep class com.instaflow.hasyim56.core.network.dto.** { *; }
-keep class com.instaflow.hasyim56.core.network.*Dto** { *; }
-keep class com.instaflow.hasyim56.core.update.** { *; }
-keep class com.instaflow.hasyim56.core.security.** { *; }
-keep class com.chaquo.python.** { *; }
-keep class com.instaflow.hasyim56.capacitor.hasyim56.** { *; }
-keep class com.instaflow.hasyim56.core.worker.** { *; }
-keep class com.instaflow.hasyim56.subtitle.whisper.** { *; }
-keep class com.instaflow.hasyim56.subtitle.tinyasr.** { *; }
-keep class com.instaflow.hasyim56.subtitle.ffmpeg.** { *; }
-keep class com.instaflow.hasyim56.subtitle.SubtitleWorker { *; }
-keep interface com.instaflow.hasyim56.subtitle.whisper.WhisperProgressListener { *; }
-keep class * implements com.instaflow.hasyim56.subtitle.whisper.WhisperProgressListener { *; }
-keep class com.arthenica.ffmpegkit.** { *; }
-keep class com.arthenica.smartexception.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep @com.getcapacitor.annotation.CapacitorPlugin public class * {
    @com.getcapacitor.PluginMethod public <methods>;
    @com.getcapacitor.annotation.ActivityCallback public <methods>;
    @com.getcapacitor.annotation.PermissionCallback public <methods>;
}
-keep class com.google.mlkit.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
-dontwarn okhttp3.**
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn javax.annotation.**
-dontwarn com.arthenica.ffmpegkit.**
-dontwarn com.arthenica.smartexception.**
