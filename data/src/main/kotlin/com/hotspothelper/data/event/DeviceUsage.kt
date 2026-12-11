package com.hotspothelper.data.event

// Bytes one device sent and received across captured flows, newest label and IP for display.
// @param mac String - the device key; one device can have different IPs across sessions
data class DeviceUsage(
    val mac: String,
    val ip: String,
    val label: String?,
    val bytesUp: Long,
    val bytesDown: Long,
) {
    val total: Long get() = bytesUp + bytesDown
}
