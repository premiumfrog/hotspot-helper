package com.hotspothelper.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// One start/stop of capture.
@Entity(tableName = "session", indices = [Index("startedAtMillis")])
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String?,
    val startedAtMillis: Long,
    val endedAtMillis: Long?,
    val iface: String,
    val subnet: String,
    val mode: String,
    val packets: Long = 0,
    val bytes: Long = 0,
    val pcapFiles: Int = 0,
    val sizeBytes: Long = 0,
    val stopReason: String? = null,
)

// A device seen during a session. MAC can be randomized per network, so (ip, mac) together identify it.
@Entity(tableName = "client", primaryKeys = ["sessionId", "ip", "mac"], indices = [Index("sessionId", "lastSeenMicros")])
data class ClientEntity(
    val sessionId: Long,
    val ip: String,
    val mac: String,
    val label: String?,
    val firstSeenMicros: Long,
    val lastSeenMicros: Long,
)

@Entity(tableName = "dns_event", indices = [Index("sessionId", "tsMicros"), Index("qname")])
data class DnsEventEntity(
    @PrimaryKey val id: Long,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val serverIp: String,
    val transport: String,
    val qname: String,
    val qtype: Int,
    val rcode: Int?,
    // Newline-separated answer texts.
    val answers: String,
    val latencyMs: Long?,
    val blocked: Boolean,
    val pcapFile: String?,
    val byteOffset: Long?,
)

@Entity(tableName = "http_event", indices = [Index("sessionId", "tsMicros"), Index("host")])
data class HttpEventEntity(
    @PrimaryKey val id: Long,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val serverIp: String,
    val port: Int,
    val method: String,
    val host: String?,
    val path: String,
    val status: Int?,
    // Header lists encoded by TextCodec.
    val reqHeaders: String,
    val respHeaders: String,
    val contentType: String?,
    val bodyPreview: String?,
    val pcapFile: String?,
    val byteOffset: Long?,
)

@Entity(tableName = "tls_event", indices = [Index("sessionId", "tsMicros"), Index("sni")])
data class TlsEventEntity(
    @PrimaryKey val id: Long,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val serverIp: String,
    val port: Int,
    val sni: String?,
    // Comma-separated ALPN ids.
    val alpn: String,
    val tlsVersion: String,
    val pcapFile: String?,
    val byteOffset: Long?,
)

// Per-connection counters, keyed by the 5-tuple and upserted as the parser drains updates.
@Entity(
    tableName = "flow",
    primaryKeys = ["sessionId", "proto", "srcIp", "srcPort", "dstIp", "dstPort"],
    indices = [Index("sessionId", "lastTsMicros")],
)
data class FlowEntity(
    val sessionId: Long,
    val proto: String,
    val srcIp: String,
    val srcPort: Int,
    val dstIp: String,
    val dstPort: Int,
    val label: String?,
    val packetsUp: Long,
    val packetsDown: Long,
    val bytesUp: Long,
    val bytesDown: Long,
    val firstTsMicros: Long,
    val lastTsMicros: Long,
)

// scope is "" for all clients, so the unique index also catches duplicate global rules (SQLite treats NULLs as distinct).
@Entity(tableName = "rule", indices = [Index(value = ["kind", "value", "scope"], unique = true)])
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val value: String,
    val scope: String,
    val enabled: Boolean,
    val hits: Long = 0,
    // Schedule, added in version 2. scheduleDays 0 means always in force; Monday is bit 0.
    @ColumnInfo(defaultValue = "0") val scheduleDays: Int = 0,
    @ColumnInfo(defaultValue = "0") val scheduleStart: Int = 0,
    @ColumnInfo(defaultValue = "0") val scheduleEnd: Int = 0,
)

// One live feed row projected from any event table by FeedQuery; columns mean different things per type.
data class FeedRow(
    val id: Long,
    val type: String,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val serverIp: String,
    val text1: String?,
    val text2: String?,
    val text3: String?,
    val num1: Long?,
    val num2: Long?,
    val blocked: Boolean,
)
