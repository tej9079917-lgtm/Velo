# Velo Browser R8 & ProGuard Optimization Rules

# Preserve stack trace readability & Kotlin/Compose/Firestore generics metadata
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-renamesourcefileattribute SourceFile

# Keep Room entities, DAOs, and generated database classes
-keep class com.example.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Preserve annotations for Firebase AI Logic & Kotlin serialization
-keepattributes *Annotation*

# OkHttp & Okio safe R8 rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Preserve WebView @JavascriptInterface methods (used for blob: downloads)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Strip verbose/debug logging calls in release builds for faster startup & smaller APK
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
