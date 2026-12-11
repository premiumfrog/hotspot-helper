package com.hotspothelper.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// The event index. The pcap files are the full record; this database points back into them.
@Database(
    entities = [
        SessionEntity::class,
        ClientEntity::class,
        DnsEventEntity::class,
        HttpEventEntity::class,
        TlsEventEntity::class,
        FlowEntity::class,
        RuleEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class HotspotDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    abstract fun events(): EventDao

    abstract fun rules(): RuleDao

    companion object {
        const val NAME = "hotspot-helper.db"

        // Version 2 adds rule schedules; existing rules stay always-on.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("scheduleDays", "scheduleStart", "scheduleEnd").forEach { column ->
                    db.execSQL("ALTER TABLE rule ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
                }
            }
        }
    }
}
