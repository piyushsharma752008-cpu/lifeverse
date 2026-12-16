# LIFEVERSE R8 / ProGuard Rules

# Preserve kotlinx.serialization metadata and serializers (used by Navigation 3 NavKeys and event payloads)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.lifeverse.**$$serializer { *; }
-keepclassmembers class com.lifeverse.** {
    *** Companion;
}
-keepclasseswithmembers class com.lifeverse.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Navigation 3 NavKey implementations
-keep class * implements androidx.navigation3.runtime.NavKey { *; }
