# GenericDoc R8 / ProGuard rules
# Las reglas amplias originales se conservan comentadas justo debajo de cada bloque:
# "restaurar si hay crash en release".

# ---------------------------------------------------------------------------
# OpenCV (reglas mínimas: loader, utilidades Android y métodos/campos JNI)
# ---------------------------------------------------------------------------
-keepclasseswithmembernames class org.opencv.** {
    native <methods>;
}
-keep class org.opencv.android.OpenCVLoader { *; }
-keep class org.opencv.android.Utils { *; }
-keepclassmembers class org.opencv.core.Mat {
    long nativeObj;
    public long getNativeObjAddr();
    <init>(...);
}
-keepclassmembers class org.opencv.core.MatOf* {
    <init>(...);
}
-keepclassmembers class org.opencv.core.Point { *; }
-keepclassmembers class org.opencv.core.Rect { *; }
-keepclassmembers class org.opencv.core.Scalar { *; }
-keepclassmembers class org.opencv.core.Size { *; }
-keepclassmembers class org.opencv.core.CvType { *; }
-keep class org.opencv.core.Core { *; }
-keep class org.opencv.imgproc.Imgproc { *; }
-dontwarn org.opencv.**
# Original amplia — restaurar si hay crash en release:
# -keep class org.opencv.** { *; }

# ---------------------------------------------------------------------------
# Tesseract4Android & Leptonica (reglas JNI intactas)
# ---------------------------------------------------------------------------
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

# ---------------------------------------------------------------------------
# PdfBox-Android, FontBox & Harmony (reglas mínimas de carga de recursos, fuentes y cifrado)
# ---------------------------------------------------------------------------
-keep class com.tom_roush.pdfbox.android.PDFBoxResourceLoader { *; }
-keep,allowobfuscation class * extends com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler {
    public <init>(...);
}
-keep class com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy { *; }
-keep class com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission { *; }
-keep class com.tom_roush.pdfbox.pdmodel.font.** {
    public <init>(...);
    public static ** get*(...);
}
-keep class com.tom_roush.pdfbox.filter.** {
    public <init>(...);
}
-keep class com.tom_roush.fontbox.afm.** { *; }
-keep class com.tom_roush.fontbox.cmap.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.tom_roush.harmony.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
# Originales amplias — restaurar si hay crash en release:
# -keep class com.tom_roush.pdfbox.** { *; }
# -keep class com.tom_roush.fontbox.** { *; }
# -keep class com.tom_roush.harmony.** { *; }

# ---------------------------------------------------------------------------
# Room (reglas obligatorias para base de datos, entidades y DAOs)
# ---------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep @androidx.room.Entity class * {
    <init>(...);
    <fields>;
}
-keep @androidx.room.Dao interface * { *; }
# Original amplia — restaurar si hay crash en release:
# -keep class * extends androidx.room.RoomDatabase { *; }
# -keep @androidx.room.Entity class * { *; }
# -keep @androidx.room.Dao interface * { *; }
# -keep class com.genericdoc.app.data.local.** { *; }

# ---------------------------------------------------------------------------
# DataStore Preferences (reflexión de GeneratedMessageLite; las demás clases usan reglas del AAR)
# ---------------------------------------------------------------------------
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}
# Originales amplias — restaurar si hay crash en release:
# -keep class androidx.datastore.** { *; }
# -keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite { *; }

# ---------------------------------------------------------------------------
# CameraX (CameraX incluye reglas consumer en sus AAR; solo conservamos el proveedor por defecto)
# ---------------------------------------------------------------------------
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-dontwarn androidx.camera.**
# Originales amplias — restaurar si hay crash en release:
# -keep class androidx.camera.core.** { *; }
# -keep class androidx.camera.lifecycle.** { *; }
# -keep class androidx.camera.view.** { *; }
