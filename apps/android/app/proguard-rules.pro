# Keep kotlinx.serialization generated serializers across all packages
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt
-keep,includedescriptorclasses @kotlinx.serialization.Serializable class ** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers class dev.yorozuya.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep WebView @JavascriptInterface bridge methods for Pocket Custom Tools
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep sherpa-onnx & ONNX Runtime JNI classes and native bridge signatures intact
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class ai.onnxruntime.** { *; }

# Keep AndroidX / OkHttp / ML Kit optional warning noise clean
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.StringConcatFactory
