# NetBox Data Monitor — starter Android Studio project

This is a first test build (v0.1) for the NetBox Shine / Android TV 12 device.

## What it does
- Reads Android `NetworkStatsManager` summaries for Wi-Fi, mobile, and Ethernet.
- Groups traffic by Android UID and attempts to show app labels.
- Shows today's or current month's download/upload totals.
- Opens Android Usage Access settings so the user can grant this app access.

## Important limitations
- This is source code, not a prebuilt APK.
- Android TV firmware may not expose Ethernet statistics to third-party apps.
- Android can group apps that share a UID, and some system traffic may appear under a generic system row.
- VPN traffic attribution depends on the device's Android implementation.
- Network statistics are system-reported and may not exactly match the ISP's billable byte count.
- The app must be granted Usage Access manually after installation.
- This MVP does not yet persist its own daily snapshots; Android's historical network statistics are queried for the selected period.

## Build
1. Open this folder in Android Studio.
2. Allow Gradle sync and install Android SDK Platform 35 if prompted.
3. Build > Build Bundle(s) / APK(s) > Build APK(s).
4. Install the generated APK on the Android TV box.
5. Open NetBox Data Monitor > Open Usage Access settings.
6. Find NetBox Data Monitor and turn its Usage Access switch ON.
7. Return to the app and press Refresh.

The project uses no third-party runtime libraries.
