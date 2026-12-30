# Consumer ProGuard rules for core:security (Tink + Keystore + kotlinx.serialization)
-keep class com.google.crypto.tink.** { *; }
-keep,includedescriptorclasses class de.vdrsuite.tv.core.security.**$$serializer { *; }
-keepclassmembers class de.vdrsuite.tv.core.security.** {
    *** Companion;
}
-keepclasseswithmembers class de.vdrsuite.tv.core.security.** {
    kotlinx.serialization.KSerializer serializer(...);
}
