# PJCAN CC4 — native Android telemetry and onboard controls (0.3.2)

Independent application for TEYES CC4 and PJCAN 4.2 (native transport tested on adapter firmware 4.1.8.1 in v0.1.0; individual telemetry validated in v0.2.0).
Kotlin + native Android BLE GATT + platform Views. No network permissions, no automatic pairing, no changes to adapter configuration, no raw CAN injection, no firmware updates.

## Open/build

Open **android-cc4** in Android Studio (the folder containing settings.gradle.kts).
Install Android SDK Platform 35 if prompted and use JDK 17 for Gradle. Gradle wrapper 8.9, AGP 8.7.3, Kotlin 2.2.21.
Windows: `gradlew.bat :app:testDebugUnitTest :app:assembleDebug`.
Output: `app/build/outputs/apk/debug/app-debug.apk` (debug signed).
A debug APK built on a different runner may have a different signature: uninstall the older diagnostic APK if an update is rejected, then reinstall. Adapter firmware and settings are unaffected.

## Test on stationary vehicle

1. Disconnect PJCAN from the phone and nRF Connect. Install APK and allow nearby devices; for Android 6–11, allow location for BLE scanning (may require location services).
2. Tap **Найти PJCAN**, choose the discovered device, wait for the connected status.
3. Tap **Запросить версию**. The expected response on the known device is `00 04 00 04 01 08 01` = 4.1.8.1.
4. Tap **Считать данные** to fetch a single snapshot. Scroll the two-column board; each group shows last valid response time or unavailable status. Compare with the real vehicle.
5. Tap **Наблюдение** to start the adapter-side ChoiceValue stream at a requested 500 ms interval. If it cannot start or stops returning data, the app requests stream stop and falls back to sequential reads; check the journal for the actual mode. With the vehicle stationary, test climate settings and individual doors. Stop reading or disconnect when done. Opening another app releases BLE. The door mapping is displayed as reported by PJCAN, without correction.
6. With the car parked, ACC on and live ChoiceValue readings active, open **Управление**, tap **Проверить модель БК**. Only firmware 4.1.8.1, hardware 4.2.x, activated adapter, recent zero speed/ACC readings and Mazda 3 BK configuration permit display commands. This reads the adapter configuration without writing it.
7. Tap **Часы ↔ БК** to test the explicit display mode toggle (action 25), then **INFO** to cycle values while the onboard computer is active; verify on the stock LCD. Then try **CLOCK**, **Настройка (удержание CLOCK)**, hours/minutes and 12/24 format; the reset-minutes button changes the clock. Holding INFO can reset trip/fuel information and requires confirmation. Long actions are rate-limited; command result is successful GATT write, not proof of physical change. No automatic retries. If the stock display does not change, inspect the journal and compare with the official web app.
8. In **Журнал BLE**, the most recent 36 rows are displayed, and copying exports up to 700 rows. No log or telemetry is transmitted over the Internet.

## Transport and protocol

Native sequence follows the observed nRF Connect success (LE connection, discover, request MTU 247, local notifications and CCCD 01 00, write-with-response). No readValue() or indication subscription. Only known zero-payload queries (00, 03, 91, A1, B1, 71, 81, C1, D1), the documented ChoiceValue periodic read request (10 09 00 02 03 91 A1 B1 71 81 C1 D1), and its stop request (10 01 00 00) are sent for telemetry. New manual controls use read-only OnboardConfig `40 00 00` and an allowlist of OnboardAction `42 02 00 00 xx` display action IDs 19–27 (PJ82RU branches 4.1 and 4.2). No configuration payloads, firmware updates, arbitrary CAN commands or other actions are exposed. A display action completes on successful GATT write; a separate protocol response `42 00 00` is optional and cannot be associated reliably with an action. OnboardConfig still requires both GATT confirmation and the matching configuration response. No automatic retry after ambiguity. The independent stream continues receiving during the single pending display exchange; stop/disconnect waits for that exchange or closes GATT on timeout. ChoiceValue response is decoded as bounded nested frames; incomplete and unexpected IDs are rejected. The stream requests eight groups at 500 ms, actual rates depend on adapter and link. The app attempts explicit stream stop before disconnect; if acknowledgement times out, closes GATT. The journal stores raw stream frames with arrival intervals and main-thread scheduling delay; it is rendered only when visible, at most every 1000 ms, limited to the last 36 rows. Before telemetry, check firmware family and device activation status. Only one GATT write operation is in flight; unsolicited stream notifications are demultiplexed from explicit display queries. Missing write acknowledgements close GATT, missing application responses mark the respective group unavailable until reconnect. Explicit foreground polling stops when the app is backgrounded; no reconnect is automatic.

Protocol reference: https://github.com/PJ82RU/pjcan-app/tree/4.2 (README and web models; characteristic UUID verified against the device).

The 500 ms stream was validated by the user on CC4 in v0.2.1 (693 packets, 397–638 ms intervals). v0.3.1 fixes the v0.3.0 false timeout observed three times on firmware 4.1.8.1: INFO and CLOCK writes succeeded while the live stream continued, but no 42 response arrived. User confirmed CLOCK, clock adjustment and single INFO presses in the active INFO mode on v0.3.1. Entering INFO mode took three rapid presses. v0.3.2 adds the documented explicit INFO/CLOCK mode-toggle action (25); it still needs on-car verification. The individual read path is retained for snapshots and as fallback. The decoder handles the documented old and newer web model layouts for engine, movement and temperature; exact layouts and update rates need hardware validation. No automatic clock synchronization, adapter configuration writes, arbitrary commands, or additional vehicle controls. The app is experimental, not a replacement for the vehicle's instruments or warning indicators.
