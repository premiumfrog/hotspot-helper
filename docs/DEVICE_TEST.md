# Device test checklist

Run on the phone after each install of a new build. Needs root (Magisk or KernelSU) and `adb`.

Check for leftover rules with:

```sh
adb shell su -c 'iptables -S; iptables -t nat -S; ip6tables -S; ip6tables -t nat -S' | grep HH_
```

No output means clean.

## Setup

- [ ] Setup shows privileged shell OK, tcpdump present with checksum OK, hotspot detected.
- [ ] With the hotspot off, Setup says so and the Dashboard start buttons are disabled.
- [ ] Settings > Diagnostics shows the hotspot interface and subnet you expect.

## Passive capture

- [ ] Start Watch with one client connected. The notification appears with a Stop action.
- [ ] Browse from the client. DNS, HTTP and TLS rows appear in Live within a second.
- [ ] Open a DNS row: fields and hex dump show; Copy works.
- [ ] Stop from the notification. The session shows in Sessions with packet and byte counts.
- [ ] Export the session, copy the zip to a computer and open each `capture-*.pcap` in Wireshark. Packets match what you did.
- [ ] Diagnostics drop rate stays under 1% during normal browsing.
- [ ] Diagnostics flow check after browsing: if it reports one-way flows, note your phone model and whether turning offload off helps.

## Block mode

- [ ] Add a DOMAIN rule for a site, start Watch and block, load it on the client. It fails; the row shows as blocked; the rule's hit count goes up.
- [ ] Toggle the rule off while running. The site loads on the client within a few seconds.
- [ ] Other sites still resolve. Upstream DNS setting change takes effect without a restart.
- [ ] If block mode fails to start, check whether something already listens on 5353: `adb shell su -c 'ss -lunp | grep 5353'`.
- [ ] Stop. The leftover check above prints nothing. `settings get global tether_offload_disabled` is back to its value before the session.

## Crash and restart

- [ ] Start block mode, then kill the app hard with `adb shell su -c 'kill -9 $(pidof com.hotspothelper)'`. Within a few seconds the leftover check prints nothing and offload is restored.
- [ ] Start block mode, then reboot the phone. After boot, the leftover check prints nothing.
- [ ] Open the app after either case. The interrupted session shows as ended, not running.

## Hotspot changes

- [ ] Turn the hotspot off mid-session. Capture stops by itself, the session ends with "hotspot off", and no `HH_` chains remain.
- [ ] Turn the hotspot on again and start a new session. It uses the right interface.

## Soak

- [ ] Run Watch and block for 2 hours with a client streaming video. The app stays responsive, memory stays flat in `adb shell dumpsys meminfo com.hotspothelper`, capture files rotate at the size set, and the drop rate stays under 1%.
- [ ] Stop. The leftover check prints nothing.
