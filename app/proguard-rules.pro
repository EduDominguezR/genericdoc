# GenericDoc R8 / ProGuard rules

# OpenCV (JNI native callbacks, Mat wrappers, and Imgproc classes)
-keep class org.opencv.** { *; }
-keepclasseswithmembernames class org.opencv.** {
    native <methods>;
}
-dontwarn org.opencv.**

# Tesseract4Android & Leptonica (JNI native methods and TessBaseAPI)
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-keepclasseswithmembernames class com.googlecode.tesseract.android.** {
    native <methods>;
}
-keepclasseswithmembernames class com.googlecode.leptonica.android.** {
    native <methods>;
}
-dontwarn com.googlecode.tesseract.android.**
-dontwarn com.googlecode.leptonica.android.**

# PdfBox-Android & FontBox (resource loader, AFM/TTF/glyphlist/cmap resources, fonts, encryption)
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-keep,allowobfuscation class * extends com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler {
    public <init>(...);
}
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.tom_roush.harmony.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# Room (database implementation, entities, DAOs, and TypeConverters/POJOs)
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.genericdoc.app.data.local.** { *; }

# DataStore Preferences (protobuf GeneratedMessageLite uses internal reflection)
-keep class androidx.datastore.** { *; }
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite { *; }

# CameraX (default provider & preview/image capture/analysis)
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class androidx.camera.core.** { *; }
-keep class androidx.camera.lifecycle.** { *; }
-keep class androidx.camera.view.** { *; }
-dontwarn androidx.camera.**
