package com.yogi.keyboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

/** Yogi Keyboard: English, Nepali typed with English letters, Devanagari keys, handwriting and voice. */
class YogiIME : InputMethodService() {
    private var kv: KeyboardView? = null
    private val h = Handler(Looper.getMainLooper())
    /** 0 English, 1 Nepali typed with English letters, 2 Devanagari keys */
    private var mode = 0
    /** 0 letters, 1 symbols, 2 more symbols, 3 number pad, 4 emoji, 5 handwriting */
    private var page = 0
    /** 0 off, 1 next letter, 2 locked */
    private var shift = 0
    private var shiftAt = 0L
    private var nePage2 = false
    private var forceEn = false
    private val roman = StringBuilder()
    /** a password box: never suggest or learn */
    private var secret = false
    private var sugg: List<String> = emptyList()
    private var lastSpace = 0L

    // handwriting
    private val hand by lazy { Hand({ onHand(it) }, { refresh() }) }
    private var handUsed = false
    private var hwPending = false
    private var hwCands: List<String> = emptyList()
    private val recog = Runnable { hand.recognize(); kv?.clearInk() }

    // voice
    private var sr: SpeechRecognizer? = null
    private var listening = false

    override fun onCreateInputView(): View {
        Store.init(this)
        val v = KeyboardView(this)
        kv = v
        return v
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        Store.init(this)
        roman.clear()
        hwPending = false; hwCands = emptyList()
        val t = info?.inputType ?: 0
        val cls = t and InputType.TYPE_MASK_CLASS
        val keepHand = page == 5
        page = if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) 3
            else if (keepHand) 5 else 0
        val vr = t and InputType.TYPE_MASK_VARIATION
        forceEn = cls == InputType.TYPE_CLASS_TEXT && (vr == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            vr == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || vr == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            vr == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || vr == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            vr == InputType.TYPE_TEXT_VARIATION_URI)
        mode = Store.int("mode", 0).coerceIn(0, 2)
        secret = cls == InputType.TYPE_CLASS_TEXT && (vr == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            vr == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || vr == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        shift = 0
        nePage2 = false
        if (page == 5) hand.use(handLang())
        autoShift()
        refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        h.removeCallbacks(recog)
        if (handUsed) hand.clear()
        kv?.clearInk()
        try { sr?.cancel() } catch (_: Exception) {}
        listening = false
        Words.save()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        roman.clear()
        hwPending = false
    }

    override fun onDestroy() {
        try { sr?.destroy() } catch (_: Exception) {}
        sr = null
        super.onDestroy()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // the cursor was moved away from the word being typed: finish that word
        if (roman.isNotEmpty() && (candidatesStart == -1 || newSelEnd != candidatesEnd)) {
            roman.clear()
            currentInputConnection?.finishComposingText()
            refresh()
        }
    }

    private fun eff(): Int = if (forceEn) 0 else mode
    private fun handLang(): String = if (eff() == 0) "en-US" else "ne"

    private fun suggestOn() = page == 0 && eff() == 0 && !secret && Store.bool("suggest", true)
    /** the English word just before the cursor */
    private fun word(): String = try {
        (currentInputConnection?.getTextBeforeCursor(26, 0)?.toString() ?: "").takeLastWhile { it.isLetter() }
    } catch (_: Exception) { "" }
    private fun learn() { if (suggestOn()) Words.learn(word()) }

