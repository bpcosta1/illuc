# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.illuc.android.data.api.**$$serializer { *; }
-keepclassmembers class app.illuc.android.data.api.** {
    *** Companion;
}
-keepclasseswithmembers class app.illuc.android.data.api.** {
    kotlinx.serialization.KSerializer serializer(...);
}
