package com.hotspothelper.core.model.rule

import com.hotspothelper.core.model.net.DomainName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr

// What a block rule matches on.
// DOMAIN and SUFFIX are enforced by the DNS resolver, IP and CIDR by iptables.
enum class RuleKind { DOMAIN, SUFFIX, IP, CIDR }

// A block-mode rule as stored and shown.
// @param scopeClientIp String? - null means all clients, otherwise one client source IP
data class BlockRule(
    val id: Long,
    val kind: RuleKind,
    val value: String,
    val scopeClientIp: String?,
    val enabled: Boolean,
    val hits: Long,
)

// A rule whose value and scope passed validation, ready for the resolver or iptables.
sealed interface ValidatedRule {
    val id: Long
    val scope: IpAddress?

    data class Domain(override val id: Long, val name: DomainName, val includeSubdomains: Boolean, override val scope: IpAddress?) :
        ValidatedRule

    data class Host(override val id: Long, val target: IpCidr, override val scope: IpAddress?) : ValidatedRule
}

// Result of checking user or file input for a rule.
sealed interface RuleValidation {
    data class Valid(val rule: ValidatedRule) : RuleValidation

    data class Invalid(val message: String) : RuleValidation
}

// Validates rule text before it can reach the resolver or a shell command.
// Single entry point so UI, import and service all apply the same checks.
object RuleValidator {
    // @param rule BlockRule - stored or proposed rule
    fun validate(rule: BlockRule): RuleValidation {
        val scope = rule.scopeClientIp?.let { raw ->
            IpAddress.parse(raw) ?: return RuleValidation.Invalid("Client scope '$raw' is not an IP address")
        }
        return when (rule.kind) {
            RuleKind.DOMAIN, RuleKind.SUFFIX -> {
                val name = DomainName.parse(rule.value) ?: return RuleValidation.Invalid("'${rule.value}' is not a valid domain")
                RuleValidation.Valid(ValidatedRule.Domain(rule.id, name, rule.kind == RuleKind.SUFFIX, scope))
            }
            RuleKind.IP -> {
                val ip = IpAddress.parse(rule.value) ?: return RuleValidation.Invalid("'${rule.value}' is not an IP address")
                hostRule(rule.id, IpCidr.of(ip, ip.bitLength), scope)
            }
            RuleKind.CIDR -> {
                val cidr = IpCidr.parse(rule.value) ?: return RuleValidation.Invalid("'${rule.value}' is not a CIDR block")
                hostRule(rule.id, cidr, scope)
            }
        }
    }

    private fun hostRule(id: Long, target: IpCidr, scope: IpAddress?): RuleValidation {
        if (scope != null && (scope is IpAddress.V4) != target.isIpv4) {
            return RuleValidation.Invalid("Client scope and target must both be IPv4 or both IPv6")
        }
        if (target.prefixLength == 0) return RuleValidation.Invalid("Refusing to block the whole address space")
        return RuleValidation.Valid(ValidatedRule.Host(id, target, scope))
    }
}
