package dev.rune

import android.os.Build
import android.text.TextUtils
import android.view.KeyEvent
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.SurroundingText

/**
 * [InputConnection] bridging Android soft keyboards (IME) to [RuneView].
 *
 * Implements [InputConnection] directly, without `BaseInputConnection`'s dummy-mode machinery:
 * dummy mode makes Gboard treat the editor as non-composing (letters arrive as direct
 * `commitText` with no composing span, the suggestion strip is inert, and tapped corrections
 * are swallowed). Rune's Rust TextEdit remains the sole source of truth while text queries
 * (getTextBeforeCursor, getTextAfterCursor, getSelectedText, getExtractedText,
 * getSurroundingText) read from the focused paragraph window in UTF-16 offsets that never
 * split a surrogate pair, and edit/recomposition methods forward synchronously on the UI
 * thread in event order.
 */
internal class RuneInputConnection(
    private val view: RuneView,
) : InputConnection {

    private var batchDepth: Int = 0

    override fun beginBatchEdit(): Boolean {
        batchDepth += 1
        return true
    }

    override fun endBatchEdit(): Boolean {
        if (batchDepth > 0) {
            batchDepth -= 1
        }
        return batchDepth > 0
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? {
        if (n < 0) return null
        return view.onImeGetTextBeforeCursor(n) ?: ""
    }

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? {
        if (n < 0) return null
        return view.onImeGetTextAfterCursor(n) ?: ""
    }

    override fun getSelectedText(flags: Int): CharSequence? {
        return view.onImeGetSelectedText()
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
        val text = view.onImeGetWindowText() ?: return null
        val sel = view.onImeGetSelection() ?: return null
        if (sel.size < 2) return null
        return ExtractedText().apply {
            this.text = text
            startOffset = 0
            partialStartOffset = -1
            partialEndOffset = -1
            selectionStart = sel[0]
            selectionEnd = sel[1]
        }
    }

    override fun getSurroundingText(
        beforeLength: Int,
        afterLength: Int,
        flags: Int,
    ): SurroundingText? {
        if (Build.VERSION.SDK_INT < 31) return null
        if (beforeLength < 0 || afterLength < 0) return null
        val before = view.onImeGetTextBeforeCursor(beforeLength) ?: return null
        val selected = view.onImeGetSelectedText() ?: ""
        val after = view.onImeGetTextAfterCursor(afterLength) ?: return null
        val sel = view.onImeGetSelection()
        val offset = if (sel != null && sel.isNotEmpty() && sel[0] >= before.length) {
            sel[0] - before.length
        } else {
            -1
        }
        return SurroundingText(
            before + selected + after,
            before.length,
            before.length + selected.length,
            offset,
        )
    }

    /**
     * Sentence-start heuristic: caps at the start of the field, after a newline, or after a
     * sentence-ending period, so keyboards auto-capitalize like they do in framework editors.
     */
    override fun getCursorCapsMode(reqModes: Int): Int {
        val before = view.onImeGetTextBeforeCursor(4) ?: ""
        val atSentenceStart = before.isEmpty() || before.endsWith("\n") ||
            before.endsWith(". ") || before.endsWith(".")
        val mode = if (atSentenceStart) {
            TextUtils.CAP_MODE_CHARACTERS or TextUtils.CAP_MODE_WORDS or TextUtils.CAP_MODE_SENTENCES
        } else {
            0
        }
        return mode and reqModes
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        view.onImeCommitText(text?.toString() ?: "")
        return true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        view.onImeSetComposingText(text?.toString() ?: "", newCursorPosition)
        return true
    }

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        view.onImeSetComposingRegion(start, end)
        return true
    }

    override fun finishComposingText(): Boolean {
        view.onImeFinishComposingText()
        return true
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        view.onImeSetSelection(start, end)
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        view.onImeDeleteSurroundingText(beforeLength, afterLength)
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        view.onImeDeleteSurroundingTextInCodePoints(beforeLength, afterLength)
        return true
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        return view.onImeKeyEvent(event)
    }

    override fun performEditorAction(editorAction: Int): Boolean {
        return view.onImeEditorAction(editorAction)
    }

    /**
     * The IME commits the corrected text itself right after this call; the correction only asks
     * the editor to flash it. Inserting here would duplicate the text.
     */
    override fun commitCorrection(info: CorrectionInfo?): Boolean {
        return true
    }

    override fun commitCompletion(text: CompletionInfo?): Boolean {
        val s = text?.text?.toString() ?: return false
        view.onImeCommitText(s)
        return true
    }

    override fun clearMetaKeyStates(states: Int): Boolean {
        return true
    }

    override fun performContextMenuAction(id: Int): Boolean {
        return false
    }

    override fun performPrivateCommand(action: String?, data: android.os.Bundle?): Boolean {
        return false
    }

    override fun commitContent(
        inputContentInfo: InputContentInfo,
        flags: Int,
        opts: android.os.Bundle?,
    ): Boolean {
        return false
    }

    /** Rune reports selection changes through `updateSelection`, not cursor-anchor events. */
    override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean {
        return false
    }

    override fun getHandler(): android.os.Handler? {
        return view.handler
    }

    override fun reportFullscreenMode(fullscreen: Boolean): Boolean {
        return false
    }

    override fun closeConnection() {
        batchDepth = 0
    }
}
