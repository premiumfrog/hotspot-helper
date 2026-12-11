package com.hotspothelper.data.event

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.sqlite.db.SimpleSQLiteQuery
import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.data.db.FeedFilter
import com.hotspothelper.data.db.FeedQuery
import com.hotspothelper.data.db.HotspotDatabase
import com.hotspothelper.data.session.PcapRecordReader
import com.hotspothelper.data.session.SessionFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

// A fully loaded event for the detail screen.
sealed interface EventDetail {
    val ref: PacketRef?
    val sessionId: Long

    data class Dns(val event: DnsEvent) : EventDetail {
        override val ref get() = event.ref
        override val sessionId get() = event.sessionId
    }

    data class Http(val event: HttpEvent) : EventDetail {
        override val ref get() = event.ref
        override val sessionId get() = event.sessionId
    }

    data class Tls(val event: TlsEvent) : EventDetail {
        override val ref get() = event.ref
        override val sessionId get() = event.sessionId
    }
}

// Reads and writes parsed events, flows and clients.
@Singleton
class EventRepository @Inject constructor(
    private val db: HotspotDatabase,
    private val files: SessionFiles,
) {
    private val dao get() = db.events()

    // True when a capture has ever stored this MAC.
    // @param mac String - lowercase MAC address
    suspend fun macKnown(mac: String): Boolean = dao.macKnown(mac)

    // @return List<ClientRecord> - devices whose MAC was never stored before, for the new device alert
    suspend fun insert(batch: EventBatch): List<ClientRecord> {
        if (batch.isEmpty) return emptyList()
        val fresh = batch.clients.distinctBy { it.mac }.filter { it.mac.isNotBlank() && !dao.macKnown(it.mac) }
        dao.insertBatch(
            dns = batch.dns.map { it.toEntity() },
            http = batch.http.map { it.toEntity() },
            tls = batch.tls.map { it.toEntity() },
            flows = batch.flows.map { it.toEntity() },
            clients = batch.clients.map { it.toEntity() },
        )
        return fresh
    }

    // Paged feed, newest first, for rows older than the live in-memory window.
    // @param filter FeedFilter - chips and search
    fun feed(filter: FeedFilter): Flow<PagingData<FeedItem>> {
        val (sql, args) = FeedQuery.build(filter)
        return Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false)) {
            dao.feed(SimpleSQLiteQuery(sql, args.toTypedArray()))
        }.flow.map { page -> page.map { row -> FeedQuery.toFeedItem(row) ?: error("unknown feed type ${row.type}") } }
    }

    suspend fun detail(type: EventType, id: Long): EventDetail? = when (type) {
        EventType.DNS -> dao.dns(id)?.let { EventDetail.Dns(it.toModel()) }
        EventType.HTTP -> dao.http(id)?.let { EventDetail.Http(it.toModel()) }
        EventType.TLS -> dao.tls(id)?.let { EventDetail.Tls(it.toModel()) }
    }

    // Raw bytes of the packet an event came from, or null when the file was deleted or the ref is invalid.
    suspend fun rawPacket(sessionId: Long, ref: PacketRef): ByteArray? = withContext(Dispatchers.IO) {
        files.resolve(sessionId, ref.pcapFile)?.let { PcapRecordReader.readAt(it, ref.byteOffset) }
    }

    // Marks the DNS event the resolver blocked, matching client and name within a short window.
    suspend fun markBlocked(sessionId: Long, clientIp: String, qname: String, atMillis: Long): Boolean {
        val at = atMillis * MICROS_PER_MILLI
        val name = qname.trimEnd('.').lowercase()
        return dao.markBlocked(sessionId, clientIp, name, at, at - MATCH_WINDOW_MICROS, at + MATCH_WINDOW_MICROS) > 0
    }

    // Data per device since a moment, largest first. Counts captured time only.
    // @param sinceMicros Long - start of the window, epoch microseconds
    fun usageSince(sinceMicros: Long): Flow<List<DeviceUsage>> = dao.usageSince(sinceMicros)

    fun observeClients(sessionId: Long): Flow<List<ClientRecord>> = dao.observeClients(sessionId).map { rows -> rows.map { it.toModel() } }

    suspend fun labelClient(sessionId: Long, ip: String, label: String?) =
        dao.labelClient(sessionId, ip, label?.let(::cleanLabel)?.takeIf { it.isNotEmpty() })

    suspend fun flows(sessionId: Long): List<FlowRecord> = dao.flowsForSession(sessionId).map { it.toModel() }

    suspend fun dnsForSession(sessionId: Long): List<DnsEvent> = dao.dnsForSession(sessionId).map { it.toModel() }

    suspend fun httpForSession(sessionId: Long): List<HttpEvent> = dao.httpForSession(sessionId).map { it.toModel() }

    suspend fun tlsForSession(sessionId: Long): List<TlsEvent> = dao.tlsForSession(sessionId).map { it.toModel() }

    private companion object {
        const val PAGE_SIZE = 100
        const val MICROS_PER_MILLI = 1_000L
        const val MATCH_WINDOW_MICROS = 5_000_000L
        const val MAX_LABEL = 40

        fun cleanLabel(text: String) = text.filterNot { it.isISOControl() }.trim().take(MAX_LABEL)
    }
}
