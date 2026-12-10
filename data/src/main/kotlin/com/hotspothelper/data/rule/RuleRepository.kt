package com.hotspothelper.data.rule

import androidx.room.withTransaction
import com.hotspothelper.core.model.rule.BlockRule
import com.hotspothelper.core.model.rule.RuleKind
import com.hotspothelper.core.model.rule.RuleValidation
import com.hotspothelper.core.model.rule.RuleValidator
import com.hotspothelper.core.model.rule.ValidatedRule
import com.hotspothelper.data.db.HotspotDatabase
import com.hotspothelper.data.db.RuleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

// Outcome of adding one rule.
sealed interface AddRuleResult {
    data class Added(val id: Long) : AddRuleResult

    data object Duplicate : AddRuleResult

    data class Invalid(val message: String) : AddRuleResult
}

// Outcome of a hosts-file import.
data class ImportResult(val added: Int, val duplicates: Int, val invalidLines: Int, val truncated: Boolean)

// Block-mode rules. Every write goes through RuleValidator, so the resolver and iptables only see checked values.
@Singleton
class RuleRepository @Inject constructor(private val db: HotspotDatabase) {
    private val dao get() = db.rules()

    fun observeAll(): Flow<List<BlockRule>> = dao.observeAll().map { rows -> rows.mapNotNull { it.toModel() } }

    // @param kind RuleKind - what the value is
    // @param value String - user text
    // @param scopeClientIp String? - null or blank for all clients
    suspend fun add(kind: RuleKind, value: String, scopeClientIp: String?): AddRuleResult {
        val draft = BlockRule(0, kind, value.trim(), scopeClientIp?.trim()?.takeIf { it.isNotEmpty() }, enabled = true, hits = 0)
        return when (val checked = RuleValidator.validate(draft)) {
            is RuleValidation.Invalid -> AddRuleResult.Invalid(checked.message)
            is RuleValidation.Valid -> {
                val id = dao.insert(canonical(draft, checked.rule))
                if (id == -1L) AddRuleResult.Duplicate else AddRuleResult.Added(id)
            }
        }
    }

    // Imports a hosts file as DOMAIN rules for all clients, in one transaction.
    // @param input InputStream - untrusted file contents, closed by the caller
    suspend fun importHosts(input: InputStream): ImportResult = withContext(Dispatchers.IO) {
        val parsed = input.bufferedReader(Charsets.UTF_8).useLines { HostsFileParser.parse(it) }
        val rows = parsed.domains.map { RuleEntity(kind = RuleKind.DOMAIN.name, value = it.value, scope = ALL_CLIENTS, enabled = true) }
        val ids = db.withTransaction { rows.chunked(INSERT_CHUNK).flatMap { dao.insertAll(it) } }
        val added = ids.count { it != -1L }
        ImportResult(added = added, duplicates = ids.size - added, invalidLines = parsed.invalidLines, truncated = parsed.truncated)
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun clear() = dao.clear()

    // Enabled rules that still validate; a row edited outside the app cannot reach the system unchecked.
    suspend fun enabledValidated(): List<ValidatedRule> = dao.enabled().mapNotNull { row ->
        (row.toModel()?.let(RuleValidator::validate) as? RuleValidation.Valid)?.rule
    }

    // @param hits Map<Long, Long> - rule id to hits since the last call
    suspend fun addHits(hits: Map<Long, Long>) {
        if (hits.isEmpty()) return
        db.withTransaction { hits.forEach { (id, delta) -> if (delta > 0) dao.addHits(id, delta) } }
    }

    private companion object {
        const val ALL_CLIENTS = ""
        const val INSERT_CHUNK = 500

        // Stores the normalized form so "Example.COM." and "example.com" are one rule.
        fun canonical(draft: BlockRule, rule: ValidatedRule): RuleEntity {
            val value = when (rule) {
                is ValidatedRule.Domain -> rule.name.value
                is ValidatedRule.Host -> if (draft.kind == RuleKind.IP) rule.target.network.toCanonicalString() else rule.target.toString()
            }
            return RuleEntity(kind = draft.kind.name, value = value, scope = rule.scope?.toCanonicalString() ?: ALL_CLIENTS, enabled = true)
        }

        fun RuleEntity.toModel(): BlockRule? {
            val kind = RuleKind.entries.firstOrNull { it.name == kind } ?: return null
            return BlockRule(id, kind, value, scope.takeIf { it.isNotEmpty() }, enabled, hits)
        }
    }
}
