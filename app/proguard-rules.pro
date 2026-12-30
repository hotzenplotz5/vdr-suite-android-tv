# Keep kotlinx.serialization serializers & Retrofit API contracts
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class de.vdrsuite.tv.core.network.dto.**$$serializer { *; }
-keepclassmembers class de.vdrsuite.tv.core.network.dto.** {
    *** Companion;
}
-keepclasseswithmembers class de.vdrsuite.tv.core.network.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Retrofit
-keepattributes Signature, Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
