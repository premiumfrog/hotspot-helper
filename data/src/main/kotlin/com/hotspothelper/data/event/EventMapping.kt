package com.hotspothelper.data.event

import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.data.db.ClientEntity
import com.hotspothelper.data.db.DnsEventEntity
import com.hotspothelper.data.db.FlowEntity
import com.hotspothelper.data.db.HttpEventEntity
import com.hotspothelper.data.db.TextCodec
import com.hotspothelper.data.db.TlsEventEntity

// Conversions between model events and Room rows. Kept in one place so export, detail and feed agree.

internal fun DnsEvent.toEntity() = DnsEventEntity(
    id = id,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    serverIp = serverIp,
    transport = transport.name,
    qname = qname,
    qtype = qtype,
    rcode = rcode,
    answers = TextCodec.encodeList(answers),
    latencyMs = latencyMs,
    blocked = blocked,
    pcapFile = ref?.pcapFile,
    byteOffset = ref?.byteOffset,
)

internal fun DnsEventEntity.toModel() = DnsEvent(
    id = id,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    serverIp = serverIp,
    transport = transport(transport),
    qname = qname,
    qtype = qtype,
    rcode = rcode,
    answers = TextCodec.decodeList(answers),
    latencyMs = latencyMs,
    blocked = blocked,
    ref = ref(pcapFile, byteOffset),
)

internal fun HttpEvent.toEntity() = HttpEventEntity(
    id = id,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    serverIp = serverIp,
    port = port,
    method = method,
    host = host,
    path = path,
    status = status,
    reqHeaders = TextCodec.encodeHeaders(reqHeaders),
    respHeaders = TextCodec.encodeHeaders(respHeaders),
    contentType = contentType,
    bodyPreview = bodyPreview,
    pcapFile = ref?.pcapFile,
    byteOffset = ref?.byteOffset,
)

internal fun HttpEventEntity.toModel() = HttpEvent(
    id = id,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    serverIp = serverIp,
    port = port,
    method = method,
    host = host,
    path = path,
    status = status,
    reqHeaders = TextCodec.decodeHeaders(reqHeaders),
    respHeaders = TextCodec.decodeHeaders(respHeaders),
    contentType = contentType,
    bodyPreview = bodyPreview,
    ref = ref(pcapFile, byteOffset),
)

internal fun TlsEvent.toEntity() = TlsEventEntity(
    id = id,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    serverIp = serverIp,
    port = port,
    sni = sni,
    alpn = TextCodec.encodeCsv(alpn),
    tlsVersion = tlsVersion,
    pcapFile = ref?.pcapFile,
    byteOffset = ref?.byteOffset,
)

internal fun TlsEventEntity.toModel() = TlsEvent(
    id = id,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    serverIp = serverIp,
    port = port,
    sni = sni,
    alpn = TextCodec.decodeCsv(alpn),
    tlsVersion = tlsVersion,
    ref = ref(pcapFile, byteOffset),
)

internal fun FlowRecord.toEntity() = FlowEntity(
    sessionId = sessionId,
    proto = proto.name,
    srcIp = srcIp,
    srcPort = srcPort,
    dstIp = dstIp,
    dstPort = dstPort,
    label = label,
    packetsUp = packetsUp,
    packetsDown = packetsDown,
    bytesUp = bytesUp,
    bytesDown = bytesDown,
    firstTsMicros = firstTsMicros,
    lastTsMicros = lastTsMicros,
)

internal fun FlowEntity.toModel() = FlowRecord(
    sessionId = sessionId,
    proto = transport(proto),
    srcIp = srcIp,
    srcPort = srcPort,
    dstIp = dstIp,
    dstPort = dstPort,
    label = label,
    packetsUp = packetsUp,
    packetsDown = packetsDown,
    bytesUp = bytesUp,
    bytesDown = bytesDown,
    firstTsMicros = firstTsMicros,
    lastTsMicros = lastTsMicros,
)

internal fun ClientRecord.toEntity() = ClientEntity(sessionId, ip, mac, label, firstSeenMicros, lastSeenMicros)

internal fun ClientEntity.toModel() = ClientRecord(sessionId, mac, ip, label, firstSeenMicros, lastSeenMicros)

private fun transport(name: String) = Transport.entries.firstOrNull { it.name == name } ?: Transport.UDP

private fun ref(file: String?, offset: Long?) = if (file != null && offset != null) PacketRef(file, offset) else null
