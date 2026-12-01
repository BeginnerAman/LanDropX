# LanDropX — Google Play Store Release & Data Safety Checklist

## 1. Play Console Data Safety Alignment
- **Core App Data Collection:** None. File transfers, `.apk` sharing, trusted device IDs/tokens, and Smart Text messages stay strictly on-device / local Wi-Fi LAN (`android:allowBackup="false"`).
- **Network Security:** [network_security_config.xml](file:///d:/PROJECTS_BY_AI/LanDropX/app/src/main/res/xml/network_security_config.xml) enforces `cleartextTrafficPermitted="false"` for outbound HTTP clients.
- **No Restricted Permissions:** Zero usage of `MANAGE_EXTERNAL_STORAGE`, `QUERY_ALL_PACKAGES`, or `CALL_PHONE`.

## 2. Permission Declarations & Play Console Rationales
- `FOREGROUND_SERVICE_DATA_SYNC`: User-initiated local Wi-Fi file transfer and embedded Laptop Browser HTTP server (`TransferForegroundService`), always displaying an ongoing notification with a `Stop` action.
- `NEARBY_WIFI_DEVICES` (`neverForLocation`): Local mDNS/NSD peer discovery on Android 13+.
- `ACCESS_COARSE_LOCATION` & `ACCESS_FINE_LOCATION` (`maxSdkVersion="32"`): Required by Android 8–12 OS APIs for local Wi-Fi peer discovery only; optional with manual IP/QR fallback.
- `CAMERA` (`android.hardware.camera required="false"`): Requested contextually only when user taps `Scan QR`.
- `<queries>` (`ACTION_MAIN` + `CATEGORY_LAUNCHER`): Lists user-installed launcher apps for optional `.apk` sharing without broad package-visibility permissions.

## 3. Release Signing via GitHub Actions Secrets
Configure these 4 Repository Secrets in GitHub (`Settings -> Secrets and variables -> Actions`) before publishing a signed release:
- `KEYSTORE_BASE64`: Base64-encoded `.jks` / `.keystore` upload key (`base64 -w 0 release.jks`)
- `KEYSTORE_PASSWORD`: Keystore store password
- `KEY_ALIAS`: Signing key alias
- `KEY_PASSWORD`: Signing key password

Then trigger **Android Cloud CI** via git tag (`v1.0.0`) or `workflow_dispatch` (`build_release = true`) to generate `app-release.aab` and `app-release.apk`.

## 4. Monetization Adapter Hook (Optional)
- [GuardedAdSlotProvider](file:///d:/PROJECTS_BY_AI/LanDropX/app/src/main/java/com/landropx/platform/AdSlotProvider.kt) uses [AdCooldownPolicy](file:///d:/PROJECTS_BY_AI/LanDropX/app/src/main/java/com/landropx/engine/ads/AdCooldownPolicy.kt) (`>= 2` completed transfers, `>= 120s` cooldown, `0.dp` collapse when offline or uncapped).
- To enable live AdMob banners later, implement `AdBannerAdapter`, supply your real `ca-app-pub-...` App ID in `AndroidManifest.xml`, and update Play Console Data Safety for Advertising ID.
