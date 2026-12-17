package com.fileapex.presentation.explorer

import com.fileapex.data.files.NameConflictChoice
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NameConflictPromptTest {
    @Test fun eachClashIsAskedInTurn() = runBlocking {
        val prompt = NameConflictPrompt()
        val result = async { prompt.choose(listOf("a.txt", "b.txt")) }
        assertEquals(NameConflictPrompt.Ask("a.txt", 2), withTimeout(5_000) { prompt.ask.filterNotNull().first() })
        prompt.answer(NameConflictChoice.Replace, applyToAll = false)
        assertEquals(NameConflictPrompt.Ask("b.txt", 1), withTimeout(5_000) { prompt.ask.filterNotNull().first { it.name == "b.txt" } })
        prompt.answer(NameConflictChoice.Skip, applyToAll = false)
        assertEquals(mapOf("a.txt" to NameConflictChoice.Replace, "b.txt" to NameConflictChoice.Skip), result.await())
        assertNull(prompt.ask.value)
    }

    @Test fun applyToAllAnswersTheRest() = runBlocking {
        val prompt = NameConflictPrompt()
        val result = async { prompt.choose(listOf("a", "b", "c")) }
        withTimeout(5_000) { prompt.ask.filterNotNull().first() }
        prompt.answer(NameConflictChoice.KeepBoth, applyToAll = true)
        assertEquals(listOf("a", "b", "c").associateWith { NameConflictChoice.KeepBoth }, result.await())
    }

    @Test fun cancellingStopsTheWholeOperation() = runBlocking {
        val prompt = NameConflictPrompt()
        val result = async { prompt.choose(listOf("a")) }
        withTimeout(5_000) { prompt.ask.filterNotNull().first() }
        prompt.cancel()
        assertNull(result.await())
        assertNull(prompt.ask.value)
    }

    @Test fun noClashesNeedNoQuestion() = runBlocking {
        assertEquals(emptyMap<String, NameConflictChoice>(), NameConflictPrompt().choose(emptyList()))
    }
}
