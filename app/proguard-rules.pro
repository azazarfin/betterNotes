# BetterNotes R8 / ProGuard rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Kotlinx Serialization models & sync DTOs
-keep class kotlinx.serialization.** { *; }
-keep class com.betternotes.app.domain.model.** { *; }
-keep class com.betternotes.app.data.sync.** { *; }
-keep class com.betternotes.app.data.local.** { *; }

# Keep @Serializable companions and generated serializers
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    public static ** serializer(...);
}

# PdfBox-Android uses reflection for fonts & PDF filters
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.naming.**