    /** sliding on the space bar moves the cursor */
    fun cursor(dir: Int) {
        flush()
        sendDownUpKeyEvents(if (dir < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    /** the paste button */
    fun paste() {
        val ic = currentInputConnection ?: return
        val t = try {
            (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (_: Exception) { null }
        if (t.isNullOrEmpty()) { toast("Nothing copied yet"); return }
        flush()
        ic.commitText(t, 1)
        refresh()
    }

    private fun enterLabel(): String {
        val o = currentInputEditorInfo?.imeOptions ?: 0
        if (o and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return "⏎"
        return when (o and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "🔍"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> "→"
            EditorInfo.IME_ACTION_DONE -> "✓"
            else -> "⏎"
        }
    }

    fun refresh() {
        val v = kv ?: return
        val e = enterLabel()
        val space = when (eff()) { 0 -> "English"; 1 -> "नेपाली · abc"; else -> "नेपाली" }
        val rows = when (page) {
            1 -> Layouts.sym1(space, e)
            2 -> Layouts.sym2(space, e)
            3 -> Layouts.num(e)
            4 -> Layouts.emoji()
            5 -> Layouts.hand(if (eff() == 0) "English" else "नेपाली", eff() != 0, e)
            else -> if (eff() == 2) Layouts.nepali(nePage2, space, e)
                else Layouts.latin(shift > 0, if (shift == 2) "⇪" else "⇧", Store.bool("numrow", true), eff() == 1, space, e)
        }
        val units = when (page) { 3 -> 4f; 4 -> 8f; else -> 10f }
        v.strip = when {
            page == 5 -> hwCands
            roman.isNotEmpty() -> listOf(Translit.to(roman), roman.toString())
            suggestOn() -> { sugg = Words.suggest(word(), 3); sugg }
            else -> emptyList()
        }
        v.hint = when {
            listening -> "🎤 Listening… speak now"
            page == 0 && eff() == 1 -> "namaste → नमस्ते"
            else -> ""
        }
        v.inkMsg = if (page != 5) "" else when (hand.state) {
            0 -> "Checking…"
            1 -> "Tap here to download handwriting\n(about 20 MB, one time, needs internet)"
            2 -> "Downloading handwriting…"
            4 -> "Handwriting is not available on this phone"
            else -> ""
        }
        v.micOn = listening
        v.shiftOn = shift > 0 && page == 0 && eff() != 2
        v.set(rows, units, page != 3, page == 5)
    }

    fun picker() {
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() } catch (_: Exception) {}
    }

    /** a word tapped in the strip */
    fun pick(i: Int) {
        val ic = currentInputConnection ?: return
        if (page == 5) {
            val w = hwCands.getOrNull(i) ?: return
            if (hwPending) ic.setComposingText(w, 1)
            return
        }
        if (roman.isEmpty() && suggestOn()) {
            // finish the English word with the suggestion
            val w = sugg.getOrNull(i) ?: return
            val pre = word()
            if (pre.isNotEmpty()) ic.deleteSurroundingText(pre.length, 0)
            ic.commitText("$w ", 1)
            Words.learn(w)
            autoShift()
            refresh()
            return
        }
        if (roman.isEmpty()) return
        // 0 = the Nepali word, 1 = keep the English letters
        if (i == 0) ic.finishComposingText() else ic.commitText(roman.toString(), 1)
        roman.clear()
        refresh()
    }

    private fun flush() {
        if (roman.isNotEmpty() || hwPending) {
            currentInputConnection?.finishComposingText()
            roman.clear()
            hwPending = false
            hwCands = emptyList()
        }
    }

    private fun autoShift() {
        if (shift == 2 || page != 0 || eff() != 0 || !Store.bool("autocap", true)) return
        val ei = currentInputEditorInfo ?: return
        val caps = try { currentInputConnection?.getCursorCapsMode(ei.inputType) ?: 0 } catch (_: Exception) { 0 }
        shift = if (caps != 0) 1 else 0
    }

    // ----------------------------------------------------------------- handwriting

    /** the ✍ button: open or close the writing pad */
    fun pen() {
        flush()
        h.removeCallbacks(recog)
        if (page == 5) page = 0 else { page = 5; handUsed = true; hand.use(handLang()) }
        refresh()
    }

    /** a finger touched the writing pad; false = not ready to draw */
    fun inkDown(x: Float, y: Float): Boolean {
        h.removeCallbacks(recog)
        return when (hand.state) {
            3 -> { hand.down(x, y, System.currentTimeMillis()); true }
            1 -> { hand.download(); false }
            else -> false
        }
    }
    fun inkMove(x: Float, y: Float) { hand.move(x, y, System.currentTimeMillis()) }
    fun inkUp() { hand.up(); h.postDelayed(recog, 700) }

    private fun onHand(cands: List<String>) {
        val ic = currentInputConnection ?: return
        if (cands.isEmpty() || page != 5) return
        if (hwPending) { ic.finishComposingText(); ic.commitText(" ", 1) }
        ic.setComposingText(cands[0], 1)
        hwPending = true
        hwCands = cands
        refresh()
    }

    // ----------------------------------------------------------------- voice

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onError(error: Int) {
            listening = false
            currentInputConnection?.finishComposingText()
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> toast("I didn't hear anything")
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> toast("Voice typing needs internet for this language")
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> toast("Allow the microphone in Yogi Keyboard")
                12, 13 -> toast("This language is not available for voice on this phone")
            }
            refresh()
        }
        override fun onResults(results: Bundle?) {
            listening = false
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            val ic = currentInputConnection
            if (!t.isNullOrEmpty()) ic?.commitText("$t ", 1) else ic?.finishComposingText()
            refresh()
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!t.isNullOrEmpty()) currentInputConnection?.setComposingText(t, 1)
        }
    }

    /** the 🎤 button: speak and it types; tap again to stop */
    fun voice() {
        if (listening) { try { sr?.stopListening() } catch (_: Exception) {}; return }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mic", true)) } catch (_: Exception) {}
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { toast("Voice typing needs a speech service (the Google app) on this phone"); return }
        flush()
        try {
            val r = sr ?: SpeechRecognizer.createSpeechRecognizer(this).also { sr = it; it.setRecognitionListener(listener) }
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (eff() == 0) "en-US" else "ne-NP")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName))
            listening = true
        } catch (_: Exception) { toast("Voice typing could not start") }
        refresh()
    }

    // ----------------------------------------------------------------- keys

    fun onKey(k: Key, long: Boolean) {
        val ic = currentInputConnection ?: return
        val code = if (long && k.altCode != 0) k.altCode else k.code
        when (code) {
            K_SHIFT -> if (eff() == 2 && page == 0) nePage2 = !nePage2 else {
                val now = System.currentTimeMillis()
                shift = when { shift == 0 -> 1; shift == 1 && now - shiftAt < 450 -> 2; else -> 0 }
                shiftAt = now
            }
            K_DEL -> {
                if (hwPending) { ic.commitText("", 1); hwPending = false; hwCands = emptyList() }
                else if (roman.isNotEmpty()) {
                    roman.deleteCharAt(roman.length - 1)
                    if (roman.isEmpty()) ic.commitText("", 1) else ic.setComposingText(Translit.to(roman), 1)
                } else {
                    val sel = try { ic.getSelectedText(0) } catch (_: Exception) { null }
                    if (!sel.isNullOrEmpty()) ic.commitText("", 1) else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                    autoShift()
                }
            }
            K_SYM -> { flush(); page = 1 }
            K_SYM2 -> { flush(); page = 2 }
            K_ABC -> { flush(); page = 0 }
            K_EMOJI -> { flush(); page = 4 }
            K_LANG -> {
                flush()
                if (!forceEn) { mode = (mode + 1) % 3; Store.setInt("mode", mode) }
                if (page == 5) { h.removeCallbacks(recog); kv?.clearInk(); hand.use(handLang()) } else page = 0
                shift = 0; nePage2 = false
                autoShift()
            }
            K_SPACE -> {
                flush()
                learn()
                val now = System.currentTimeMillis()
                val before = try { ic.getTextBeforeCursor(2, 0)?.toString() ?: "" } catch (_: Exception) { "" }
                // two quick spaces after a word make a full stop
                if ((page == 0 || page == 5) && Store.bool("dblspace", true) && now - lastSpace < 600 && before.length == 2 &&
                    before[1] == ' ' && !before[0].isWhitespace() && before[0] !in ".,!?;:।") {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(if (eff() == 0) ". " else "। ", 1)
                    lastSpace = 0
                } else { ic.commitText(" ", 1); lastSpace = now }
                autoShift()
            }
            K_ENTER -> {
                flush()
                learn()
                val o = currentInputEditorInfo?.imeOptions ?: 0
                val act = o and EditorInfo.IME_MASK_ACTION
                if (o and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 && (act == EditorInfo.IME_ACTION_GO || act == EditorInfo.IME_ACTION_SEARCH ||
                        act == EditorInfo.IME_ACTION_SEND || act == EditorInfo.IME_ACTION_NEXT || act == EditorInfo.IME_ACTION_DONE))
                    ic.performEditorAction(act)
                else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                autoShift()
            }
            else -> type(if (long && k.alt.isNotEmpty()) k.alt else k.out)
        }
        refresh()
    }

    private fun type(s: String) {
        val ic = currentInputConnection ?: return
        val letter = s.length == 1 && s[0] in 'a'..'z'
        if (letter && page == 0 && eff() == 1) {
            // Nepali with English letters: keep the word open and show it in Devanagari as it grows
            roman.append(if (shift > 0) s.uppercase() else s)
            ic.setComposingText(Translit.to(roman), 1)
            if (shift == 1) shift = 0
            return
        }
        flush()
        if (!letter) learn()
        ic.commitText(if (letter && page == 0 && shift > 0) s.uppercase() else s, 1)
        if (shift == 1) shift = 0
        if (!letter) autoShift()
    }
}

