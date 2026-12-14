# DOCVERSE R8 / ProGuard Configuration
-optimizationpasses 3
-repackageclasses 'o'
-allowaccessmodification

# Strip debug & verbose logging in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int w(...);
    public static int d(...);
}

# Preserve entry points & Android components
-keep public class com.docverse.app.MainActivity
-keep public class com.docverse.app.core.schedule.ScheduleWorker
-keep public class com.docverse.app.core.backup.AutoBackupWorker

# PDFBox-Android (suppress optional JVM AWT/BouncyCastle desktop references)
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
-dontwarn org.apache.commons.logging.**

# MLKit offline text recognition
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# ZXing QR generation & scanner
-keep class com.google.zxing.** { *; }
-keep class com.journeyapps.barcodescanner.** { *; }
-dontwarn com.google.zxing.**

# Biometric & WorkManager reflection hooks
-keepclassmembers class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class androidx.biometric.** { *; }
