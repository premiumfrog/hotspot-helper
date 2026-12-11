# Decisions

Every default chosen where the build plan left a choice open, with the reason.

## Build and tooling

- **Pinned versions.** AGP 8.10.1, Kotlin 2.1.21, KSP 2.1.21-2.0.2, Gradle 8.14.3, Hilt 2.56.2, Compose BOM 2025.06.00, Room 2.7.2, DataStore 1.1.7, Paging 3.3.6, Navigation 2.9.0, Lifecycle 2.9.1, coroutines 1.10.2, libsu 6.0.0, detekt 1.23.8, ktlint 1.5.0, JUnit 5.13.4, Turbine 1.2.1, Robolectric 4.14.1, Roborazzi 1.46.1. A known-good set that builds on JDK 17; bump together, not one at a time.
- **libsu `nio` left out.** Only `core` and `service` are used; nothing reads files through the root filesystem API.
- **Gradle wrapper checksum not pinned** in `gradle-wrapper.properties`. Add `distributionSha256Sum` once you have checked it against gradle.org.
- **ktlint annotation rule disabled.** It fights Compose and Hilt annotation layouts and adds no safety.
- **detekt `TooManyFunctions.thresholdInInterfaces` raised to 30.** Room DAOs list one function per query.
- **tcpdump checksum as a provider, not a task.** `app/build.gradle.kts` hashes `libtcpdump.so` through `providers.fileContents` into `BuildConfig.TCPDUMP_SHA256`. Same result as a task, and it stays configuration-cache safe. Empty when the file is missing, so the build always succeeds and Setup reports the binary as missing.
- **tcpdump 4.99.5 and libpcap 1.10.5.** Latest point releases in the plan's 4.99 and 1.10 lines when written. The script accepts any 4.99.x or 1.10.x through `TCPDUMP_VERSION` and `LIBPCAP_VERSION`.
- **Tarball checks.** `tools/build-tcpdump.sh` builds only when each tarball matches a pin in `tools/tcpdump-sources.sha256` or its `.sig` verifies with a key already in your gpg keyring. The pins file ships empty, because the build machine for this repo could not reach tcpdump.org to read real hashes. It never fetches keys.
- **The tcpdump binary is not committed.** Whether to commit a built `libtcpdump.so` is your call (see README).
- **Robolectric for Compose UI tests.** The plan's Dashboard and Live UI tests run on the JVM so CI needs no emulator.
- **Screenshots in `:app`.** Roborazzi renders the five main screens with sample data; `./gradlew :app:recordRoborazziDebug` rewrites `docs/screenshots/`.

## Modules and UI

- **No shared UI module.** The plan's module list has none, and features may depend only on `:data` and `:core:model`. Each feature uses `MaterialTheme` and keeps its own small composables; the theme lives in `:app`.
- **Setup lives in `:feature:dashboard`, Event detail in `:feature:live`, Diagnostics in `:feature:settings`.** The plan names those screens but no modules for them.
- **Feature contracts in `:core:model`.** `SessionController`, `HotspotStateSource`, `LiveEventSource`, `EnvironmentChecker` and `DiagnosticsProbe` are interfaces there; `:service` and `:blocking` implement them. That keeps features off `:service`.
- **Bottom bar order:** Dashboard, Live, Sessions, Rules, Settings. Setup, Event and Diagnostics open on top with a back arrow.
- **Dark theme first**, teal accent, monospace for packet data, names and addresses.
- **Live feed:** newest first, last 5000 events in memory, older rows paged from Room under an "Earlier" header. Search is debounced 300 ms. While paused, new events are held (up to 5000) and shown on resume.
- **Hex dump:** 16 bytes per line with offset and ASCII, whole packet.
- **Add to blocklist** from an event adds a DOMAIN rule for the DNS name, HTTP host (port stripped) or TLS SNI, for all clients.
- **Notifications permission** is requested once on first launch. Capture works without it; only the notification with Stop is hidden.

## Data

- **Event ids** are `sessionId shl 32 + sequence`, so ids are unique across sessions without a database round trip.
- **Pcap files** are numbered from `capture-000.pcap`.
- **HTTP `bodyPreview`** holds the start of the response body only.
- **No SQL `ON CONFLICT DO UPDATE`.** Android 10 (min SDK 29) ships SQLite 3.22, which lacks it, so counters use insert-or-ignore followed by `UPDATE`. Room's `@Upsert` (which Room implements itself) is used for flow rows.
- **Rule scope** is stored as an empty string for "all clients" so the unique index covers it.
- **CSV export** prefixes cells that start with `=`, `+`, `-`, `@`, tab or CR with an apostrophe so spreadsheets don't run them as formulas. Names come from the network and are untrusted.
- **Room schemas** are exported to `data/schemas` for migration review.
- **Export:** one zip per session with the pcap files, `events.json` and `dns.csv`, or one merged `.pcap` (first file's header, whole records only; files captured with different settings are refused). Save goes through the system file picker; Share writes to app cache and grants one URI to the app you pick.
- **Rename** is capped at 60 characters with control characters removed. The running session can't be deleted.
- **Settings ranges:** capture file 5 to 1024 MB (default 50), storage limit 100 to 65536 MB (default 2048), retention 1 to 365 days (default 30), up to 4 upstream DNS servers. Stored values are validated again on read.
- **Hosts import** reads at most 200,000 entries, skips invalid lines and reports the counts.

## Themes

- **Choices:** Follow phone (default), Dark, Light, Black and Red light. Saved in the same DataStore as the other settings; an unknown stored value falls back to Follow phone.
- **Follow phone** switches light and dark with the system. On Android 12+ it uses wallpaper colors (Material You); on Android 10 and 11 it uses the app's own teal colors.
- **Black** is Dark with true black surfaces, for OLED screens.
- **Red light** sets every color role to a red or black, so the whole UI is red on black for use in the dark.
- **Picker** sits at the top of Settings as a radio list, so a change shows immediately. The first frame waits for the saved theme, so the default never flashes first.
- Status and navigation bar icons follow the chosen theme, not the system.

## Block mode

- **Resolver on port 5353**, as the plan says, with DNS on UDP and TCP 53 redirected to it. Some phones run mDNS on 5353; if block mode fails to start on yours, that is the first thing to check (see DEVICE_TEST.md).
- **Resolver binds the wildcard address** but answers only clients inside the hotspot subnet.
- **Chains** `HH_NAT` and `HH_FWD` are flushed and re-filled on each rule change instead of edited line by line, so a crash mid-update can't leave a half-applied list.
- **IPv6:** where `ip6tables` has no `nat` table, IPv6 DNS on port 53 from clients is dropped so clients fall back to IPv4 DNS, which is redirected.
- **Known DNS-over-HTTPS resolver IPs are dropped** for hotspot clients during block mode so blocking can't be bypassed by browsers' secure DNS.
- **Blocked answer:** `0.0.0.0` / `::` by default; NXDOMAIN is a setting.
- **Rule comments** are `hh-rule-<id>` so hit counts map back to rules.
- **Crash safety:** a marker file `no_backup/run/block.active`, a root teardown script and a watchdog that runs it if the app process dies, plus cleanup at boot and at app start.
- **Tethering offload:** turned off during block mode and restored after, by default. Passive mode never touches it.

## Not built

Out of scope per the plan: HTTPS decryption or MITM, HTTP/2 and HTTP/3 parsing, QUIC SNI, remote viewing, anything that sends data off the phone.
