package com.fileapex.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.LocalAppTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Folding, unfolding and rotating swap the phone and wide layouts; the screen both of them host must not start over. */
@OptIn(ExperimentalComposeUiApi::class)
class KeptStateTest {
    private var typed: ((String) -> Unit)? = null
    private var shownText = ""
    private var list: LazyListState? = null
    private val focus = FocusRequester()
    private var focused = false
    private var otherScreen by mutableStateOf(false)
    private var simple by mutableStateOf(true)
    private var time = 0L

    @Composable
    private fun Page() {
        var text by rememberKept("text") { mutableStateOf("") }
        typed = { text = it }
        shownText = text
        val state = rememberKeptList("list")
        list = state
        // The real screens measure their own content too, which makes each of them several compositions.
        Scaffold { BoxWithConstraints { Column(Modifier.fillMaxSize()) {
            Box(Modifier.height(if (simple) 4.dp else 8.dp))
            BasicTextField(text, { text = it }, Modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused }.keepFocusAcrossLayouts("text"))
            LazyColumn(state = state, modifier = Modifier.weight(1f)) { items(200) { Box(Modifier.height(40.dp)) } }
        } } }
    }

    private fun check(phone: @Composable (@Composable () -> Unit) -> Unit, wide: @Composable (@Composable () -> Unit) -> Unit) {
        for (typing in listOf(true, false)) check(typing, phone, wide)
    }

    private fun check(typing: Boolean, phone: @Composable (@Composable () -> Unit) -> Unit, wide: @Composable (@Composable () -> Unit) -> Unit) {
        otherScreen = false
        val scene = ImageComposeScene(width = 1000, height = 800, density = Density(1f)) {
            CompositionLocalProvider(LocalKeptState provides remember(otherScreen) { KeptState() }) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    if (otherScreen) Box(Modifier.fillMaxSize())
                    else if (maxWidth >= 600.dp) wide { Page() } else phone { Page() }
                }
            }
        }
        fun frames() = repeat(5) { time += 16; scene.render(time * 1_000_000L).close() }
        fun width(px: Int) {
            scene.constraints = Constraints.fixed(px, 800)
            frames()
        }
        try {
            frames()
            typed!!("half a sentence")
            frames()
            runBlocking { list!!.scrollToItem(57, 13) }
            frames()
            if (typing) focus.requestFocus()
            frames()
            assertEquals(typing, focused)
            for (px in listOf(500, 1000, 500)) {
                width(px)
                assertEquals("the keyboard stays with the field at $px", typing, focused)
                assertEquals("typed text at $px", "half a sentence", shownText)
                assertEquals("scroll at $px", 57 to 13, list!!.firstVisibleItemIndex to list!!.firstVisibleItemScrollOffset)
            }
            otherScreen = true
            frames()
            otherScreen = false
            frames()
            assertEquals("a screen that was really left starts fresh", "", shownText)
        } finally {
            scene.close()
        }
    }

    @Test
    fun theScreenSurvivesASwapBetweenPlainLayouts() = check(phone = { c -> Column { c() } }, wide = { c -> Row { Box { c() } } })

    @Test
    fun theScreenSurvivesMovingIntoAScaffoldAndBack() = check(
        phone = { c -> Scaffold { Column { c() } } },
        wide = { c -> Row { Box { c() } } }
    )

    @Test
    fun theScreenSurvivesMovingBetweenTwoMeasuredContainers() = check(
        phone = { c -> Scaffold { Column { c() } } },
        wide = { c -> Row { BoxWithConstraints { Row { c() } } } }
    )

    /** Moving the screen itself crashed Compose here: the theme redraws every screen in the pass that changes its host. */
    @Test
    fun changingTheThemeAndTheLayoutKeepsThePage() {
        simple = true
        var wide by mutableStateOf(true)
        val scene = ImageComposeScene(width = 1000, height = 800, density = Density(1f)) {
            CompositionLocalProvider(LocalKeptState provides remember { KeptState() }, LocalAppTheme provides if (simple) AppTheme.SIMPLE else AppTheme.CLEAN) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    if (simple) Scaffold { BoxWithConstraints { if (wide) Row { Page() } else Column { Page() } } }
                    else if (wide) Row { Page() } else Scaffold { Column { Page() } }
                }
            }
        }
        fun frames() = repeat(4) { time += 16; scene.render(time * 1_000_000L).close() }
        try {
            frames()
            typed!!("kept")
            for (step in 0 until 6) {
                if (step % 2 == 0) simple = !simple else wide = !wide
                frames()
                assertEquals("kept", shownText)
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun aNewInputStartsFreshAndTheSameInputKeeps() {
        val kept = KeptState()
        val first = kept.get("name", listOf("a.txt")) { mutableStateOf("a") }
        first.value = "half typed"
        assertEquals("half typed", kept.get("name", listOf("a.txt")) { mutableStateOf("a") }.value)
        assertEquals("b", kept.get("name", listOf("b.txt")) { mutableStateOf("b") }.value)
        assertEquals("a dialog opened again starts over", "a", kept.get("name", listOf("a.txt")) { mutableStateOf("a") }.value)
    }

    @Test
    fun twoHoldersOnOnePageStayApart() {
        val page = KeptState()
        val left = page.get("left", emptyList()) { KeptState() }
        val right = page.get("right", emptyList()) { KeptState() }
        left.get("filter", emptyList()) { mutableStateOf("") }.value = "left only"
        assertEquals("", right.get("filter", emptyList()) { mutableStateOf("") }.value)
    }

    @Test
    fun workOnAPageStopsWhenThePageIsLeftOrItsDialogIsClosed() {
        val page = KeptState()
        val dialog = page.get("dialog", listOf("a.txt")) { KeptState() }
        val inDialog = dialog.scope.coroutineContext[Job]!!
        val onPage = page.scope.coroutineContext[Job]!!
        assertSame(dialog, page.get("dialog", listOf("a.txt")) { KeptState() })
        assertTrue("another layout asks for the same dialog", inDialog.isActive)
        page.get("dialog", listOf(null)) { KeptState() }
        assertFalse("closing the dialog stops its work", inDialog.isActive)
        assertTrue(onPage.isActive)
        val next = page.get("dialog", listOf("b.txt")) { KeptState() }.scope.coroutineContext[Job]!!
        page.close()
        assertFalse(onPage.isActive)
        assertFalse("leaving the page stops what is open on it", next.isActive)
    }

    @Test
    fun theCursorStaysWhereItWasSoTypingGoesOn() {
        var text by mutableStateOf("")
        val scene = ImageComposeScene(width = 1000, height = 800, density = Density(1f)) {
            KeptPage("page") {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val page: @Composable () -> Unit = {
                        val field = rememberKeptField("search", text) { text = it.filter(Char::isLetter) }
                        BasicTextField(field.value, field::change)
                    }
                    if (maxWidth >= 600.dp) Row { page() } else Column { page() }
                }
            }
        }
        fun frames() = repeat(4) { time += 16; scene.render(time * 1_000_000L).close() }
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        fun field() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }.single { SemanticsActions.SetText in it.config }.config
        fun cursor() = field()[SemanticsProperties.TextSelectionRange]
        try {
            frames()
            field()[SemanticsActions.SetText].action!!.invoke(AnnotatedString("half"))
            frames()
            assertEquals("half", text)
            for (at in listOf(4, 2)) {
                field()[SemanticsActions.SetSelection].action!!.invoke(at, at, false)
                frames()
                for (px in listOf(500, 1000)) {
                    scene.constraints = Constraints.fixed(px, 800)
                    frames()
                    assertEquals("at $px", TextRange(at), cursor())
                }
            }
            field()[SemanticsActions.SetText].action!!.invoke(AnnotatedString("half1"))
            frames()
            assertEquals("what the owner of the text refuses is not shown", "half", field()[SemanticsProperties.EditableText].text)
            text = ""
            frames()
            assertEquals("", field()[SemanticsProperties.EditableText].text)
        } finally {
            scene.close()
        }
    }
}