/** Draws the keys, the top strip (🎤 ✍ and words) and the writing pad, and turns touches into key presses. */
class KeyboardView(private val ime: YogiIME) : View(ime) {
    private class Cell(val key: Key, val r: RectF)

    private var rows: List<List<Key>> = emptyList()
    private var units = 10f
    private var stripOn = false
    private var inkOn = false
    var strip: List<String> = emptyList()
    var hint = ""
    var inkMsg = ""
    var micOn = false
    var shiftOn = false
    private val cells = ArrayList<Cell>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rr = RectF()
    private val hd = Handler(Looper.getMainLooper())
    private var cur: Cell? = null
    private var pid = -1
    private var consumed = false
    /** where the finger went down: 0 keys, 1 strip, 2 writing pad */
    private var zone = 0
    private var drawing = false
    private val paths = ArrayList<Path>()
    private var downX = 0f
    private var swiped = 0
    private var path: Path? = null
    private val d = resources.displayMetrics.density

    // theme: 0 dark, 1 light, 2 high contrast
    private var bg = 0
    private var keyC = 0
    private var specC = 0
    private var txt = 0
    private var sub = 0
    private val accent = 0xFFFF9F1C.toInt()

    private fun theme() {
        when (Store.int("theme", 0)) {
            1 -> { bg = 0xFFE4E7EB.toInt(); keyC = 0xFFFFFFFF.toInt(); specC = 0xFFC3C8D0.toInt(); txt = 0xFF111111.toInt(); sub = 0xFF6B7280.toInt() }
            2 -> { bg = 0xFF000000.toInt(); keyC = 0xFF1A1A1A.toInt(); specC = 0xFF333333.toInt(); txt = 0xFFFFEB3B.toInt(); sub = 0xFFFFFFFF.toInt() }
            else -> { bg = 0xFF17171B.toInt(); keyC = 0xFF2E2E36.toInt(); specC = 0xFF45454F.toInt(); txt = 0xFFFFFFFF.toInt(); sub = 0xFFA0A0AA.toInt() }
        }
    }

