package com.fileapex.presentation

import com.fileapex.platform.hostFileSizeBase

/**
 * What the owner typed into a search field: plain text, matched as one phrase, plus filter words that all have to hold.
 * `ext:pdf,txt` picks files by extension, `size:>10mb` by size (no sign means at least), `!word` leaves out, also
 * in front of a filter. Quotes keep words together: `!"draft v2"`. A filter still being typed is ignored, so the list does not go empty between two letters.
 */
class SearchQuery private constructor(val text: String, private val rules: List<Rule>) {
    private class Subject(val texts: List<String>, val fileName: String?, val sizeBytes: Long?)

    private fun interface Rule {
        fun allows(subject: Subject): Boolean
    }

    val isEmpty: Boolean get() = text.isEmpty() && rules.isEmpty()

    /** [fileName] and [sizeBytes] are null for something that is not a file; no `ext:` or `size:` picks it then. */
    fun matches(texts: List<String>, fileName: String?, sizeBytes: Long?): Boolean {
        if (text.isNotEmpty() && texts.none { it.contains(text, ignoreCase = true) }) return false
        if (rules.isEmpty()) return true
        val subject = Subject(texts, fileName, sizeBytes)
        return rules.all { it.allows(subject) }
    }

    companion object {
        private val SIZE = Regex("(<=|>=|<|>|=)?(\\d+(?:[.,]\\d+)?)([kmgt]?)b?", RegexOption.IGNORE_CASE)
        private val SIZE_BEING_TYPED = Regex("[<>=]*")
        private val WORDS = Regex("!?\"[^\"]*\"?|\\S+")
        private val IGNORED = Rule { true }

        fun parse(raw: String, unitBase: Int = hostFileSizeBase()): SearchQuery {
            val rules = mutableListOf<Rule>()
            val all = WORDS.findAll(raw).map { it.value }.toList()
            val words = all.filter { word ->
                val rule = quoteOf(word) ?: ruleOf(word, unitBase) ?: return@filter true
                if (rule !== IGNORED) rules += rule
                false
            }
            val untouched = rules.isEmpty() && words.size == all.size
            return SearchQuery(if (untouched) raw.trim() else words.joinToString(" "), rules)
        }

        /** A phrase in quotes; the closing one may still be missing. Null when [word] does not start with a quote. */
        private fun quoteOf(word: String): Rule? {
            val quoted = word.removePrefix("!")
            if (!quoted.startsWith('"')) return null
            val phrase = quoted.trim('"').trim()
            if (phrase.isEmpty()) return IGNORED
            val wanted = !word.startsWith("!")
            return Rule { subject -> subject.texts.any { it.contains(phrase, ignoreCase = true) } == wanted }
        }

        /** Null when [word] is plain text. */
        private fun ruleOf(word: String, unitBase: Int): Rule? {
            if (!word.startsWith("!")) return filterOf(word, unitBase)
            val rest = word.drop(1)
            if (rest.isEmpty()) return IGNORED
            val inner = filterOf(rest, unitBase) ?: return Rule { subject -> subject.texts.none { it.contains(rest, ignoreCase = true) } }
            return if (inner === IGNORED) IGNORED else Rule { !inner.allows(it) }
        }

        private fun filterOf(word: String, unitBase: Int): Rule? {
            val value = word.substringAfter(':', "")
            return when (word.substringBefore(':').lowercase()) {
                "ext" -> if (':' in word) extensionRule(value) else null
                "size" -> if (':' in word) sizeRule(value, unitBase) else null
                else -> null
            }
        }

        private fun extensionRule(value: String): Rule {
            val endings = value.split(',').map { it.trim().trimStart('.') }.filter { it.isNotEmpty() }.map { ".$it" }
            if (endings.isEmpty()) return IGNORED
            return Rule { subject -> subject.fileName != null && endings.any { subject.fileName.endsWith(it, ignoreCase = true) } }
        }

        private fun sizeRule(value: String, unitBase: Int): Rule? {
            if (SIZE_BEING_TYPED.matches(value)) return IGNORED
            val (sign, number, unit) = SIZE.matchEntire(value)?.destructured ?: return null
            var factor = 1.0
            repeat(if (unit.isEmpty()) 0 else "kmgt".indexOf(unit.lowercase()) + 1) { factor *= unitBase }
            val limit = (number.replace(',', '.').toDouble() * factor).toLong()
            return Rule { subject ->
                val size = subject.sizeBytes ?: return@Rule false
                when (sign) {
                    "<" -> size < limit
                    "<=" -> size <= limit
                    ">" -> size > limit
                    "=" -> size == limit
                    else -> size >= limit
                }
            }
        }
    }
}
