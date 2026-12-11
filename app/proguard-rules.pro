# kotlinx.serialization models used with Supabase
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class com.stepq.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn org.slf4j.**

# Release builds: drop verbose/debug/info/warning log calls, so error details (which can
# include server messages about the account) never reach the system log on users' phones.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}

# Credential Manager (Google sign-in) loads its Play services provider by reflection.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}

# Razorpay checkout (its own rules, from Razorpay's Android integration guide).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
-dontwarn com.razorpay.**
-keep class com.razorpay.** { *; }
-optimizations !method/inlining/*
-keepclasseswithmembers class * {
    public void onPayment*(...);
}

# WorkManager (step readings, water inbox) opens its Room database by reflection on
# WorkDatabase_Impl's no-arg constructor. R8 removed that constructor in the Play build, so
# the app crashed before its first screen (NoSuchMethodException in InitializationProvider).
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}

# Google sign-in: Credential Manager hands the Google ID token across from Play services in
# a Bundle that the googleid library rebuilds; keep it whole so R8 can't break that hand-off.
-keep class com.google.android.libraries.identity.googleid.** { *; }
