# LanDropX R8 / ProGuard Release Rules

# Strip debug logging calls in release builds for size and privacy
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Preserve coroutine metadata cleanly
-dontwarn kotlinx.coroutines.**

# Keep foreground service & entry points
-keep class com.landropx.LanDropXApp { *; }
-keep class com.landropx.MainActivity { *; }
-keep class com.landropx.platform.service.TransferForegroundService { *; }

# CameraX / ZXing defensive rules under R8 full mode
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-dontwarn com.google.zxing.**
