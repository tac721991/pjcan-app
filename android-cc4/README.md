# PJCAN CC4 — native Android diagnostic prototype (0.1.0)

Independent diagnostic application for TEYES CC4 and PJCAN 4.2 (tested adapter firmware 4.1.8.1).
Kotlin + native Android BLE GATT + platform Views. No network permissions, no automatic pairing, no changes to adapter configuration, no CAN commands, no firmware updates.

## Open/build

Open **android-cc4** in Android Studio (the folder containing settings.gradle.kts).
Install Android SDK Platform 35 if prompted and use JDK 17 for Gradle. Gradle wrapper 8.9, AGP 8.7.3, Kotlin 2.2.21.
Windows: `gradlew.bat :app:testDebugUnitTest :app:assembleDebug`.
Output: `app/build/outputs/apk/debug/app-debug.apk` (debug signed).

## Test on stationary vehicle

Disconnect the adapter from the phone and nRF Connect. Install APK and allow nearby devices; for Android 6–11, allow location for BLE scanning (may require location services).
Tap Find PJCAN, choose the discovered device, wait for the connected status, then press Request version. The sole application-level request is `00 00 00`; expected response on the known device is `00 04 00 04 01 08 01` = 4.1.8.1.
Disconnect, then repeat. Verify that phone connection is released after disconnect.
Copy the log for analysis. Test app foreground only, no automatic reconnection.

Native sequence follows the observed nRF Connect success (LE connection, discover, request MTU 247, local notifications and CCCD 01 00, write-with-response for version). No readValue() or indication subscription. A pending operation times out and releases GATT; no retry is sent automatically.

Protocol reference: https://github.com/PJ82RU/pjcan-app/tree/4.2 (see README and version model; characteristic UUID verified against the device).

This version is a transport probe. Engine, fuel, doors, climate, configuration, clocks and other functions are future milestones, to be implemented using the published protocol and verified on hardware.
