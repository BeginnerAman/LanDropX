# LanDropX v2 ProGuard / R8 Full-Mode Rules
-dontwarn java.lang.invoke.StringConcatFactory

# CameraX
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# ZXing
-keep class com.google.zxing.** { *; }

# Google Mobile Ads (isolated AdSlotController)
-keep class com.google.android.gms.ads.** { *; }
-dontwarn com.google.android.gms.ads.**