    private fun land() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private fun keyH(): Int = ((if (land()) 40 else listOf(44, 52, 60)[Store.int("kh", 1).coerceIn(0, 2)]) * d).toInt()
    private fun stripH(): Int = if (stripOn) (40 * d).toInt() else 0
    private fun inkH(): Int = if (!inkOn) 0 else if (land()) (keyH() * 2.4f).toInt() else keyH() * 4
    /** each of the strip's three buttons (voice, pen, paste) is this wide */
    private fun btnW() = 44 * d
    private fun wordsX() = btnW() * 3

    fun set(rows: List<List<Key>>, units: Float, stripOn: Boolean, inkOn: Boolean) {
        val relayout = rows.size != this.rows.size || stripOn != this.stripOn || inkOn != this.inkOn
        this.rows = rows; this.units = units; this.stripOn = stripOn; this.inkOn = inkOn
        theme()
        if (relayout) requestLayout()
        build()
        invalidate()
    }

    fun clearInk() { paths.clear(); path = null; invalidate() }

    override fun onMeasure(w: Int, hSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), stripH() + inkH() + rows.size * keyH() + (8 * d).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { build() }

    private fun build() {
        cells.clear()
        if (width == 0) return
        val unit = width / units
        val kh = keyH().toFloat()
        var y = stripH() + inkH() + 3 * d
        for (row in rows) {
            var sum = 0f
            for (k in row) sum += k.w
            var x = (width - sum * unit) / 2f
            for (k in row) { cells.add(Cell(k, RectF(x, y, x + k.w * unit, y + kh))); x += k.w * unit }
            y += kh
        }
    }

