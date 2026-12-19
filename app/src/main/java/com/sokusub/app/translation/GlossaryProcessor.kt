package com.sokusub.app.translation

import com.sokusub.app.data.GlossaryRule
import com.sokusub.app.data.GlossaryStage

/**
 * Single-pass longest-match-first glossary replacer.
 * Prevents cascading re-replacement of already substituted output text.
 */
object GlossaryProcessor {

    fun apply(text: String, rules: List<GlossaryRule>, stage: GlossaryStage): String {
        if (text.isEmpty() || rules.isEmpty()) return text
        val active = rules
            .filter { it.enabled && it.stage == stage && it.source.isNotEmpty() }
            .sortedByDescending { it.source.length }
        if (active.isEmpty()) return text

        val lookup = linkedMapOf<String, String>()
        active.forEach { rule ->
            lookup.putIfAbsent(rule.source, rule.target)
        }
        val pattern = lookup.keys.joinToString("|") { Regex.escape(it) }
        val regex = Regex(pattern)
        return regex.replace(text) { match ->
            lookup[match.value] ?: match.value
        }
    }
}
