# Velo Browser R8 & ProGuard Optimization Rules

# --- 1. Stack Trace & Metadata Preservation ---
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault,*Annotation*
-renamesourcefileattribute SourceFile

# --- 2. Room Database Entities, DAOs & Generated Impl ---
# Narrow keeps allow internal repository & helper classes to be obfuscated by R8
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class * extends androidx.room.RoomDatabase_Impl { *; }
-dontwarn androidx.room.paging.**

# --- 3. Jetpack Media3 (ExoPlayer, HLS, DASH, Extractors) ---
# Allow full obfuscation of Media3 internals while preserving reflective factory/renderer hooks
-keepclasseswithmembers class androidx.media3.exoplayer.dash.DashMediaSource$Factory {
    public <init>(androidx.media3.datasource.DataSource$Factory);
}
-keepclasseswithmembers class androidx.media3.exoplayer.hls.HlsMediaSource$Factory {
    public <init>(androidx.media3.datasource.DataSource$Factory);
}
-dontnote androidx.media3.decoder.**
-dontwarn androidx.media3.decoder.**
-dontnote androidx.media3.exoplayer.smoothstreaming.**
-dontwarn androidx.media3.exoplayer.smoothstreaming.**
-dontnote androidx.media3.exoplayer.rtsp.**
-dontwarn androidx.media3.exoplayer.rtsp.**
-dontwarn androidx.media3.datasource.cronet.**
-dontwarn androidx.media3.datasource.okhttp.**

# --- 4. Cryptography, Biometrics & TLS Providers ---
# Velo's 3-Layer Vault (com.example.crypto.**) uses Android KeyStore + JCE directly without
# reflection, so R8 can safely obfuscate all internal crypto classes and method names.
-keepclassmembers class androidx.biometric.BiometricPrompt$CryptoObject {
    public <init>(javax.crypto.Cipher);
    public javax.crypto.Cipher getCipher();
}
-dontwarn javax.crypto.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

# --- 5. OkHttp, Okio & Networking ---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**

# --- 6. Firebase AI Logic & App Check ---
-dontwarn com.google.firebase.appcheck.**
-dontwarn com.google.android.recaptcha.**

# --- 7. WebView @JavascriptInterface & @Keep Bridges ---
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
    @android.webkit.JavascriptInterface <methods>;
}

# --- 8. Strip Verbose / Debug / Info Logging in Release Builds ---
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