    private fun mid(cy: Float) = cy - (p.descent() + p.ascent()) / 2

    override fun onDraw(c: Canvas) {
        c.drawColor(bg)
        val kh = keyH().toFloat()
        p.typeface = Typeface.DEFAULT
        p.style = Paint.Style.FILL
        if (stripOn) {
            val sh = stripH().toFloat()
            val cy = sh / 2f
            p.textAlign = Paint.Align.CENTER
            // 🎤 and ✍ buttons
            if (micOn) { p.color = 0xFFE53935.toInt(); c.drawCircle(btnW() / 2, cy, 17 * d, p) }
            if (inkOn) { p.color = accent; c.drawCircle(btnW() * 1.5f, cy, 17 * d, p) }
            p.color = txt; p.textSize = 20 * d
            c.drawText("🎤", btnW() / 2, mid(cy), p)
            c.drawText("✍", btnW() * 1.5f, mid(cy), p)
            c.drawText("📋", btnW() * 2.5f, mid(cy), p)
            p.color = specC
            c.drawRect(wordsX(), 8 * d, wordsX() + d, sh - 8 * d, p)
            val x0 = wordsX()
            val wide = width - x0
            if (strip.isEmpty() || micOn) {
                p.color = if (micOn) 0xFFE53935.toInt() else sub
                p.textSize = 14 * d
                c.drawText(hint, x0 + wide / 2, mid(cy), p)
            } else {
                val n = strip.size
                for ((i, s) in strip.withIndex()) {
                    p.color = if (i == 0) accent else sub
                    p.typeface = if (i == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    p.textSize = (if (i == 0) 19 else 16) * d
                    c.drawText(s, x0 + wide * (i + 0.5f) / n, mid(cy), p)
                }
                p.typeface = Typeface.DEFAULT
            }
        }
        if (inkOn) {
            val top = stripH() + 4 * d
            val bottom = stripH() + inkH() - 1 * d
            rr.set(6 * d, top, width - 6 * d, bottom)
            p.color = keyC
            c.drawRoundRect(rr, 12 * d, 12 * d, p)
            p.color = specC
            c.drawRect(20 * d, top + (bottom - top) * 0.68f, width - 20 * d, top + (bottom - top) * 0.68f + d, p)
            p.textAlign = Paint.Align.CENTER
            val msg = if (inkMsg.isNotEmpty()) inkMsg else if (paths.isEmpty() && path == null) "✍ Write here with your finger" else ""
            if (msg.isNotEmpty()) {
                p.color = sub; p.textSize = 15 * d
                val lines = msg.split("\n")
                var ty = (top + bottom) / 2 - (lines.size - 1) * 11 * d
                for (l in lines) { c.drawText(l, width / 2f, mid(ty), p); ty += 22 * d }
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = 4 * d
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = txt
            for (pa in paths) c.drawPath(pa, p)
            path?.let { c.drawPath(it, p) }
            p.style = Paint.Style.FILL
        }
        val pressed = cur?.r
        for (cell in cells) {
            val k = cell.key
            rr.set(cell.r.left + 2.5f * d, cell.r.top + 3 * d, cell.r.right - 2.5f * d, cell.r.bottom - 3 * d)
            val special = k.code != 0 && k.code != K_SPACE
            p.color = when {
                pressed != null && pressed == cell.r -> accent
                k.code == K_ENTER -> accent
                k.code == K_SHIFT && shiftOn -> accent
                special -> specC
                else -> keyC
            }
            c.drawRoundRect(rr, 7 * d, 7 * d, p)
            val onAccent = p.color == accent
            p.textAlign = Paint.Align.CENTER
            p.color = if (onAccent) 0xFF000000.toInt() else if (k.code == K_SPACE) sub else txt
            val short = k.label.codePointCount(0, k.label.length) <= 2 || k.code == 0
            p.textSize = if (k.code == K_SPACE) kh * 0.26f else if (short) kh * 0.42f else kh * 0.28f
            c.drawText(k.label, rr.centerX(), mid(rr.centerY()) + (if (k.alt.isNotEmpty()) kh * 0.05f else 0f), p)
            if (k.alt.isNotEmpty()) {
                p.textSize = kh * 0.2f
                p.color = if (onAccent) 0xFF000000.toInt() else sub
                p.textAlign = Paint.Align.RIGHT
                c.drawText(k.alt, rr.right - 4 * d, rr.top + kh * 0.22f, p)
            }
        }
        popup(c, kh)
    }

    /** the letter shown above your finger */
    private fun popup(c: Canvas, kh: Float) {
        val pc = cur ?: return
        if (pc.key.code != 0 || !stripOn || consumed || !Store.bool("popup", true)) return
        val w = maxOf(pc.r.width(), 46 * d)
        val cx = pc.r.centerX().coerceIn(w / 2 + 2 * d, maxOf(w / 2 + 2 * d, width - w / 2 - 2 * d))
        val top = maxOf(2 * d, pc.r.top - kh * 0.95f)
        rr.set(cx - w / 2, top, cx + w / 2, top + kh * 0.92f)
        p.style = Paint.Style.FILL
        p.color = accent
        c.drawRoundRect(rr, 9 * d, 9 * d, p)
        p.color = 0xFF000000.toInt()
        p.textAlign = Paint.Align.CENTER
        p.textSize = kh * 0.5f
        c.drawText(pc.key.label, rr.centerX(), mid(rr.centerY()), p)
    }

    // ----------------------------------------------------------------- touch

    private val longRun = Runnable {
        val c = cur ?: return@Runnable
        val k = c.key
        when {
            k.code == K_DEL -> { consumed = true; again.run() }
            k.code == K_SPACE || k.code == K_LANG -> { consumed = true; ime.picker() }
            k.altCode != 0 || k.alt.isNotEmpty() -> { consumed = true; feedback(); ime.onKey(k, true) }
        }
    }
    private val again = object : Runnable {
        override fun run() {
            val c = cur ?: return
            if (c.key.code != K_DEL) return
            ime.onKey(c.key, false)
            hd.postDelayed(this, 55)
        }
    }

    private fun feedback() {
        if (Store.bool("vib", true)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (Store.bool("snd", false)) try {
            (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, -1f)
        } catch (_: Exception) {}
    }

    private fun find(x: Float, y: Float): Cell? {
        var best: Cell? = null
        var bd = Float.MAX_VALUE
        for (cell in cells) {
            if (cell.r.contains(x, y)) return cell
            val dx = x - cell.r.centerX(); val dy = y - cell.r.centerY()
            val dist = dx * dx + dy * dy
            if (dist < bd) { bd = dist; best = cell }
        }
        return best
    }

    private fun stop() { hd.removeCallbacks(longRun); hd.removeCallbacks(again) }

    private fun press(c: Cell?, id: Int, buzz: Boolean) {
        stop()
        cur = c; pid = id; consumed = false
        if (c != null) { hd.postDelayed(longRun, 380); if (buzz) feedback() }
        invalidate()
    }

    private fun zoneAt(y: Float): Int = if (y < stripH()) 1 else if (y < stripH() + inkH()) 2 else 0

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                if (drawing) return true   // one finger at a time on the writing pad
                // a second finger landed: the first key is finished
                val old = cur
                if (old != null && !consumed) { stop(); ime.onKey(old.key, false) }
                stop(); cur = null
                pid = e.getPointerId(i)
                zone = zoneAt(e.getY(i))
                when (zone) {
                    1 -> {}
                    2 -> {
                        drawing = ime.inkDown(e.getX(i), e.getY(i))
                        if (drawing) path = Path().also { it.moveTo(e.getX(i), e.getY(i)) }
                        invalidate()
                    }
                    else -> { downX = e.getX(i); swiped = 0; press(find(e.getX(i), e.getY(i)), pid, true) }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pid)
                if (i < 0) return true
                if (zone == 2) {
                    if (drawing) {
                        for (hI in 0 until e.historySize) { val hx = e.getHistoricalX(i, hI); val hy = e.getHistoricalY(i, hI); path?.lineTo(hx, hy); ime.inkMove(hx, hy) }
                        path?.lineTo(e.getX(i), e.getY(i)); ime.inkMove(e.getX(i), e.getY(i))
                        invalidate()
                    }
                } else if (zone == 0) {
                    val c0 = cur
                    if (c0 != null && c0.key.code == K_SPACE) {
                        // slide on the space bar to move the cursor
                        val steps = ((e.getX(i) - downX) / (11 * d)).toInt()
                        if (!consumed && Math.abs(steps) >= 2) { consumed = true; stop(); swiped = steps; invalidate() }
                        else if (consumed && steps != swiped) {
                            val dir = if (steps > swiped) 1 else -1
                            var n = Math.abs(steps - swiped)
                            while (n-- > 0) ime.cursor(dir)
                            swiped = steps
                        }
                    } else if (c0 != null && !consumed && zoneAt(e.getY(i)) == 0) {
                        val c = find(e.getX(i), e.getY(i))
                        if (c != null && c.r != c0.r) press(c, pid, false)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                if (e.getPointerId(i) != pid) return true
                stop()
                when (zone) {
                    1 -> if (e.getY(i) < stripH()) {
                        val x = e.getX(i)
                        feedback()
                        if (x < btnW()) ime.voice()
                        else if (x < btnW() * 2) ime.pen()
                        else if (x < wordsX()) ime.paste()
                        else if (strip.isNotEmpty()) ime.pick((((x - wordsX()) / (width - wordsX())) * strip.size).toInt().coerceIn(0, strip.size - 1))
                    }
                    2 -> if (drawing) { path?.let { paths.add(it) }; path = null; drawing = false; ime.inkUp() }
                    else -> { val c = cur; if (c != null && !consumed) ime.onKey(c.key, false) }
                }
                cur = null; pid = -1
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                stop(); cur = null; pid = -1
                if (drawing) { path?.let { paths.add(it) }; path = null; drawing = false; ime.inkUp() }
                invalidate()
            }
        }
        return true
    }
}
