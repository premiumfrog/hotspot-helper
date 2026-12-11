# Hotspot Helper

See what devices on your rooted phone's Wi-Fi hotspot are doing (DNS, HTTP, TLS names) and block domains, IPs or whole devices for them, on a schedule if you like. Everything stays on the phone.

**Requires a rooted phone.** Nothing works without root, and the app says so on first launch.

| Dashboard | Live | Packet | Sessions | Rules | Settings |
|---|---|---|---|---|---|
| ![Dashboard](docs/screenshots/dashboard.png) | ![Live feed](docs/screenshots/live.png) | ![Packet detail](docs/screenshots/packet.png) | ![Sessions](docs/screenshots/sessions.png) | ![Rules](docs/screenshots/rules.png) | ![Settings](docs/screenshots/settings.png) |

Red light theme, for use in the dark:

<img src="docs/screenshots/red-light.png" alt="Live feed in the red light theme" width="240">

Data use per device, the first-launch root notice, the home screen widget, and a scheduled device block:

<img src="docs/screenshots/data-use.png" alt="Data use per device this month" width="240"> <img src="docs/screenshots/root-notice.png" alt="Requires a rooted phone notice" width="240"> <img src="docs/screenshots/widget.png" alt="Home screen widget, capturing and idle" width="240"> <img src="docs/screenshots/schedule.png" alt="Adding a device rule with a weeknight schedule" width="240">

Screenshots use made-up sample data.

## Build and install

Needs: arm64 phone on Android 10+, root (Magisk or KernelSU), JDK 17, Android SDK 35, Android NDK.

1. Build tcpdump:
   ```sh
   export ANDROID_NDK_HOME=/path/to/android-ndk
   tools/build-tcpdump.sh
   ```
   It stops if it can't verify the source tarballs. Fix: add their SHA-256 to `tools/tcpdump-sources.sha256`, or import The Tcpdump Group's signing key into gpg.
2. Build and check:
   ```sh
   ./gradlew clean build assembleDebug testDebugUnitTest lint detekt ktlintCheck
   ```
3. Install:
   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
4. Open the app, grant root, allow notifications.
5. Run [docs/DEVICE_TEST.md](docs/DEVICE_TEST.md) on the phone.

## Use

1. Turn the hotspot on and connect a device.
2. Tap **Check setup**. Root shell, capture tool and Wi-Fi hotspot must all pass.
3. Tap **Watch** to capture, or **Watch and block** to also apply your rules.
4. Watch **Live**. Tap a row for details and the raw packet.
5. Tap **Stop** (in the app or the notification). Export the session from **Sessions** as a zip, or as one .pcap for Wireshark.

Capture stops by itself when the hotspot turns off, the interface changes, or free space drops under 500 MB.

## Privacy

- No analytics, crash reporting, ads or cloud backup. The build fails if such a library is added.
- The only network use is block mode forwarding allowed DNS queries upstream.
- Crash or reboot during block mode: firewall rules and offload are restored automatically.

## Not included

HTTPS decryption, HTTP/2 and HTTP/3, QUIC, remote viewing.

## More

- Defaults and why: [DECISIONS.md](DECISIONS.md)
- What's being built next: [FEATURES.md](FEATURES.md)
- Refresh screenshots: `./gradlew :app:recordRoborazziDebug`
- Modules: features depend only on `:data` and `:core:model`.

**Next step:** run `tools/build-tcpdump.sh`.
