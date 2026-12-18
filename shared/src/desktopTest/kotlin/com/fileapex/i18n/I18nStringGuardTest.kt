package com.fileapex.i18n

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nStringGuardTest {
    private val i18nDir = File("src/commonMain/composeResources/files/i18n")
    private val languages = listOf("en", "es", "zh-rCN")
    private val sourceRoots = listOf("commonMain", "androidMain", "desktopMain", "jvmCommon").map { File("src/$it/kotlin") }
    private val referencePattern = Regex("""(?:stringRes|AppI18n\.t|AppI18n\.plural)\(([^\n]*)""")
    private val keyLiteral = Regex(""""([a-z][a-z0-9_]*)"""")

    @Test
    fun escapedQuotesAreUnescapedLikeApostrophes() {
        val catalog = parseStringXml("""<string name="q">say \"hi\" and don\'t</string>""")
        assertEquals("say \"hi\" and don't", catalog.string("q"))
    }

    @Test
    fun noShippedStringShowsABackslash() {
        val offenders = languages.flatMap { language ->
            parseStringXml(File(i18nDir, "$language.xml").readText()).snapshotStrings()
                .filterValues { it.contains('\\') }
                .keys.map { "$language:$it" }
        }
        assertTrue("These strings would show a literal backslash: $offenders", offenders.isEmpty())
    }

    @Test
    fun everyKeyTheCodeNamesExistsInEveryLanguage() {
        val missing = linkedSetOf<String>()
        val catalogs = languages.associateWith { parseStringXml(File(i18nDir, "$it.xml").readText()) }
        val plurals = catalogs.getValue("en").snapshotPlurals().keys
        sourceRoots.filter { it.exists() }.flatMap { root -> root.walkTopDown().filter { it.extension == "kt" }.toList() }
            .forEach { file ->
                file.readLines().forEach { line ->
                    referencePattern.findAll(line).forEach { call ->
                        val argument = call.groupValues[1].trimStart()
                        val literals = if (argument.startsWith("if")) keyLiteral.findAll(argument) else keyLiteral.findAll(argument).take(1).takeIf { argument.startsWith("\"") } ?: emptySequence()
                        literals.forEach { literal ->
                            val key = literal.groupValues[1]
                            languages.forEach { language ->
                                val known = catalogs.getValue(language).string(key) != null || key in plurals
                                if (!known) missing += "$language:$key (${file.name})"
                            }
                        }
                    }
                }
            }
        assertTrue("Keys used in code but missing from the string files: $missing", missing.isEmpty())
    }
}
