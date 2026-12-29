package com.abhishek.phonedrawer.features.texteditor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.abhishek.phonedrawer.core.designsystem.MonoFont
import com.abhishek.phonedrawer.domain.documents.SyntaxHighlighter
import com.abhishek.phonedrawer.domain.documents.TokenKind

/**
 * Platform EditText with a line-number gutter, undo history and highlighting of the visible part.
 * The platform view lays text out incrementally, which keeps typing smooth in long files.
 */
@SuppressLint("AppCompatCustomView", "ViewConstructor")
class CodeEditText(context: Context) : EditText(context) {
    private class ColorSpan(color: Int) : ForegroundColorSpan(color)
    private data class Edit(val start: Int, val before: CharSequence, val after: CharSequence, val time: Long)

    var extension = ""
    var tokenColors: Map<TokenKind, Int> = emptyMap()
        set(value) {
            if (field != value) {
                field = value
                scheduleHighlight()
            }
        }
    var gutterColor = 0
    var onEdited: (canUndo: Boolean, canRedo: Boolean) -> Unit = { _, _ -> }

    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()
    private var replaying = false
    private var loading = false
    private val numbers = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val density = resources.displayMetrics.density
    private val highlight: Runnable? = Runnable { applyHighlight() }

    init {
        typeface = MonoFont.typeface
        gravity = Gravity.TOP or Gravity.START
        background = null
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isVerticalScrollBarEnabled = true
        addTextChangedListener(object : TextWatcher {
            private var before: CharSequence = ""
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                before = if (replaying || loading) "" else s.subSequence(start, start + count).toString()
            }

            override fun onTextChanged(s: CharSequence, start: Int, lengthBefore: Int, count: Int) {
                if (replaying || loading) return
                record(Edit(start, before, s.subSequence(start, start + count).toString(), System.currentTimeMillis()))
            }

            override fun afterTextChanged(s: Editable) {
                updateGutter()
                scheduleHighlight()
                if (!loading) onEdited(undo.isNotEmpty(), redo.isNotEmpty())
            }
        })
    }

    private fun record(edit: Edit) {
        if (edit.before.isEmpty() && edit.after.isEmpty()) return
        redo.clear()
        val last = undo.lastOrNull()
        // Keystrokes that follow each other closely are undone together.
        val joins = last != null && edit.before.isEmpty() && last.before.isEmpty() && edit.start == last.start + last.after.length &&
            edit.time - last.time < 1_200 && !edit.after.contains('\n') && last.after.length < 60
        if (joins) {
            undo.removeLast()
            undo.addLast(last.copy(after = last.after.toString() + edit.after, time = edit.time))
        } else {
            undo.addLast(edit)
            if (undo.size > 500) undo.removeFirst()
        }
    }

    fun load(content: String) {
        loading = true
        setText(content)
        loading = false
        undo.clear()
        redo.clear()
        onEdited(false, false)
    }

    fun undoEdit() = replay(undo, redo) { Triple(it.start, it.after.length, it.before) }
    fun redoEdit() = replay(redo, undo) { Triple(it.start, it.before.length, it.after) }

    private fun replay(from: ArrayDeque<Edit>, to: ArrayDeque<Edit>, change: (Edit) -> Triple<Int, Int, CharSequence>) {
        val edit = from.removeLastOrNull() ?: return
        val (start, length, replacement) = change(edit)
        replaying = true
        text.replace(start, start + length, replacement)
        replaying = false
        to.addLast(edit)
        setSelection((start + replacement.length).coerceAtMost(text.length))
        onEdited(undo.isNotEmpty(), redo.isNotEmpty())
    }

    fun setWrap(wrap: Boolean) = setHorizontallyScrolling(!wrap)

    private val editing = keyListener

    /** Read-only text can still be selected and copied. */
    fun setEditable(editable: Boolean) {
        if ((keyListener != null) == editable) return
        keyListener = if (editable) editing else null
        showSoftInputOnFocus = editable
        isCursorVisible = editable
        if (!editable) setTextIsSelectable(true)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    private fun updateGutter() {
        val digits = maxOf(2, (lineTotal()).toString().length)
        val left = (paint.measureText("0") * 0.85f * digits + 20 * density).toInt()
        if (paddingLeft != left) setPadding(left, (8 * density).toInt(), (12 * density).toInt(), (120 * density).toInt())
    }

    private fun lineTotal() = text.count { it == '\n' } + 1

    override fun setTextSize(size: Float) {
        super.setTextSize(size)
        updateGutter()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (layout != null) {
            numbers.textSize = textSize * 0.85f
            numbers.color = gutterColor
            numbers.typeface = typeface
            val first = layout.getLineForVertical(scrollY)
            val last = layout.getLineForVertical(scrollY + height)
            // Wrapped rows share the number of the line they belong to.
            var number = 1
            val firstOffset = layout.getLineStart(first)
            for (i in 0 until firstOffset) if (text[i] == '\n') number++
            val x = scrollX + paddingLeft - 10 * density
            for (row in first..last) {
                val start = layout.getLineStart(row)
                if (start == 0 || text[start - 1] == '\n') {
                    canvas.drawText(number.toString(), x, (layout.getLineBaseline(row) + totalPaddingTop).toFloat(), numbers)
                }
                val end = layout.getLineEnd(row)
                if (end > start && text[end - 1] == '\n') number++
            }
        }
        super.onDraw(canvas)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) scheduleHighlight(60)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        scheduleHighlight()
    }

    private fun scheduleHighlight(delay: Long = 120) {
        // Null while the superclass constructor sets its first text.
        highlight?.let {
            removeCallbacks(it)
            postDelayed(it, delay)
        }
    }

    private fun applyHighlight() {
        val layout = layout ?: return
        val content = text
        if (tokenColors.isEmpty() || !SyntaxHighlighter.supports(extension)) return
        val firstLine = layout.getLineForVertical((scrollY - height).coerceAtLeast(0))
        val lastLine = layout.getLineForVertical(scrollY + height * 2)
        val start = layout.getLineStart(firstLine)
        val end = layout.getLineEnd(lastLine).coerceAtMost(content.length)
        content.getSpans(0, content.length, ColorSpan::class.java).forEach { content.removeSpan(it) }
        for (token in SyntaxHighlighter.tokens(content.subSequence(start, end).toString(), extension)) {
            val color = tokenColors[token.kind] ?: continue
            content.setSpan(ColorSpan(color), start + token.start, start + token.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Selects the next occurrence after the cursor, wrapping around; false when there is none. */
    fun find(query: String, forward: Boolean, matchCase: Boolean): Boolean {
        if (query.isEmpty()) return false
        val content = text.toString()
        val at = if (forward) {
            content.indexOf(query, selectionEnd, !matchCase).takeIf { it >= 0 } ?: content.indexOf(query, 0, !matchCase)
        } else {
            content.lastIndexOf(query, selectionStart - 1, !matchCase).takeIf { it >= 0 && selectionStart > 0 } ?: content.lastIndexOf(query, content.length, !matchCase)
        }
        if (at < 0) return false
        requestFocus()
        setSelection(at, at + query.length)
        bringPointIntoView(at)
        return true
    }

    fun replaceSelection(query: String, replacement: String, matchCase: Boolean) {
        if (selectionEnd > selectionStart && text.subSequence(selectionStart, selectionEnd).toString().equals(query, !matchCase)) {
            text.replace(selectionStart, selectionEnd, replacement)
        }
        find(query, forward = true, matchCase)
    }

    /** Replaces everything as one undoable step and returns the number of replacements. */
    fun replaceAll(query: String, replacement: String, matchCase: Boolean): Int {
        if (query.isEmpty()) return 0
        val pattern = Regex(Regex.escape(query), if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE))
        val content = text.toString()
        val count = pattern.findAll(content).count()
        if (count > 0) text.replace(0, text.length, content.replace(pattern, Regex.escapeReplacement(replacement)))
        return count
    }
}
