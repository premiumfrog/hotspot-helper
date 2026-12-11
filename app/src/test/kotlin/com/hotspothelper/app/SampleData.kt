package com.hotspothelper.app

import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr
import com.hotspothelper.core.model.rule.BlockRule
import com.hotspothelper.core.model.rule.RuleKind
import com.hotspothelper.core.model.rule.RuleSchedule
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.core.model.settings.AppSettings
import com.hotspothelper.core.model.settings.ThemeChoice
import com.hotspothelper.data.event.DeviceUsage
import com.hotspothelper.data.event.EventDetail
import com.hotspothelper.data.session.SessionSummary
import com.hotspothelper.feature.dashboard.DashboardUiState
import com.hotspothelper.feature.dashboard.UsagePeriod
import com.hotspothelper.feature.dashboard.UsageUiState
import com.hotspothelper.feature.live.EventDetailUiState
import com.hotspothelper.feature.live.HexDump
import com.hotspothelper.feature.live.LiveUiState
import com.hotspothelper.feature.rules.RulesUiState
import com.hotspothelper.feature.sessions.SessionsUiState
import java.time.DayOfWeek

// Made-up traffic for screenshots: documentation addresses and example domains only.
internal object SampleData {
    private const val START = 1_765_400_000_000L
    private const val NOW = START + 754_000L
    private const val MICROS = 1_000L

    private val hotspot = HotspotState.On(
        iface = InterfaceName.parse("wlan1")!!,
        subnet = IpCidr.parse("192.168.43.0/24")!!,
        gateway = IpAddress.parseV4("192.168.43.1")!!,
    )

    val dashboard = DashboardUiState(
        session = SessionState.Capturing(CaptureMode.BLOCKING, sessionId = 7, iface = "wlan1", startedAtMillis = START),
        stats = CaptureStats(packets = 48_213, bytes = 61_442_118, droppedByKernel = 0, receivedByFilter = 48_213, pcapFiles = 2),
        hotspot = hotspot,
        clients = listOf(
            ClientRecord(7, "a4:83:e7:12:9c:01", "192.168.43.20", "Laptop", START * MICROS, NOW * MICROS),
            ClientRecord(7, "3c:22:fb:45:10:7e", "192.168.43.57", null, START * MICROS, NOW * MICROS),
        ),
        nowMillis = NOW,
    )

    val usage = UsageUiState(
        period = UsagePeriod.MONTH,
        loading = false,
        devices = listOf(
            DeviceUsage("5c:aa:fd:20:31:9e", "192.168.43.33", "Smart TV", 9_412_118, 288_102_551),
            DeviceUsage("a4:83:e7:12:9c:01", "192.168.43.20", "Laptop", 7_840_221, 61_442_118),
            DeviceUsage("3c:22:fb:45:10:7e", "192.168.43.57", null, 1_201_554, 9_812_400),
        ),
    )

    val live = LiveUiState(
        items = listOf(
            feed(9, EventType.TLS, 0, "192.168.43.20", "api.example.org", "TLS 1.3 · h2, http/1.1"),
            feed(8, EventType.DNS, 1, "192.168.43.20", "api.example.org", "A NOERROR · 203.0.113.10 · 18 ms"),
            feed(7, EventType.DNS, 2, "192.168.43.57", "ads.tracker.example", "A · blocked", blocked = true),
            feed(6, EventType.HTTP, 3, "192.168.43.57", "GET example.com/index.html", "200 · text/html"),
            feed(5, EventType.DNS, 4, "192.168.43.57", "example.com", "A NOERROR · 93.184.215.14 · 22 ms"),
            feed(4, EventType.TLS, 5, "192.168.43.20", "updates.example.net", "TLS 1.3 · h2"),
            feed(3, EventType.DNS, 6, "192.168.43.20", "updates.example.net", "AAAA NOERROR · 2001:db8::5 · 31 ms"),
            feed(2, EventType.DNS, 7, "192.168.43.20", "telemetry.example.com", "A · blocked", blocked = true),
        ),
        clients = listOf("192.168.43.20", "192.168.43.57"),
    )

