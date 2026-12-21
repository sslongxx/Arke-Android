package com.arke.android.ui.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.arke.android.core.files.EditorTyping
import com.arke.android.core.files.SyntaxKind
import com.arke.android.core.files.TextEdit
import com.arke.android.core.files.TextEditHistory
import com.arke.android.core.files.parseSyntaxSpans
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.ui.theme.ArkeColors
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** 编辑器配色：正文与行号取主题色，语法色与「文本 / Markdown」预览页一致，随深浅色切换。 */
internal data class EditorPalette(
    val background: Color,
    val gutter: Color,
    val divider: Color,
    val text: Color,
    val gutterText: Color,
    val selection: Color,
    val comment: Color,
    val string: Color,
    val number: Color,
    val keyword: Color,
)

internal fun editorPalette(c: ArkeColors): EditorPalette = EditorPalette(
    background = c.paper,
    gutter = c.ground,
    divider = c.line,
    text = c.ink,
    gutterText = c.subtle,
    selection = c.signal.copy(alpha = 0.28f),
    comment = Color(if (c.dark) 0xFFA8A29E else 0xFF78716C),
    string = Color(if (c.dark) 0xFF86EFAC else 0xFF15803D),
    number = Color(if (c.dark) 0xFFFDBA74 else 0xFFB45309),
    keyword = Color(if (c.dark) 0xFFFB923C else 0xFFC2410C),
)

/** 超过这个字符数就不上语法高亮（仍然可以编辑），避免超长文本在高亮上卡顿。 */
private const val MAX_HIGHLIGHT_CHARS = 120_000

/** 停止输入多久后重新高亮。 */
private const val HIGHLIGHT_DELAY_MS = 160L

/** 编辑界面持有视图的桥：保存、撤销重做、查找替换都经这里转给原生控件。 */
internal class EditorController {
    internal var view: CodeEditorView? = null

    fun currentText(): String = view?.currentText().orEmpty()

    fun undo(): Boolean = view?.undo() ?: false

    fun redo(): Boolean = view?.redo() ?: false

    /** 选中一段文本并滚动到可见位置（不改焦点，避免查找时把输入法焦点抢走）。 */
    fun selectRange(start: Int, end: Int) {
        view?.selectRange(start, end)
    }

    fun replaceRange(start: Int, end: Int, replacement: String): Boolean =
        view?.replaceRange(start, end, replacement) ?: false

    fun replaceWholeText(newText: String): Boolean =
        view?.replaceWholeText(newText) ?: false
}

/**
 * 代码 / 文本编辑控件：系统 EditText 负责输入法、选区、滚动与长按菜单，
 * 这里只补两件系统控件没有的事——左侧行号与语法高亮（分词来自 `arke-formats::highlight`）。
 * 关闭自动换行（与 MT 的「不换行」一致），行号与逻辑行一一对应。
 */
