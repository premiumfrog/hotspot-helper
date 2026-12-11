package com.hotspothelper.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.rule.RuleKind
import com.hotspothelper.core.model.rule.RuleSchedule
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.StopReason
import com.hotspothelper.core.model.settings.ThemeChoice
import com.hotspothelper.data.db.FeedFilter
import com.hotspothelper.data.db.FeedQuery
import com.hotspothelper.data.db.HotspotDatabase
import com.hotspothelper.data.event.EventBatch
import com.hotspothelper.data.event.EventRepository
import com.hotspothelper.data.retention.RetentionManager
import com.hotspothelper.data.rule.AddRuleResult
import com.hotspothelper.data.rule.RuleRepository
import com.hotspothelper.data.session.SessionFiles
import com.hotspothelper.data.session.SessionRepository
import com.hotspothelper.data.settings.InvalidSettingException
import com.hotspothelper.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDateTime

// Room and DataStore repositories against an in-memory database on the JVM.
@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var db: HotspotDatabase
    private lateinit var files: SessionFiles
    private lateinit var sessions: SessionRepository
    private lateinit var events: EventRepository
    private lateinit var rules: RuleRepository
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, HotspotDatabase::class.java).allowMainThreadQueries().build()
        files = SessionFiles(temp.newFolder("files"))
        sessions = SessionRepository(db, files)
        events = EventRepository(db, files)
        rules = RuleRepository(db)
        settings = SettingsRepository(PreferenceDataStoreFactory.create { File(temp.root, "settings.preferences_pb") })
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun deleteRemovesRowsAndFilesButNeverTheRunningSession() = runBlocking {
        val id = sessions.create("wlan1", "192.168.43.0/24", CaptureMode.PASSIVE, 1_000)
        File(files.dir(id), "capture-000.pcap").writeBytes(ByteArray(10))
        events.insert(EventBatch(dns = listOf(dns(id, 1, "example.com"))))

        assertFalse(sessions.delete(id))
        sessions.finish(id, 2_000, StopReason.USER)
        assertEquals(10L, sessions.get(id)?.sizeBytes)
        assertTrue(sessions.delete(id))
        assertEquals(null, sessions.get(id))
        assertFalse(files.dir(id).exists())
        assertEquals(emptyList<DnsEvent>(), events.dnsForSession(id))
    }

    @Test
    fun reconcileClosesDanglingSessionsAndRemovesOrphanDirectories() = runBlocking {
        val crashed = sessions.create("wlan1", "10.0.0.0/24", CaptureMode.BLOCKING, 1_000)
        File(files.sessionsDir, "999").mkdirs()
        sessions.reconcile(runningId = null)
        assertEquals("INTERRUPTED", sessions.get(crashed)?.stopReason)
        assertFalse(File(files.sessionsDir, "999").exists())
    }

    @Test
    fun onlyAMacNeverStoredBeforeCountsAsNew() = runBlocking {
        val first = sessions.create("wlan1", "192.168.43.0/24", CaptureMode.PASSIVE, 0)
        val laptop = ClientRecord(first, "a4:83:e7:12:9c:01", "192.168.43.20", null, 1, 2)
        assertEquals(listOf(laptop), events.insert(EventBatch(clients = listOf(laptop, laptop.copy(lastSeenMicros = 3)))))
        assertEquals(emptyList<ClientRecord>(), events.insert(EventBatch(clients = listOf(laptop.copy(lastSeenMicros = 4)))))

        val second = sessions.create("wlan1", "192.168.43.0/24", CaptureMode.PASSIVE, 10)
        val again = laptop.copy(sessionId = second, ip = "192.168.43.21")
        val phone = ClientRecord(second, "3c:22:fb:45:10:7e", "192.168.43.57", null, 11, 12)
        assertEquals(listOf(phone), events.insert(EventBatch(clients = listOf(again, phone))))
    }

    @Test
    fun usageAddsUpPerDeviceInsideTheWindow() = runBlocking {
        val id = sessions.create("wlan1", "192.168.43.0/24", CaptureMode.PASSIVE, 0)
        val laptop = ClientRecord(id, "a4:83:e7:12:9c:01", "192.168.43.20", null, 1, 2)
        val phone = ClientRecord(id, "3c:22:fb:45:10:7e", "192.168.43.57", null, 1, 2)

        fun flow(ip: String, port: Int, up: Long, down: Long, last: Long) =
            FlowRecord(id, Transport.TCP, ip, port, "203.0.113.10", 443, null, 1, 1, up, down, last - 1, last)
        events.insert(
            EventBatch(
                flows = listOf(
                    flow("192.168.43.20", 50_000, up = 100, down = 900, last = 2_000),
                    flow("192.168.43.20", 50_001, up = 50, down = 50, last = 3_000),
                    flow("192.168.43.57", 50_002, up = 10, down = 10, last = 3_000),
                    flow("192.168.43.57", 50_003, up = 5_000, down = 5_000, last = 500),
                ),
                clients = listOf(laptop, phone),
            ),
        )

        val usage = events.usageSince(1_000).first()

        assertEquals(listOf(laptop.mac, phone.mac), usage.map { it.mac })
        assertEquals(listOf(1_100L, 20L), usage.map { it.total })
    }

    @Test
    fun themeIsSavedAndUnknownValuesFallBack() = runBlocking {
        assertEquals(ThemeChoice.SYSTEM, settings.current().theme)
        settings.setTheme(ThemeChoice.RED_LIGHT)
        assertEquals(ThemeChoice.RED_LIGHT, settings.current().theme)
        val prefs = mutablePreferencesOf(stringPreferencesKey("theme") to "NEON")
        assertEquals(ThemeChoice.SYSTEM, SettingsRepository.decode(prefs).theme)
    }

    @Test
    fun seenMacsAreReportedOnlyOnce() = runBlocking {
        assertEquals(setOf("aa:aa:aa:aa:aa:01", "aa:aa:aa:aa:aa:02"), settings.markSeen(listOf("aa:aa:aa:aa:aa:01", "aa:aa:aa:aa:aa:02")))
        assertEquals(setOf("aa:aa:aa:aa:aa:03"), settings.markSeen(listOf("aa:aa:aa:aa:aa:02", "aa:aa:aa:aa:aa:03")))
        assertEquals(emptySet<String>(), settings.markSeen(listOf("aa:aa:aa:aa:aa:01")))
    }

    @Test
    fun retentionKeepsTheRunningSession() = runBlocking {
        settings.setRetentionTotalMb(100)
        val old = sessions.create("wlan1", "10.0.0.0/24", CaptureMode.PASSIVE, 1)
        sessions.finish(old, 2, StopReason.USER)
        val running = sessions.create("wlan1", "10.0.0.0/24", CaptureMode.PASSIVE, 3)
        val deleted = RetentionManager(sessions, settings).enforce(running, nowMillis = 400L * 24 * 60 * 60 * 1000)
        assertEquals(listOf(old), deleted)
        assertTrue(sessions.get(running) != null)
    }

    @Test
    fun clientsAreMergedAndBlockedQueriesMarked() = runBlocking {
        val id = sessions.create("wlan1", "192.168.43.0/24", CaptureMode.BLOCKING, 0)
        val client = ClientRecord(id, "aa:bb:cc:dd:ee:ff", "192.168.43.2", null, 100, 200)
        events.insert(EventBatch(dns = listOf(dns(id, 1, "ads.example.com", tsMicros = 5_000_000)), clients = listOf(client)))
        events.labelClient(id, "192.168.43.2", "Laptop\u0007")
        events.insert(EventBatch(clients = listOf(client.copy(firstSeenMicros = 50, lastSeenMicros = 900))))

        val merged = events.observeClients(id).first().single()
        assertEquals(50L, merged.firstSeenMicros)
        assertEquals(900L, merged.lastSeenMicros)
        assertEquals("Laptop", merged.label)
        assertTrue(events.markBlocked(id, "192.168.43.2", "ADS.example.com.", atMillis = 6_000))
        assertTrue(events.dnsForSession(id).single().blocked)
    }

    @Test
    fun feedQueryFiltersAndTreatsSearchTextLiterally() = runBlocking {
        val id = sessions.create("wlan1", "192.168.43.0/24", CaptureMode.PASSIVE, 0)
        events.insert(EventBatch(dns = listOf(dns(id, 1, "a_b.example.com"), dns(id, 2, "axb.example.com"))))
        val (sql, args) = FeedQuery.build(FeedFilter(sessionId = id, types = setOf(EventType.DNS), search = "a_b"))
        val count = db.query(SimpleSQLiteQuery(sql, args.toTypedArray())).use { it.count }
        assertEquals(1, count)
    }

    @Test
    fun rulesAreValidatedNormalizedAndDeduplicated() = runBlocking {
        assertTrue(rules.add(RuleKind.DOMAIN, "Ads.Example.COM.", null) is AddRuleResult.Added)
        assertEquals(AddRuleResult.Duplicate, rules.add(RuleKind.DOMAIN, "ads.example.com", ""))
        assertTrue(rules.add(RuleKind.DOMAIN, "bad name;rm -rf", null) is AddRuleResult.Invalid)
        assertTrue(rules.add(RuleKind.CIDR, "0.0.0.0/0", null) is AddRuleResult.Invalid)
        assertTrue(rules.add(RuleKind.IP, "10.0.0.9", "192.168.43.2") is AddRuleResult.Added)

        val imported = rules.importHosts("0.0.0.0 ads.example.com\n0.0.0.0 t.example.net\njunk junk\n".byteInputStream())
        assertEquals(1, imported.added)
        assertEquals(1, imported.duplicates)
        assertEquals(1, imported.invalidLines)
        assertEquals(3, rules.enabledValidated().size)
    }

    @Test
    fun scheduledRulesApplyOnlyInsideTheirWindow() = runBlocking {
        val nights = RuleSchedule(setOf(DayOfWeek.MONDAY), 22 * 60, 7 * 60)
        assertTrue(rules.add(RuleKind.DEVICE, "3C:22:FB:45:10:7E", "192.168.43.57", nights) is AddRuleResult.Added)
        val stored = rules.observeAll().first().single()
        assertEquals("3c:22:fb:45:10:7e", stored.value)
        assertEquals(nights, stored.schedule)
        // Mon 2026-12-07 23:00 is inside, the following Tuesday noon is not.
        assertEquals(1, rules.enabledValidated(LocalDateTime.of(2026, 12, 7, 23, 0)).size)
        assertEquals(0, rules.enabledValidated(LocalDateTime.of(2026, 12, 8, 12, 0)).size)
        assertEquals(listOf(nights), rules.enabledSchedules())
    }

    // A version 1 rule table gains the schedule columns, keeps its rules, and passes Room's full schema check.
    // The v1 file is made by building today's schema and rebuilding the rule table without the new columns.
    @Test
    fun migrationFromVersion1KeepsRulesAlwaysOn() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        Room.databaseBuilder(context, HotspotDatabase::class.java, name).allowMainThreadQueries().build().apply {
            RuleRepository(this).add(RuleKind.DOMAIN, "ads.example.com", null)
            close()
        }
        val raw = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            ).build(),
        )
        raw.writableDatabase.apply {
            execSQL(
                "CREATE TABLE `rule_v1` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, " +
                    "`value` TEXT NOT NULL, `scope` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `hits` INTEGER NOT NULL)",
            )
            execSQL("INSERT INTO rule_v1 SELECT id, kind, value, scope, enabled, hits FROM rule")
            execSQL("DROP TABLE rule")
            execSQL("ALTER TABLE rule_v1 RENAME TO rule")
            execSQL("CREATE UNIQUE INDEX `index_rule_kind_value_scope` ON `rule` (`kind`, `value`, `scope`)")
            version = 1
        }
        raw.close()
        val migrated = Room.databaseBuilder(context, HotspotDatabase::class.java, name)
            .addMigrations(HotspotDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            val rule = RuleRepository(migrated).observeAll().first().single()
            assertEquals("ads.example.com", rule.value)
            assertNull(rule.schedule)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun settingsRejectBadInputAndFallBackOnBadStoredValues() = runBlocking {
        settings.setInterfaceOverride("wlan2")
        settings.setUpstreamDns(listOf("1.1.1.1", " 2606:4700:4700::1111 "))
        val current = settings.current()
        assertEquals("wlan2", current.interfaceOverride)
        assertEquals(listOf("1.1.1.1", "2606:4700:4700::1111"), current.upstreamDns)
        assertThrows { settings.setInterfaceOverride("wlan0; reboot") }
        assertThrows { settings.setRotationMb(1) }
        assertThrows { settings.setUpstreamDns(listOf("dns.google")) }
    }

    private suspend fun assertThrows(block: suspend () -> Unit) {
        val thrown = runCatching { block() }.exceptionOrNull()
        assertTrue("expected InvalidSettingException, got $thrown", thrown is InvalidSettingException)
    }

    private fun dns(sessionId: Long, seq: Long, name: String, tsMicros: Long = seq) = DnsEvent(
        id = (sessionId shl 32) + seq,
        sessionId = sessionId,
        tsMicros = tsMicros,
        clientIp = "192.168.43.2",
        serverIp = "192.168.43.1",
        transport = Transport.UDP,
        qname = name,
        qtype = 1,
        rcode = 0,
        answers = emptyList(),
        latencyMs = null,
        blocked = false,
        ref = null,
    )
}
