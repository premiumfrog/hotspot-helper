package com.hotspothelper.core.model.rule

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RuleValidatorTest {
    private fun rule(kind: RuleKind, value: String, scope: String? = null) = BlockRule(1, kind, value, scope, true, 0)

    @Test
    fun `accepts each kind`() {
        assertTrue(RuleValidator.validate(rule(RuleKind.DOMAIN, "ads.example.com")) is RuleValidation.Valid)
        assertTrue(RuleValidator.validate(rule(RuleKind.SUFFIX, "tracker.net", "192.168.43.5")) is RuleValidation.Valid)
        val host = RuleValidator.validate(rule(RuleKind.IP, "93.184.216.34")) as RuleValidation.Valid
        assertEquals("93.184.216.34/32", (host.rule as ValidatedRule.Host).target.toString())
        assertTrue(RuleValidator.validate(rule(RuleKind.CIDR, "2001:db8::/32")) is RuleValidation.Valid)
    }

    @Test
    fun `rejects injection, mixed families and catch-all blocks`() {
        assertTrue(RuleValidator.validate(rule(RuleKind.IP, "1.2.3.4 -j ACCEPT")) is RuleValidation.Invalid)
        assertTrue(RuleValidator.validate(rule(RuleKind.DOMAIN, "a.com\$(id)")) is RuleValidation.Invalid)
        assertTrue(RuleValidator.validate(rule(RuleKind.CIDR, "10.0.0.0/8", "fe80::1")) is RuleValidation.Invalid)
        assertTrue(RuleValidator.validate(rule(RuleKind.CIDR, "0.0.0.0/0")) is RuleValidation.Invalid)
        assertTrue(RuleValidator.validate(rule(RuleKind.DOMAIN, "a.com", "not-an-ip")) is RuleValidation.Invalid)
    }
}
