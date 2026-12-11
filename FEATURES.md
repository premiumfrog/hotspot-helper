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
  - New `:feature:widget` using Jetpack Glance, one new dependency.
  - `:service`: updates the widget at most every 30 seconds while capturing, and once on stop.
- **Test:** the widget's state mapping, plus a screenshot.

## 5. Scheduled blocking

- **What:** two additions.
  - A new rule type **Device**, which blocks all internet for one device by MAC address.
  - An optional schedule on any rule: days of the week, plus a start and end time (for example, Mon to Fri, 22:00 to 07:00).
- **"Block an app"** on another device isn't possible to detect from the hotspot. The closest is blocking that app's domains, such as `youtube.com` and its subdomains, on a schedule.
- **Modules:**
  - `:core:model`: rule type and schedule, with validation.
  - `:data`: a Room migration from version 1 to 2.
  - `:blocking`: device rules use iptables `-m mac --mac-source`. A timer re-applies rules at each schedule edge.
  - `:feature:rules`: schedule and device fields in the add dialog.
- **Limit:** schedules apply while block mode is running. See question 3.
- **Test:** the schedule window, including over midnight; the migration; and the iptables lines for device rules.

## Open questions

1. **Alerts, data use and the widget** only see devices while a session is capturing. Should the app also check for connected devices in the background whenever the hotspot is on? This would be a root `ip neigh` check every 30 seconds, without capturing, and costs a little battery. Default: no.
2. **Data use** counts capture time only, so "this month" means "this month while capturing". Is that fine, or should totals be labelled differently?
3. **Scheduled blocking:** should a schedule start block mode by itself at its start time? This needs the exact alarm permission and a capture notification would appear on its own. Default: no. Schedules apply only when you have started Watch and block.
4. **Device block:** should it block by MAC (survives IP changes; the default) or by IP?
