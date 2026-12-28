package com.fileapex.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * What the user was doing on one page: scroll positions, typed text, open dialogs. Folding, rotating or resizing swaps the
 * phone and wide layouts, which build their screens anew, so this lives above the swap. Make a new one per page: leaving a
 * page drops it.
 */
class KeptState : AutoCloseable {
    internal class Entry(val inputs: List<Any?>, val value: Any)

    internal val entries = HashMap<String, Entry>()

    internal inline fun <reified T : Any> get(key: String, inputs: List<Any?>, create: () -> T): T {
        val held = entries[key]
        if (held != null && held.inputs == inputs) (held.value as? T)?.let { return it }
        (held?.value as? AutoCloseable)?.close()
        return create().also { entries[key] = Entry(inputs, it) }
    }

    private val running = lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    /** For work that goes on through a layout change and stops when the page or dialog is closed. */
    internal val scope: CoroutineScope by running

    override fun close() {
        if (running.isInitialized()) scope.cancel()
        entries.values.forEach { (it.value as? AutoCloseable)?.close() }
        entries.clear()
    }
}

val LocalKeptState = staticCompositionLocalOf<KeptState?> { null }

/** Like `remember`, but the value also survives a change between the phone and wide layouts. [key] is unique on its page. */
@Composable
internal inline fun <reified T : Any> rememberKept(key: String, vararg inputs: Any?, crossinline create: () -> T): T {
    val kept = LocalKeptState.current
    return remember(kept, key, *inputs) { kept?.get(key, inputs.toList(), create) ?: create() }
}

/** The state of [page], above the switch between the layouts that show it. */
@Composable
fun KeptPage(page: Any, content: @Composable () -> Unit) {
    val state = remember(page) { KeptState() }
    DisposableEffect(state) { onDispose { state.close() } }
    CompositionLocalProvider(LocalKeptState provides state, content = content)
}

/** State of its own for something that opens and closes on a page. [opened] is null while it is closed, and each opening starts fresh. */
@Composable
internal fun KeptWhile(key: String, opened: Any?, content: @Composable () -> Unit) {
    if (LocalKeptState.current == null) return KeptPage(opened ?: Unit, content)
    CompositionLocalProvider(LocalKeptState provides rememberKept(key, opened) { KeptState() }, content = content)
}

@Composable
internal fun rememberKeptScope(): CoroutineScope = LocalKeptState.current?.scope ?: rememberCoroutineScope()

@Composable
internal fun rememberKeptList(key: String, vararg inputs: Any?): LazyListState = rememberKept(key, *inputs) { LazyListState() }

@Composable
internal fun rememberKeptScroll(key: String = "scroll"): ScrollState = rememberKept(key) { ScrollState(0) }

/** The text of a field whose owner keeps only a String, together with its cursor. */
internal class KeptField(text: String) {
    private var held by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    private var shown by mutableStateOf(text)
    private var onChange: (String) -> Unit = {}

    val value: TextFieldValue
        get() = if (held.text == shown) held else TextFieldValue(shown, TextRange(held.selection.end.coerceAtMost(shown.length)))

    fun change(next: TextFieldValue) {
        val typed = next.text != value.text
        held = next
        if (typed) onChange(next.text)
    }

    fun follow(text: String, onChange: (String) -> Unit) {
        shown = text
        this.onChange = onChange
    }
}

/** For a text field that a layout change builds anew: a field given only a String would put its cursor back at the start. */
@Composable
internal fun rememberKeptField(field: String, text: String, onTextChange: (String) -> Unit): KeptField {
    val kept = rememberKept("text-$field") { KeptField(text) }
    kept.follow(text, onTextChange)
    return kept
}

internal class FieldFocus {
    var typing = false
}

/**
 * A layout change takes a text field out of the tree, which drops its focus and closes the keyboard; this gives both back.
 * Put it after the field's own focus modifiers.
 */
@Composable
internal fun Modifier.keepFocusAcrossLayouts(field: String): Modifier =
    this then KeepFocusElement(rememberKept("focus-$field") { FieldFocus() })

private data class KeepFocusElement(val field: FieldFocus) : ModifierNodeElement<KeepFocusNode>() {
    override fun create() = KeepFocusNode(field)
    override fun update(node: KeepFocusNode) {
        node.field = field
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "keepFocusAcrossLayouts"
    }
}

private class KeepFocusNode(var field: FieldFocus) : Modifier.Node(), FocusEventModifierNode, FocusRequesterModifierNode {
    private var focused = false

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.isFocused) {
            field.typing = true
        } else if (focused) {
            // A layout change drops the focus and detaches in the same frame, which cancels this; leaving the field by hand does not.
            coroutineScope.launch {
                withFrameNanos { }
                if (!focused) field.typing = false
            }
        }
        focused = focusState.isFocused
    }

    override fun onAttach() {
        focused = false
        if (!field.typing) return
        coroutineScope.launch {
            withFrameNanos { }
            requestFocus()
        }
    }
}
