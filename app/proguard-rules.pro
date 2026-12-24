# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# SSHJ library rules
-keep class com.hierynomus.sshj.** { *; }
-keep class net.schmizz.sshj.** { *; }

# BouncyCastle rules
-keep class org.bouncycastle.** { *; }
-keep interface org.bouncycastle.** { *; }

# Keep R class
-keepclassmembers class **.R$* {
    public static <fields>;
}

# Keep names for native methods
-keepclasseswithmembers class * {
    native <methods>;
}

# Preserve annotation
-keep @interface androidx.annotation.Keep
-keep @androidx.annotation.Keep class *
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Compose rules
-keep class androidx.compose.** { *; }
-keep interface androidx.compose.** { *; }
