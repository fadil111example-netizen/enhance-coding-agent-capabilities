# Aturan ProGuard/R8 (minify dimatikan secara default).
-keepattributes *Annotation*, InnerClasses
-dontwarn org.slf4j.**
-keep,includedescriptorclasses class com.nexus.agent.**$$serializer { *; }
-keepclassmembers class com.nexus.agent.** {
    *** Companion;
}
-keepclasseswithmembers class com.nexus.agent.** {
    kotlinx.serialization.KSerializer serializer(...);
}
