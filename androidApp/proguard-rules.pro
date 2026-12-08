# Preserve kotlinx.serialization DTOs used across the BFF contract
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.pixelair.contract.**$$serializer { *; }
-keepclassmembers class com.pixelair.contract.** {
    *** Companion;
}
-keepclasseswithmembers class com.pixelair.contract.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp CertificatePinner & Ktor CIO/OkHttp engines
-dontwarn okhttp3.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
