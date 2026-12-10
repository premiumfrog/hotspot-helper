# Hotspot Helper

An Android app for rooted phones that shows what devices on your Wi-Fi hotspot are doing: DNS lookups, plain HTTP requests and TLS server names, live, with full packet captures you can open in Wireshark. Block mode adds a DNS and IP blocklist for hotspot clients.

Everything stays on the phone. There is no account, analytics, crash reporting or cloud backup.

| Dashboard | Live | Sessions | Rules | Settings |
|---|---|---|---|---|
| ![Dashboard](docs/screenshots/dashboard.png) | ![Live feed](docs/screenshots/live.png) | ![Sessions](docs/screenshots/sessions.png) | ![Rules](docs/screenshots/rules.png) | ![Settings](docs/screenshots/settings.png) |

The screenshots are rendered from the real screens with made-up sample data (`app/src/test/.../ScreenshotTest.kt`).

## Requirements

- Android 10 (API 29) or newer, arm64.
- Root through Magisk or KernelSU. The app asks for a root shell on first use.
- The hotspot turned on with at least one client.

## Build

You need JDK 17 and the Android SDK (API 35). The tcpdump binary needs the Android NDK.

1. Build tcpdump. This downloads the official tcpdump 4.99 and libpcap 1.10 source tarballs, checks them, and writes a static arm64 binary to `app/src/main/jniLibs/arm64-v8a/libtcpdump.so`:

   ```sh
   export ANDROID_NDK_HOME=/path/to/android-ndk
   tools/build-tcpdump.sh
   ```

   The script refuses to build a tarball it can't verify. Either add its SHA-256 to `tools/tcpdump-sources.sha256`, or import The Tcpdump Group's release signing key into gpg so the `.sig` check passes.

2. Build and check the app (the same command CI runs):

   ```sh
   ./gradlew clean build assembleDebug testDebugUnitTest lint detekt ktlintCheck
   ```

   The SHA-256 of `libtcpdump.so` is baked into the APK. Before each capture the app checks the installed binary against it and refuses to run anything that doesn't match. Without the binary the build still succeeds and Setup reports tcpdump as missing.

3. Refresh the README screenshots after UI changes:

   ```sh
   ./gradlew :app:recordRoborazziDebug
   ```

## Install

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open Hotspot Helper, grant root when asked, and allow notifications so the capture notification can show its Stop button.

## Use

**Setup** checks for a root shell, a tcpdump binary with the right checksum, and a running hotspot, and says what to do about anything missing.

**Watch** (passive mode) captures traffic on the hotspot interface without changing anything on the phone. The Dashboard shows packets, data, drop rate and connected clients. Live shows each DNS, HTTP and TLS event as it happens; filter by type or client, search, pause, and tap a row for its fields and a hex dump of the packet.

**Watch and block** also redirects client DNS to a resolver inside the app and adds firewall rules for blocked IPs and ranges. Add rules on the Rules screen, import a hosts file, or add a name straight from an event. Rules can apply to all clients or one client IP. While block mode runs, the app turns tethering offload off so the phone can see all traffic, and restores it afterwards.

Capture stops on its own when the hotspot turns off, the hotspot interface changes, or free space falls under 500 MB. Each run is a session. On the Sessions screen you can rename, delete, or export a session as a zip with its pcap files, `events.json` and `dns.csv`.

**Settings** covers the interface override, capture size, file rotation, storage limits, upstream DNS, the blocked answer and offload handling. **Diagnostics** shows drop counts and whether tethering offload is hiding traffic.

If the app crashes or the phone reboots during block mode, a watchdog, a boot receiver and a check at app start remove the firewall rules and restore offload.

## Local-only guarantees

- The only network permission is `INTERNET`, used by the block-mode resolver to forward allowed queries to upstream DNS.
- Backup and device transfer are off (`allowBackup="false"` and data extraction rules that exclude everything).
- The build fails if an analytics, crash reporting or ads library lands on the release classpath (`verifyLocalOnlyDependencies`).
- Exports go only where you send them: the system file picker or the share sheet, with access limited to the one file.

## Not included

HTTPS decryption or a MITM proxy, HTTP/2 and HTTP/3 parsing, QUIC server names, and remote viewing.

## Project layout

| Module | Role |
|---|---|
| `:app` | Application, single activity, navigation, theme, tcpdump checksum |
| `:core:model` | Plain Kotlin models and the interfaces features use |
| `:core:shell` | Root shell, privileged capture service, tcpdump checks |
| `:core:netinfo` | Hotspot interface and subnet detection |
| `:capture` | Reads tcpdump's pcap stream, writes rotated pcap files |
| `:parser` | Ethernet, IP, UDP, TCP, DNS, HTTP and TLS parsing |
| `:blocking` | iptables rules, DNS resolver, teardown and watchdog |
| `:data` | Room database, settings, retention, export |
| `:service` | Foreground capture service and session state machine |
| `:feature:*` | Dashboard and Setup, Live and Event detail, Sessions, Rules, Settings and Diagnostics |

Features depend only on `:data` and `:core:model`. See [DECISIONS.md](DECISIONS.md) for every default chosen and [docs/DEVICE_TEST.md](docs/DEVICE_TEST.md) for the on-phone test checklist.