internal class CodeEditorView(
    context: Context,
    fileName: String,
    text: String,
    readOnly: Boolean,
    initialPalette: EditorPalette,
    initialWrapLines: Boolean,
) : FrameLayout(context) {

    var onEdited: (() -> Unit)? = null
    var onCursor: ((line: Int, column: Int) -> Unit)? = null
    var onHistoryChanged: ((canUndo: Boolean, canRedo: Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val gutterPad = 10f * density
    private val gutterTextSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)

    private val gutterBg = Paint()
    private val gutterDivider = Paint()
    private val gutterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.MONOSPACE
        textSize = gutterTextSize
    }

    private val gutter = LineNumberGutter(context)
    private val editor = Field(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val highlighter = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "arke-editor-highlight").apply { isDaemon = true }
    }
    private val generation = AtomicInteger(0)
    private val appliedSpans = ArrayList<ForegroundColorSpan>()

    private var palette: EditorPalette = initialPalette
    private val sourceName: String = fileName
    private val readOnlyMode: Boolean = readOnly
    private var wrapLines: Boolean = initialWrapLines
    private var lineStartsCache: IntArray? = null
    private var pendingHighlight: Runnable? = null
    private var focusRequest: Runnable? = null
    private var suppressEdits = false
    private val history = TextEditHistory()
    private var applyingEdit = false
    private var pendingRemoved = ""
    private var gutterDigits = 0
    private var lastRaw: IntArray = IntArray(0)
    private var lastRawLength = 0

    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            pendingRemoved = if (suppressEdits || applyingEdit || s == null) {
                ""
            } else {
                s.subSequence(start, start + count).toString()
            }
        }

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            lineStartsCache = null
            if (suppressEdits) return
            if (!applyingEdit) {
                val inserted = s?.subSequence(start, start + count)?.toString().orEmpty()
                history.record(TextEdit(start, pendingRemoved, inserted))
                pendingRemoved = ""
                notifyHistory()
            }
            onEdited?.invoke()
            gutter.invalidate()
            scheduleHighlight(immediate = false)
        }

        override fun afterTextChanged(s: Editable?) {
            gutter.invalidate()
            editor.post {
                refreshGutterWidth()
                gutter.invalidate()
                reportCursor()
            }
        }
    }

    init {
        setBackgroundColor(initialPalette.background.toArgb())
        gutterBg.color = initialPalette.gutter.toArgb()
        gutterDivider.color = initialPalette.divider.toArgb()
        gutterPaint.color = initialPalette.gutterText.toArgb()

        addView(gutter, LayoutParams((12f * density * 2 + gutterPad * 2).toInt(), LayoutParams.MATCH_PARENT))
        addView(editor, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).also { it.leftMargin = 0 })

        editor.apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setHorizontallyScrolling(!initialWrapLines)
            typeface = Typeface.MONOSPACE
            includeFontPadding = false
            setLineSpacing(0f, 1.18f)
            gravity = Gravity.TOP or Gravity.START
            setPadding((10f * density).toInt(), (12f * density).toInt(), (16f * density).toInt(), (12f * density).toInt())
            setTextColor(initialPalette.text.toArgb())
            highlightColor = initialPalette.selection.toArgb()
            addTextChangedListener(watcher)
            setOnScrollChangeListener { _, _, _, _, _ -> gutter.invalidate() }
        }

        load(text)
    }

    fun currentText(): String = editor.text?.toString().orEmpty()

    fun undo(): Boolean {
        if (readOnlyMode) return false
        val inverse = history.undo() ?: return false
        applyProgrammatic(inverse)
        notifyHistory()
        return true
    }

    fun redo(): Boolean {
        if (readOnlyMode) return false
        val edit = history.redo() ?: return false
        applyProgrammatic(edit)
        notifyHistory()
        return true
    }

    fun selectRange(start: Int, end: Int) {
        val length = editor.text?.length ?: return
        val s = start.coerceIn(0, length)
        val e = end.coerceIn(s, length)
        editor.setSelection(s, e)
        editor.bringPointIntoView(e)
    }

    fun replaceRange(start: Int, end: Int, replacement: String): Boolean {
        if (readOnlyMode) return false
        val text = editor.text ?: return false
        if (start < 0 || end < start || end > text.length) return false
        val removed = text.subSequence(start, end).toString()
        applyProgrammatic(TextEdit(start, removed, replacement))
        history.record(TextEdit(start, removed, replacement))
        notifyHistory()
        return true
    }

    fun replaceWholeText(newText: String): Boolean {
        if (readOnlyMode) return false
        val before = currentText()
        if (before == newText) return false
        applyProgrammatic(TextEdit(0, before, newText))
        history.record(TextEdit(0, before, newText))
        notifyHistory()
        return true
    }

    /** 编辑器的自动换行开关；关闭时与原来一样横向滚动，行号按逻辑行显示。 */
    fun setWrapLines(next: Boolean) {
        if (next == wrapLines) return
        wrapLines = next
        editor.setHorizontallyScrolling(!next)
        editor.requestLayout()
        refreshGutterWidth()
        gutter.invalidate()
    }

    private fun applyProgrammatic(edit: TextEdit) {
        val text = editor.text ?: return
        val start = edit.start.coerceIn(0, text.length)
        val end = (start + edit.removed.length).coerceAtMost(text.length)
        applyingEdit = true
        try {
            text.replace(start, end, edit.inserted)
            val caret = (start + edit.inserted.length).coerceIn(0, editor.text?.length ?: 0)
            editor.setSelection(caret)
        } finally {
            applyingEdit = false
        }
        applyRaw(IntArray(0), 0)
        refreshGutterWidth()
        gutter.invalidate()
        reportCursor()
        scheduleHighlight(immediate = true)
    }

    private fun notifyHistory() {
        onHistoryChanged?.invoke(history.canUndo, history.canRedo)
    }

    /** 主题切换 / 深浅色变化时刷新配色，已经算好的高亮分词直接换色重套。 */
    fun setPalette(next: EditorPalette) {
        if (next == palette) return
        palette = next
        setBackgroundColor(next.background.toArgb())
        gutterBg.color = next.gutter.toArgb()
        gutterDivider.color = next.divider.toArgb()
        gutterPaint.color = next.gutterText.toArgb()
        editor.setTextColor(next.text.toArgb())
        editor.highlightColor = next.selection.toArgb()
        if (lastRawLength > 0 || lastRaw.isNotEmpty()) applyRaw(lastRaw, lastRawLength)
        gutter.invalidate()
    }

    private fun lineStarts(): IntArray {
        lineStartsCache?.let { return it }
        val text = editor.text ?: return intArrayOf(0)
        val starts = ArrayList<Int>(16)
        starts += 0
        for (i in 0 until text.length) {
            if (text[i] == '\n') starts += i + 1
        }
        return starts.toIntArray().also { lineStartsCache = it }
    }

    private fun lineIndexAt(offset: Int): Int {
        val starts = lineStarts()
        var lo = 0
        var hi = starts.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= offset) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun applyUserEdit(edit: EditorTyping.TypingEdit) {
        val editable = editor.text ?: return
        val start = edit.start.coerceIn(0, editable.length)
        val end = edit.end.coerceIn(start, editable.length)
        editable.replace(start, end, edit.text)
        val length = editor.text?.length ?: 0
        val selStart = edit.selectionStart.coerceIn(0, length)
        val selEnd = edit.selectionEnd.coerceIn(0, length)
        editor.setSelection(selStart, selEnd)
        editor.bringPointIntoView(selEnd)
    }

    private fun insertNewline() {
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        val lo = minOf(start, end)
        val hi = maxOf(start, end)
        applyUserEdit(EditorTyping.newline(editor.text ?: return, lo, hi))
    }

    private fun insertIndent() {
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        val lo = minOf(start, end)
        val hi = maxOf(start, end)
        applyUserEdit(EditorTyping.indent(editor.text ?: return, lo, hi))
    }

    private fun handleCharInput(ch: Char): Boolean {
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        if (start < 0 || end < 0) return false
        val lo = minOf(start, end)
        val hi = maxOf(start, end)
        return when (val action = EditorTyping.onChar(editor.text ?: return false, lo, hi, ch)) {
            is EditorTyping.TypingAction.Replace -> {
                applyUserEdit(action.edit)
                true
            }

            EditorTyping.TypingAction.MoveOver -> {
                val length = editor.text?.length ?: 0
                val next = (lo + 1).coerceIn(0, length)
                editor.setSelection(next)
                true
            }

            EditorTyping.TypingAction.Ignore -> false
        }
    }

    private fun handleCommitText(text: CharSequence): Boolean {
        if (readOnlyMode) return false
        val value = text.toString()
        if (value == "\n" || value == "\r\n" || value == "\r") {
            insertNewline()
            return true
        }
        if (value.length == 1) return handleCharInput(value[0])
        return false
    }

    fun recycle() {
        generation.incrementAndGet()
        pendingHighlight?.let { mainHandler.removeCallbacks(it) }
        focusRequest?.let { mainHandler.removeCallbacks(it) }
        focusRequest = null
        mainHandler.removeCallbacksAndMessages(null)
        highlighter.shutdownNow()
        onEdited = null
        onCursor = null
        onHistoryChanged = null
    }

    private fun load(initial: String) {
        suppressEdits = true
        editor.setText(initial, TextView.BufferType.EDITABLE)
        suppressEdits = false
        pendingRemoved = ""
        notifyHistory()
        if (readOnlyMode) {
            editor.setTextIsSelectable(true)
            editor.keyListener = null
            editor.isCursorVisible = false
        }
        refreshGutterWidth()
        gutter.invalidate()
        scheduleHighlight(immediate = true)
        reportCursor()
        if (!readOnlyMode) {
            val runnable = Runnable {
                if (!editor.isAttachedToWindow) return@Runnable
                editor.requestFocus()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
            }
            focusRequest = runnable
            mainHandler.postDelayed(runnable, 120L)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // 首次布局后拿到真实行数，把行号栏宽度调对
        refreshGutterWidth()
        gutter.invalidate()
    }

    private fun scheduleHighlight(immediate: Boolean) {
        val token = generation.incrementAndGet()
        pendingHighlight?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { runHighlight(token) }
        pendingHighlight = runnable
        if (immediate) mainHandler.post(runnable) else mainHandler.postDelayed(runnable, HIGHLIGHT_DELAY_MS)
    }

    private fun runHighlight(token: Int) {
        val snapshot = editor.text?.toString() ?: return
        if (snapshot.length > MAX_HIGHLIGHT_CHARS) {
            applyRaw(IntArray(0), snapshot.length)
            return
        }
        val name = sourceName
        highlighter.execute {
            val raw = runCatching { ArkeNative.highlightTokens(name, snapshot) }.getOrDefault(IntArray(0))
            mainHandler.post {
                if (token != generation.get()) return@post
                applyRaw(raw, snapshot.length)
            }
        }
    }

    private fun applyRaw(raw: IntArray, length: Int) {
        lastRaw = raw
        lastRawLength = length
        val content = editor.text as? Spannable ?: return
        for (span in appliedSpans) content.removeSpan(span)
        appliedSpans.clear()
        val spans = parseSyntaxSpans(raw, length)
        if (spans.isNotEmpty()) {
            val p = palette
            for (span in spans) {
                val color = when (span.kind) {
                    SyntaxKind.COMMENT -> p.comment
                    SyntaxKind.STRING -> p.string
                    SyntaxKind.NUMBER -> p.number
                    SyntaxKind.KEYWORD -> p.keyword
                }
                val style = ForegroundColorSpan(color.toArgb())
                content.setSpan(style, span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                appliedSpans += style
            }
        }
        gutter.invalidate()
    }

    private fun refreshGutterWidth() {
        val lines = if (wrapLines) {
            lineStarts().size.coerceAtLeast(1)
        } else {
            (editor.layout?.lineCount ?: 1).coerceAtLeast(1)
        }
        val digits = lines.toString().length.coerceAtLeast(2)
        if (digits == gutterDigits) return
        gutterDigits = digits
        val width = (gutterPaint.measureText("0") * digits + gutterPad * 2).toInt().coerceAtLeast((28f * density).toInt())
        val gutterParams = gutter.layoutParams as LayoutParams
        if (gutterParams.width != width) {
            gutterParams.width = width
            gutter.layoutParams = gutterParams
        }
        val editorParams = editor.layoutParams as LayoutParams
        if (editorParams.leftMargin != width) {
            editorParams.leftMargin = width
            editor.layoutParams = editorParams
        }
    }

    private fun reportCursor() {
        val length = editor.text?.length ?: return
        val pos = editor.selectionEnd.coerceIn(0, length)
        val starts = lineStarts()
        val line = lineIndexAt(pos)
        val column = pos - starts[line] + 1
        onCursor?.invoke(line + 1, column.coerceAtLeast(1))
    }

    private inner class Field(context: Context) : EditText(context) {
        override fun onSelectionChanged(selStart: Int, selEnd: Int) {
            super.onSelectionChanged(selStart, selEnd)
            reportCursor()
        }

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            val base = super.onCreateInputConnection(outAttrs) ?: return null
            return object : InputConnectionWrapper(base, true) {
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    if (text != null && handleCommitText(text)) return true
                    return super.commitText(text, newCursorPosition)
                }
            }
        }

        override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
            if (!readOnlyMode && event != null && event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_TAB -> {
                        insertIndent()
                        return true
                    }

                    KeyEvent.KEYCODE_ENTER -> {
                        insertNewline()
                        return true
                    }
                }
            }
            return super.onKeyDown(keyCode, event)
        }
    }

    private inner class LineNumberGutter(context: Context) : View(context) {
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, gutterBg)
            canvas.drawRect(w - 1f, 0f, w, h, gutterDivider)
            val layout = editor.layout ?: return
            val maxLine = layout.lineCount - 1
            if (maxLine < 0) return
            val contentTop = (editor.scrollY - editor.paddingTop).coerceAtLeast(0)
            val first = layout.getLineForVertical(contentTop)
            val last = layout.getLineForVertical(contentTop + height.toInt())
            val start = first.coerceIn(0, maxLine)
            val end = last.coerceIn(start, maxLine)
            val top = editor.paddingTop - editor.scrollY
            val x = w - gutterPad
            val text = editor.text
            for (i in start..end) {
                val lineStart = layout.getLineStart(i)
                val label = if (wrapLines) {
                    // 自动换行时，一个逻辑行会分成多个视觉行，只在第一行显示行号。
                    if (lineStart != 0 && text?.getOrNull(lineStart - 1) != '\n') continue
                    lineIndexAt(lineStart) + 1
                } else {
                    i + 1
                }
                val baseline = top + layout.getLineBaseline(i)
                if (baseline < -gutterTextSize || baseline > height + gutterTextSize) continue
                canvas.drawText(label.toString(), x, baseline.toFloat(), gutterPaint)
            }
        }
    }
}

