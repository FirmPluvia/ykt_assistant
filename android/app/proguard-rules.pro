# Keep readable stack traces in release builds.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod

# Activities and custom Views instantiated from XML / framework.
-keep public class com.ykt.assistant.MainActivity { *; }
-keep public class com.ykt.assistant.QrScanActivity { *; }
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# OkHttp 4 / Okio / Conscrypt optional platform bindings.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# ZXing & zxing-android-embedded.
-keep class com.google.zxing.** { *; }
-keep class com.journeyapps.barcodescanner.** { *; }
-dontwarn com.google.zxing.**
-dontwarn com.journeyapps.barcodescanner.**
