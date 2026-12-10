package com.hotspothelper.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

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
    version = 1,
    exportSchema = true,
)
abstract class HotspotDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    abstract fun events(): EventDao

    abstract fun rules(): RuleDao

    companion object {
        const val NAME = "hotspot-helper.db"
    }
}
