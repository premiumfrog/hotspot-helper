package com.hotspothelper.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import com.hotspothelper.data.event.DeviceUsage
import kotlinx.coroutines.flow.Flow

// Session rows with their client counts for the Sessions screen.
data class SessionWithClients(
    val id: Long,
    val name: String?,
    val startedAtMillis: Long,
    val endedAtMillis: Long?,
    val iface: String,
    val subnet: String,
    val mode: String,
    val packets: Long,
    val bytes: Long,
    val pcapFiles: Int,
    val sizeBytes: Long,
    val stopReason: String?,
    val clientCount: Int,
)

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: SessionEntity): Long

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun get(id: Long): SessionEntity?

    @Query("SELECT * FROM session ORDER BY startedAtMillis ASC")
    suspend fun allOldestFirst(): List<SessionEntity>

    @Query(
        "SELECT s.*, (SELECT COUNT(DISTINCT c.ip) FROM client c WHERE c.sessionId = s.id) AS clientCount " +
            "FROM session s ORDER BY s.startedAtMillis DESC",
    )
    fun observeAll(): Flow<List<SessionWithClients>>

    @Query("UPDATE session SET packets = :packets, bytes = :bytes, pcapFiles = :pcapFiles, sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateCounters(id: Long, packets: Long, bytes: Long, pcapFiles: Int, sizeBytes: Long)

    @Query("UPDATE session SET endedAtMillis = :endedAt, stopReason = :reason WHERE id = :id")
    suspend fun finish(id: Long, endedAt: Long, reason: String)

    // Closes sessions left open by a crash so they show as ended and become eligible for retention.
    @Query("UPDATE session SET endedAtMillis = startedAtMillis, stopReason = 'INTERRUPTED' WHERE endedAtMillis IS NULL AND id != :exceptId")
    suspend fun closeDangling(exceptId: Long)

    @Query("UPDATE session SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String?)

    @Query("UPDATE session SET sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateSize(id: Long, sizeBytes: Long)

    @Query("DELETE FROM session WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface EventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDns(events: List<DnsEventEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHttp(events: List<HttpEventEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTls(events: List<TlsEventEntity>)

    @Upsert
    suspend fun upsertFlows(flows: List<FlowEntity>)

    @Query("SELECT EXISTS(SELECT 1 FROM client WHERE mac = :mac)")
    suspend fun macKnown(mac: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertClientIfAbsent(client: ClientEntity): Long

    // Widens the seen window and keeps a user-set label. Plain UPDATE because SQL UPSERT needs SQLite 3.24 (API 30).
    @Query(
        "UPDATE client SET lastSeenMicros = MAX(lastSeenMicros, :last), firstSeenMicros = MIN(firstSeenMicros, :first) " +
            "WHERE sessionId = :sessionId AND ip = :ip AND mac = :mac",
    )
    suspend fun touchClient(sessionId: Long, ip: String, mac: String, first: Long, last: Long)

    @Transaction
    suspend fun insertBatch(
        dns: List<DnsEventEntity>,
        http: List<HttpEventEntity>,
        tls: List<TlsEventEntity>,
        flows: List<FlowEntity>,
        clients: List<ClientEntity>,
    ) {
        if (dns.isNotEmpty()) insertDns(dns)
        if (http.isNotEmpty()) insertHttp(http)
        if (tls.isNotEmpty()) insertTls(tls)
        if (flows.isNotEmpty()) upsertFlows(flows)
        clients.forEach { client ->
            if (insertClientIfAbsent(client.copy(label = null)) == -1L) {
                touchClient(client.sessionId, client.ip, client.mac, client.firstSeenMicros, client.lastSeenMicros)
            }
        }
    }

    @RawQuery(observedEntities = [DnsEventEntity::class, HttpEventEntity::class, TlsEventEntity::class])
    fun feed(query: SupportSQLiteQuery): PagingSource<Int, FeedRow>

    @Query("SELECT * FROM dns_event WHERE id = :id")
    suspend fun dns(id: Long): DnsEventEntity?

    @Query("SELECT * FROM http_event WHERE id = :id")
    suspend fun http(id: Long): HttpEventEntity?

    @Query("SELECT * FROM tls_event WHERE id = :id")
    suspend fun tls(id: Long): TlsEventEntity?

    @Query("SELECT * FROM dns_event WHERE sessionId = :sessionId ORDER BY tsMicros")
    suspend fun dnsForSession(sessionId: Long): List<DnsEventEntity>

    @Query("SELECT * FROM http_event WHERE sessionId = :sessionId ORDER BY tsMicros")
    suspend fun httpForSession(sessionId: Long): List<HttpEventEntity>

    @Query("SELECT * FROM tls_event WHERE sessionId = :sessionId ORDER BY tsMicros")
    suspend fun tlsForSession(sessionId: Long): List<TlsEventEntity>

    // Flows count toward the window they last saw traffic in; client side is srcIp.
    @Query(
        """
        SELECT c.mac AS mac, MAX(c.ip) AS ip, MAX(c.label) AS label, SUM(f.bytesUp) AS bytesUp, SUM(f.bytesDown) AS bytesDown
        FROM flow f JOIN client c ON c.sessionId = f.sessionId AND c.ip = f.srcIp
        WHERE f.lastTsMicros >= :sinceMicros
        GROUP BY c.mac
        ORDER BY SUM(f.bytesUp) + SUM(f.bytesDown) DESC
        """,
    )
    fun usageSince(sinceMicros: Long): Flow<List<DeviceUsage>>

    @Query("SELECT * FROM flow WHERE sessionId = :sessionId ORDER BY firstTsMicros")
    suspend fun flowsForSession(sessionId: Long): List<FlowEntity>

    @Query("SELECT * FROM client WHERE sessionId = :sessionId ORDER BY firstSeenMicros")
    fun observeClients(sessionId: Long): Flow<List<ClientEntity>>

    @Query("SELECT * FROM client WHERE sessionId = :sessionId ORDER BY firstSeenMicros")
    suspend fun clientsForSession(sessionId: Long): List<ClientEntity>

    @Query("UPDATE client SET label = :label WHERE sessionId = :sessionId AND ip = :ip")
    suspend fun labelClient(sessionId: Long, ip: String, label: String?)

    // Marks the DNS event the block-mode resolver answered: same client and name, closest in time.
    @Query(
        "UPDATE dns_event SET blocked = 1 WHERE id = (SELECT id FROM dns_event WHERE sessionId = :sessionId AND clientIp = :clientIp " +
            "AND qname = :qname AND tsMicros BETWEEN :fromMicros AND :toMicros ORDER BY ABS(tsMicros - :atMicros) LIMIT 1)",
    )
    suspend fun markBlocked(sessionId: Long, clientIp: String, qname: String, atMicros: Long, fromMicros: Long, toMicros: Long): Int

    @Query("DELETE FROM dns_event WHERE sessionId = :sessionId")
    suspend fun deleteDns(sessionId: Long)

    @Query("DELETE FROM http_event WHERE sessionId = :sessionId")
    suspend fun deleteHttp(sessionId: Long)

    @Query("DELETE FROM tls_event WHERE sessionId = :sessionId")
    suspend fun deleteTls(sessionId: Long)

    @Query("DELETE FROM flow WHERE sessionId = :sessionId")
    suspend fun deleteFlows(sessionId: Long)

    @Query("DELETE FROM client WHERE sessionId = :sessionId")
    suspend fun deleteClients(sessionId: Long)
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rule ORDER BY kind, value")
    fun observeAll(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM rule WHERE enabled = 1")
    suspend fun enabled(): List<RuleEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(rule: RuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rules: List<RuleEntity>): List<Long>

    @Query("UPDATE rule SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE rule SET hits = hits + :delta WHERE id = :id")
    suspend fun addHits(id: Long, delta: Long)

    @Query("DELETE FROM rule WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM rule")
    suspend fun clear()
}
