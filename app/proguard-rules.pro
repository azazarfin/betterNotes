# BetterNotes R8 / ProGuard rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Keep @Serializable companions and generated serializers (kotlinx-serialization consumer rules handle models)
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    public static ** serializer(...);
}

# PdfBox-Android: keep only text-extraction & font decoding packages actually used by DocumentImporter
-keep class com.tom_roush.pdfbox.android.** { *; }
-keep class com.tom_roush.pdfbox.pdmodel.PDDocument { *; }
-keep class com.tom_roush.pdfbox.pdmodel.font.** { *; }
-keep class com.tom_roush.pdfbox.text.** { *; }
-keep class com.tom_roush.pdfbox.filter.** { *; }
-keep class com.tom_roush.pdfbox.contentstream.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.naming.**