    // Ethernet/IPv4/UDP DNS response for api.example.org A 203.0.113.10, checksums valid.
    private const val DNS_RESPONSE_HEX =
        "a483e7129c01020000aa000108004500004d4d2c40004011160ec0a82b01c0a82b140035c958003933a0" +
            "1a2b8180000100010000000003617069076578616d706c65036f72670000010001c00c000100010000012c0004cb00710a"

    // The api.example.org lookup from the Live feed, opened.
    val packet = EventDetailUiState(
        loading = false,
        detail = EventDetail.Dns(
            DnsEvent(
                id = 8,
                sessionId = 7,
                tsMicros = (NOW - 1_000) * MICROS,
                clientIp = "192.168.43.20",
                serverIp = "192.168.43.1",
                transport = Transport.UDP,
                qname = "api.example.org",
                qtype = 1,
                rcode = 0,
                answers = listOf("203.0.113.10"),
                latencyMs = 18,
                blocked = false,
                ref = PacketRef("7-0001.pcap", 4_096),
            ),
        ),
        hex = HexDump.format(DNS_RESPONSE_HEX.chunked(2).map { it.toInt(16).toByte() }.toByteArray()),
    )

    val sessions = SessionsUiState(
        loading = false,
        sessions = listOf(
            session(7, "Laptop update check", START, null, CaptureMode.BLOCKING, 48_213, 61_442_118, 2, null),
            session(6, null, START - 86_400_000, START - 84_000_000, CaptureMode.PASSIVE, 12_904, 9_812_400, 2, "USER"),
            session(
                5,
                "Smart TV",
                START - 3 * 86_400_000L,
                START - 3 * 86_400_000L + 5_400_000,
                CaptureMode.PASSIVE,
                201_377,
                288_102_551,
                1,
                "HOTSPOT_OFF",
            ),
        ),
    )

    val rules = RulesUiState(
        loading = false,
        rules = listOf(
            BlockRule(1, RuleKind.SUFFIX, "tracker.example", null, enabled = true, hits = 42),
            BlockRule(2, RuleKind.DOMAIN, "telemetry.example.com", null, enabled = true, hits = 17),
            BlockRule(3, RuleKind.DOMAIN, "video.example.net", "192.168.43.57", enabled = true, hits = 3),
            BlockRule(4, RuleKind.CIDR, "198.51.100.0/24", null, enabled = false, hits = 0),
            BlockRule(5, RuleKind.IP, "203.0.113.99", null, enabled = true, hits = 0),
            BlockRule(
                6,
                RuleKind.DEVICE,
                "3c:22:fb:45:10:7e",
                "192.168.43.57",
                enabled = true,
                hits = 128,
                schedule = RuleSchedule(
                    setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                    22 * 60,
                    7 * 60,
                ),
            ),
        ),
    )

    val settings = AppSettings(upstreamDns = listOf("9.9.9.9", "149.112.112.112"), theme = ThemeChoice.DARK)

    @Suppress("LongParameterList")
    private fun feed(
        id: Long,
        type: EventType,
        ageSeconds: Long,
        client: String,
        title: String,
        subtitle: String,
        blocked: Boolean = false,
    ) = FeedItem(id, type, 7, (NOW - ageSeconds * 1_000) * MICROS, client, title, subtitle, blocked)

    @Suppress("LongParameterList")
    private fun session(
        id: Long,
        name: String?,
        start: Long,
        end: Long?,
        mode: CaptureMode,
        packets: Long,
        bytes: Long,
        clients: Int,
        reason: String?,
    ) = SessionSummary(id, name, start, end, "wlan1", "192.168.43.0/24", mode, packets, bytes, 1, bytes, reason, clients)
}
