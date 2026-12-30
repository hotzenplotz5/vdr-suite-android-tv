# Consumer ProGuard rules for core:network (DTOs + kotlinx.serialization + Retrofit)
-keep,includedescriptorclasses class de.vdrsuite.tv.core.network.dto.**$$serializer { *; }
-keepclassmembers class de.vdrsuite.tv.core.network.dto.** {
    *** Companion;
}
-keepclasseswithmembers class de.vdrsuite.tv.core.network.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}
