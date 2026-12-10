package com.hotspothelper.data.event

import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.TlsEvent

// One parser drain, written in a single transaction.
data class EventBatch(
    val dns: List<DnsEvent> = emptyList(),
    val http: List<HttpEvent> = emptyList(),
    val tls: List<TlsEvent> = emptyList(),
    val flows: List<FlowRecord> = emptyList(),
    val clients: List<ClientRecord> = emptyList(),
) {
    val isEmpty: Boolean get() = dns.isEmpty() && http.isEmpty() && tls.isEmpty() && flows.isEmpty() && clients.isEmpty()
}