/**
 * Compose 侧包装：只有首次组合时把初始文本交给原生视图，之后文本改动都留在 EditText 里，
 * 保存时经 [EditorController] 取当前文本；配色变化走 `update` 同步。
 */
@Composable
internal fun CodeEditor(
    fileName: String,
    text: String,
    readOnly: Boolean,
    wrapLines: Boolean,
    palette: EditorPalette,
    controller: EditorController,
    onEdited: () -> Unit,
    onCursor: (line: Int, column: Int) -> Unit,
    onHistoryChanged: (canUndo: Boolean, canRedo: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestEdited = rememberUpdatedState(onEdited)
    val latestCursor = rememberUpdatedState(onCursor)
    val latestHistory = rememberUpdatedState(onHistoryChanged)
    AndroidView(
        modifier = modifier,
        factory = { context ->
            CodeEditorView(context, fileName, text, readOnly, palette, wrapLines).also { view ->
                view.onEdited = { latestEdited.value() }
                view.onCursor = { line, column -> latestCursor.value(line, column) }
                view.onHistoryChanged = { canUndo, canRedo -> latestHistory.value(canUndo, canRedo) }
                controller.view = view
            }
        },
        update = { view ->
            view.setPalette(palette)
            view.setWrapLines(wrapLines)
        },
        onRelease = { view ->
            if (controller.view === view) controller.view = null
            view.recycle()
        },
    )
}
