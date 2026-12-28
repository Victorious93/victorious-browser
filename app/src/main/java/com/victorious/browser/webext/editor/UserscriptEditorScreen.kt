package com.victorious.browser.webext.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.ui.theme.NeonViolet
import com.victorious.browser.ui.theme.StatusDanger
import com.victorious.browser.ui.theme.StatusOk
import com.victorious.browser.ui.theme.StatusWarn

val EditorBackground = Color(0xFF0B0F1A)
private val EditorPanel = Color(0xFF12162A)
private val EditorGutter = Color(0xFF0E1220)
private val GutterText = Color(0xFF5C6480)
private val CodeText = Color(0xFFE7E9EE)
private val CommentColor = Color(0xFF7C86A3)
private val FindHit = Color(0x55FF2BD6)
private val FindCurrent = Color(0x9900E5FF)

private class CodeTransformation(
    val highlight: Boolean,
    val hits: List<FindReplace.Range>,
    val current: Int,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val b = AnnotatedString.Builder(raw)
        if (highlight) {
            for (t in JsHighlighter.tokenize(raw)) {
                val color = when (t.kind) {
                    TokenKind.KEYWORD -> NeonCyan
                    TokenKind.STRING -> NeonMagenta
                    TokenKind.COMMENT -> CommentColor
                    TokenKind.NUMBER -> NeonViolet
                    TokenKind.META -> StatusOk
                }
                b.addStyle(SpanStyle(color = color), t.start, t.end.coerceAtMost(raw.length))
            }
        }
        hits.forEachIndexed { i, h ->
            if (h.end <= raw.length) {
                b.addStyle(SpanStyle(background = if (i == current) FindCurrent else FindHit), h.start, h.end)
            }
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean =
        other is CodeTransformation && other.highlight == highlight && other.hits == hits && other.current == current

    override fun hashCode(): Int = (highlight.hashCode() * 31 + hits.hashCode()) * 31 + current
}

/**
 * Full-screen userscript editor: monospace code with line numbers, auto-indent, find/replace,
 * undo/redo, go to line, light syntax colours, a live metadata checker and a match tester.
 *
 * [onSave] receives the source and returns null on success or an error message.
 */
@Composable
fun UserscriptEditorScreen(
    title: String,
    initialSource: String,
    isNew: Boolean,
    onSave: (String) -> String?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var value by remember { mutableStateOf(TextFieldValue(initialSource, TextRange(0))) }
    var savedText by remember { mutableStateOf(if (isNew) null else initialSource) }
    val history = remember { UndoStack() }
    var historyTick by remember { mutableStateOf(0) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

    var showFind by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var currentHit by remember { mutableStateOf(-1) }

    var showGoto by remember { mutableStateOf(false) }
    var showChecks by remember { mutableStateOf(true) }
    var showTester by remember { mutableStateOf(false) }
    var testUrl by remember { mutableStateOf("") }
    var confirmLeave by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    val dirty = if (savedText == null) true else value.text != savedText

    fun state() = EditState(value.text, value.selection.start, value.selection.end)
    fun apply(s: EditState, record: Boolean = true) {
        if (record) history.record(state(), s)
        value = TextFieldValue(s.text, TextRange(s.selStart.coerceIn(0, s.text.length), s.selEnd.coerceIn(0, s.text.length)))
        historyTick++
    }

    fun requestClose() {
        if (dirty && (savedText != null || value.text != initialSource || isNew)) confirmLeave = true else onClose()
    }

    fun doSave(): Boolean {
        val err = onSave(value.text)
        return if (err == null) {
            savedText = value.text
            message = "Saved"
            true
        } else {
            message = err
            false
        }
    }

    BackHandler { requestClose() }

    val hits = remember(value.text, query, matchCase, showFind) {
        if (showFind) FindReplace.findAll(value.text, query, matchCase) else emptyList()
    }
    val highlight = remember(value.text) { JsHighlighter.shouldHighlight(value.text) }
    val issues = remember(value.text) { MetadataValidator.validate(value.text) }

    fun jumpTo(index: Int) {
        if (index < 0 || index >= hits.size) return
        currentHit = index
        val h = hits[index]
        value = value.copy(selection = TextRange(h.start, h.end))
    }

    Column(modifier.fillMaxSize().background(EditorBackground)) {
        // Header
        Row(
            Modifier.fillMaxWidth().background(EditorPanel).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { requestClose() }) { Text("‹ Back", color = NeonCyan) }
            Text(
                title + if (dirty) " •" else "",
                color = CodeText,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                maxLines = 1,
            )
            TextButton(onClick = { doSave() }) { Text("Save", color = NeonMagenta) }
        }

        // Toolbar
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            @Suppress("UNUSED_EXPRESSION") historyTick
            ToolChip("Undo", enabled = history.canUndo) {
                history.undo(state())?.let { apply(it, record = false) }
            }
            ToolChip("Redo", enabled = history.canRedo) {
                history.redo(state())?.let { apply(it, record = false) }
            }
            ToolChip("Find", active = showFind) { showFind = !showFind }
            ToolChip("Go to line") { showGoto = true }
            ToolChip("Tab ⇥") { apply(EditorOps.tab(state())) }
            ToolChip("Checks" + if (issues.isEmpty()) "" else " (${issues.size})", active = showChecks) { showChecks = !showChecks }
            ToolChip("Test URL", active = showTester) { showTester = !showTester }
        }

        if (showFind) {
            Column(Modifier.fillMaxWidth().background(EditorPanel).padding(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SmallField(query, { query = it; currentHit = -1 }, "Find", Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (query.isEmpty()) "" else if (hits.isEmpty()) "0" else "${(currentHit + 1).coerceAtLeast(1)}/${hits.size}",
                        color = NeonCyan, style = MaterialTheme.typography.labelSmall,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SmallField(replacement, { replacement = it }, "Replace with", Modifier.weight(1f))
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ToolChip("▲ Prev", enabled = hits.isNotEmpty()) {
                        jumpTo(FindReplace.prevIndex(hits, if (currentHit >= 0) hits[currentHit].start else value.selection.min))
                    }
                    ToolChip("▼ Next", enabled = hits.isNotEmpty()) {
                        jumpTo(FindReplace.nextIndex(hits, if (currentHit >= 0) hits[currentHit].end else value.selection.min))
                    }
                    ToolChip("Replace", enabled = hits.isNotEmpty()) {
                        val idx = if (currentHit in hits.indices) currentHit
                        else hits.indexOfFirst { it.start == value.selection.min && it.end == value.selection.max }
                        if (idx >= 0) {
                            val r = FindReplace.replaceOne(value.text, hits[idx], replacement)
                            apply(EditState(r.text, r.caret))
                            currentHit = -1
                        } else {
                            jumpTo(FindReplace.nextIndex(hits, value.selection.min))
                        }
                    }
                    ToolChip("Replace all", enabled = hits.isNotEmpty()) {
                        val r = FindReplace.replaceAll(value.text, query, replacement, matchCase)
                        apply(EditState(r.text, 0))
                        message = "Replaced ${r.count}"
                        currentHit = -1
                    }
                    ToolChip("Aa match case", active = matchCase) { matchCase = !matchCase; currentHit = -1 }
                }
            }
        }

        if (message.isNotBlank()) {
            Text(message, color = NeonCyan, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
        }

        // Editor
        val vScroll = rememberScrollState()
        val hScroll = rememberScrollState()
        val density = LocalDensity.current
        val codeStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = CodeText)
        val measurer = rememberTextMeasurer()
        val lineStarts = remember(value.text) {
            val list = ArrayList<Int>()
            list += 0
            value.text.forEachIndexed { i, c -> if (c == '\n') list += i + 1 }
            list
        }
        val gutterWidth = with(density) { (lineStarts.size.toString().length * 9 + 14).sp.toDp() }

        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(vScroll)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Spacer(
                    Modifier.width(gutterWidth).drawBehind {
                        val lr = layout ?: return@drawBehind
                        drawRect(EditorGutter)
                        val style = codeStyle.copy(color = GutterText)
                        for ((idx, start) in lineStarts.withIndex()) {
                            val off = start.coerceAtMost(lr.layoutInput.text.length)
                            val line = lr.getLineForOffset(off)
                            val top = lr.getLineTop(line)
                            val res = measurer.measure(AnnotatedString((idx + 1).toString()), style)
                            drawText(res, topLeft = androidx.compose.ui.geometry.Offset(
                                size.width - res.size.width - 6.dp.toPx(), top,
                            ))
                        }
                    }.fillMaxHeight(),
                )
                Box(Modifier.weight(1f).horizontalScroll(hScroll).padding(horizontal = 6.dp)) {
                    BasicTextField(
                        value = value,
                        onValueChange = { nv ->
                            val next = EditorOps.intercept(state(), nv.text, nv.selection.start, nv.selection.end)
                            if (next.text != value.text) history.record(state(), next)
                            value = TextFieldValue(next.text, TextRange(next.selStart, next.selEnd))
                            historyTick++
                        },
                        textStyle = codeStyle,
                        cursorBrush = SolidColor(NeonCyan),
                        visualTransformation = remember(highlight, hits, currentHit) {
                            CodeTransformation(highlight, hits, currentHit)
                        },
                        onTextLayout = { layout = it },
                        modifier = Modifier
                            .heightIn(min = 400.dp)
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    e.key == Key.Tab -> { apply(EditorOps.tab(state())); true }
                                    e.isCtrlPressed && e.key == Key.Z && e.isShiftPressed -> {
                                        history.redo(state())?.let { apply(it, record = false) }; true
                                    }
                                    e.isCtrlPressed && e.key == Key.Z -> {
                                        history.undo(state())?.let { apply(it, record = false) }; true
                                    }
                                    e.isCtrlPressed && e.key == Key.Y -> {
                                        history.redo(state())?.let { apply(it, record = false) }; true
                                    }
                                    e.isCtrlPressed && e.key == Key.F -> { showFind = true; true }
                                    else -> false
                                }
                            },
                    )
                }
            }
        }

        if (!highlight) {
            Text("Colour highlighting is off for very large scripts.", color = CommentColor,
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 10.dp))
        }

        if (showChecks) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 170.dp).background(EditorPanel)
                    .verticalScroll(rememberScrollState()).padding(8.dp),
            ) {
                Text("Script header check", color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                if (issues.isEmpty()) {
                    Text("No problems found.", color = StatusOk, style = MaterialTheme.typography.labelSmall)
                }
                issues.forEach { issue ->
                    val color = when (issue.level) {
                        IssueLevel.ERROR -> StatusDanger
                        IssueLevel.WARNING -> StatusWarn
                        IssueLevel.INFO -> CommentColor
                    }
                    val prefix = when (issue.level) {
                        IssueLevel.ERROR -> "Error"
                        IssueLevel.WARNING -> "Warning"
                        IssueLevel.INFO -> "Note"
                    }
                    Text(
                        (if (issue.line > 0) "Line ${issue.line}: " else "") + "$prefix: ${issue.message}",
                        color = color,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = issue.line > 0) {
                            apply(EditorOps.goToLine(state(), issue.line), record = false)
                        }.padding(vertical = 2.dp),
                    )
                }
            }
        }

        if (showTester) {
            Column(Modifier.fillMaxWidth().background(EditorPanel).padding(8.dp)) {
                SmallField(testUrl, { testUrl = it }, "Test a web address, e.g. https://example.com/page", Modifier.fillMaxWidth())
                if (testUrl.isNotBlank()) {
                    val r = remember(value.text, testUrl) { MatchTester.test(value.text, testUrl) }
                    Text(
                        (if (r.wouldRun) "✔ " else "✘ ") + r.summary,
                        color = if (r.wouldRun) StatusOk else NeonMagenta,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    r.matchedRule?.let { Text("Matched rule: $it", color = NeonCyan, style = MaterialTheme.typography.labelSmall) }
                    r.excludedBy?.let { Text("Exclude rule: $it", color = NeonCyan, style = MaterialTheme.typography.labelSmall) }
                    Text("The on/off switch, private tabs and per-site pause are not counted here.",
                        color = CommentColor, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    if (showGoto) {
        var lineText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showGoto = false },
            containerColor = EditorPanel,
            title = { Text("Go to line", color = NeonCyan) },
            text = {
                Column {
                    Text("1 to ${EditorOps.lineCount(value.text)}", color = CommentColor, style = MaterialTheme.typography.labelSmall)
                    SmallField(lineText, { lineText = it.filter(Char::isDigit) }, "Line number", Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    lineText.toIntOrNull()?.let { apply(EditorOps.goToLine(state(), it), record = false) }
                    showGoto = false
                }) { Text("Go", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { showGoto = false }) { Text("Cancel") } },
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            containerColor = EditorPanel,
            title = { Text("Unsaved changes", color = NeonMagenta) },
            text = { Text("Save this script before leaving?", color = CodeText) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    if (doSave()) onClose()
                }) { Text("Save", color = NeonCyan) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false; onClose() }) { Text("Discard", color = NeonMagenta) }
                    TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") }
                }
            },
        )
    }
}

@Composable
private fun ToolChip(label: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (active) Color(0x3300E5FF) else EditorPanel)
            .border(1.dp, if (enabled) NeonCyan.copy(alpha = 0.7f) else GutterText, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(label, color = if (enabled) NeonCyan else GutterText, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun SmallField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        modifier = modifier.padding(vertical = 2.dp),
    )
}
