# Keep kotlinx.serialization generated serializers for spec models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class dev.yorozuya.app.core.model.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
