package com.hotspothelper.data.diagnostics

import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.Transport

// Whether capture sees both directions of TCP flows. With tethering offload on, some phones
// forward established flows in hardware or eBPF, so only the first packets of each direction appear.
// @param checkedFlows Int - TCP flows with enough packets to judge
// @param bothDirections Int - flows with packets in both directions
// @param oneDirection Int - flows where one direction is missing or nearly silent
data class FlowDirectionReport(val checkedFlows: Int, val bothDirections: Int, val oneDirection: Int) {
    // Fraction of judged flows that were seen one way only; null when nothing could be judged.
    val oneWayRatio: Double? get() = if (checkedFlows == 0) null else oneDirection.toDouble() / checkedFlows

    // True when the evidence points at offload hiding traffic.
    val offloadSuspected: Boolean get() = (oneWayRatio ?: 0.0) > SUSPECT_RATIO

    companion object {
        private const val MIN_PACKETS = 10
        private const val SUSPECT_RATIO = 0.3
        private const val MIN_SIDE_RATIO_INVERSE = 50

        // @param flows List<FlowRecord> - flows of one session
        fun from(flows: List<FlowRecord>): FlowDirectionReport {
            val judged = flows.filter { it.proto == Transport.TCP && it.packets >= MIN_PACKETS }
            val both = judged.count { flow ->
                val low = minOf(flow.packetsUp, flow.packetsDown)
                val high = maxOf(flow.packetsUp, flow.packetsDown)
                // A real TCP flow ACKs at least every few segments, so a near-silent side means packets went missing.
                low > 0 && low * MIN_SIDE_RATIO_INVERSE >= high
            }
            return FlowDirectionReport(judged.size, both, judged.size - both)
        }
    }
}
