# Feature plan

Five additions, built in this order, one PR each. Everything stays on the phone, as before.

The app only sees traffic while a session is capturing, so alerts, data use and the widget count capture time only. Question 1 asks whether that is enough.

## Order

1. **Export as .pcap:** the smallest one, and it builds on export code that already exists.
2. **New device alert**
3. **Data use per device**
4. **Home screen widget:** it reuses the totals from 3.
5. **Scheduled blocking:** the largest one, because it changes the root firewall rules.

## 1. Export as .pcap

- **What:** a "Save .pcap" action on each session. It joins the session's capture files into one file that Wireshark opens directly. The existing zip export stays as it is.
- **Modules:** `:data` (a merger that keeps the first file's header and copies only the records from the rest) and `:feature:sessions` (the button and the system file picker).
- **Test:** merge two small capture files and check the record count and that only one header is kept.

## 2. New device alert

- **What:** a notification the first time a device that has never been seen before joins during a session. The notification shows the device's MAC address and IP.
- **Modules:**
  - `:data`: a "seen before" query on the clients table, by MAC.
  - `:service`: a check when a client is first recorded, plus a separate notification channel so it can be muted alone.
  - `:feature:settings`: an on/off switch, on by default.
- **Limit:** phones that use a random MAC address per network look new once per network, then stay known.
- **Test:** the first sighting alerts, a second session doesn't, and the switch turns it off.

## 3. Data use per device

- **What:** a Data use screen opened from the Dashboard. It shows a bar per device for today and for this month. Bytes up and down are both counted, using on-the-wire packet sizes, so it stays correct with "Headers only" capture.
- **Modules:**
  - `:data`: totals per device from the flows table, joined to clients by session and IP, and grouped by day.
  - `:feature:dashboard`: the screen, with bars drawn in Compose. No chart library.
- **Test:** the totals query over sample flows covering two days and two devices.

## 4. Home screen widget

- **What:** a small widget showing whether a session is running, how many devices are connected, and data used in the current session. Tapping it opens the app.
- **Modules:**
  - Built as a plain RemoteViews widget in `:service` instead of a Glance module: no new dependency, and it sits next to the notifications that already mirror the session.
  - `HelperService` updates it at most every 30 seconds while capturing, and once on stop. No periodic wakeups.
- **Test:** the widget's state mapping, plus a screenshot.

## 5. Scheduled blocking

- **What:** two additions.
  - A new rule type **Device**, which blocks all internet for one device by MAC address.
  - An optional schedule on any rule: days of the week, plus a start and end time (for example, Mon to Fri, 22:00 to 07:00).
- **"Block an app"** on another device isn't possible to detect from the hotspot. The closest is blocking that app's domains, such as `youtube.com` and its subdomains, on a schedule.
- **Modules:**
  - `:core:model`: rule type and schedule, with validation.
  - `:data`: a Room migration from version 1 to 2.
  - `:blocking`: device rules use iptables `-m mac --mac-source` first. Only when the kernel lacks the MAC match does the rule fall back to the device IP you gave (MAC takes priority, per your answer).
  - `:service`: a running block session re-checks schedules every minute and touches iptables only when the set of active rules changed.
  - `:feature:rules`: schedule and device fields in the add dialog.
- **Auto-start:** at a schedule's start time, if the hotspot is on and nothing is capturing, Watch and block starts. This uses an exact alarm; adding a scheduled rule opens Android's "Alarms & reminders" switch if it's off. Without it the rule still applies inside a running session, it just can't start one. Block mode keeps running after the window closes; the scheduled rules simply stop applying.
- **Test:** the schedule window, including over midnight; the migration; and the iptables lines for device rules.

## Answers (Dec 11)

1. **Watcher on connect:** Android doesn't tell normal apps when a device joins the hotspot. That information is limited to system apps. With root, `ip monitor neigh` reports each new device as it appears, with no polling. It still has to run inside a foreground service. Built as **Settings > Alerts > Always-on watcher**, off by default. While it's on, a minimum-importance notification stays up (Android needs one to keep the service running, and a stopped app can't hear the hotspot turn on). It starts with the app and after a reboot, and listens only while the hotspot is on. Capture and watcher share one list of seen MACs, so a device alerts once ever.
2. **Data use:** counts capture time only. Agreed.
3. **Schedules:** when a scheduled rule's start time comes and the hotspot is on, Watch and block starts by itself.
4. **Device block:** matches by MAC address first, and falls back to IP when the MAC isn't known.
