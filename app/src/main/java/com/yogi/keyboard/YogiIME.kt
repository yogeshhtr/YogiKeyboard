package com.yogi.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

/** Yogi Keyboard: English, Nepali typed with English letters, and Devanagari keys. No internet permission. */
class YogiIME : InputMethodService() {
    private var kv: KeyboardView? = null
    /** 0 English, 1 Nepali typed with English letters, 2 Devanagari keys */
    private var mode = 0
    /** 0 letters, 1 symbols, 2 more symbols, 3 number pad, 4 emoji */
    private var page = 0
    /** 0 off, 1 next letter, 2 locked */
    private var shift = 0
    private var shiftAt = 0L
    private var nePage2 = false
    private var forceEn = false
    private val roman = StringBuilder()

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
        val t = info?.inputType ?: 0
        val cls = t and InputType.TYPE_MASK_CLASS
        page = if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) 3 else 0
        val vr = t and InputType.TYPE_MASK_VARIATION
        forceEn = cls == InputType.TYPE_CLASS_TEXT && (vr == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            vr == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || vr == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            vr == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || vr == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            vr == InputType.TYPE_TEXT_VARIATION_URI)
        mode = Store.int("mode", 0).coerceIn(0, 2)
        shift = 0
        nePage2 = false
        autoShift()
        refresh()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        roman.clear()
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
            else -> if (eff() == 2) Layouts.nepali(nePage2, space, e)
                else Layouts.latin(shift > 0, if (shift == 2) "⇪" else "⇧", Store.bool("numrow", true), eff() == 1, space, e)
        }
        val units = when (page) { 3 -> 4f; 4 -> 8f; else -> 10f }
        val stripOn = page == 0 && eff() == 1
        v.strip = if (roman.isNotEmpty()) listOf(Translit.to(roman), roman.toString()) else emptyList()
        v.shiftOn = shift > 0 && page == 0 && eff() != 2
        v.set(rows, units, stripOn)
    }

    fun picker() {
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() } catch (_: Exception) {}
    }

    /** a word tapped in the strip: 0 = the Nepali word, 1 = keep the English letters */
    fun pick(i: Int) {
        val ic = currentInputConnection ?: return
        if (roman.isEmpty()) return
        if (i == 0) ic.finishComposingText() else ic.commitText(roman.toString(), 1)
        roman.clear()
        refresh()
    }

    private fun flush() {
        if (roman.isNotEmpty()) { currentInputConnection?.finishComposingText(); roman.clear() }
    }

    private fun autoShift() {
        if (shift == 2 || page != 0 || eff() != 0 || !Store.bool("autocap", true)) return
        val ei = currentInputEditorInfo ?: return
        val caps = try { currentInputConnection?.getCursorCapsMode(ei.inputType) ?: 0 } catch (_: Exception) { 0 }
        shift = if (caps != 0) 1 else 0
    }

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
                if (roman.isNotEmpty()) {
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
            K_ABC -> page = 0
            K_EMOJI -> { flush(); page = 4 }
            K_LANG -> {
                flush()
                if (!forceEn) { mode = (mode + 1) % 3; Store.setInt("mode", mode) }
                page = 0; shift = 0; nePage2 = false
                autoShift()
            }
            K_SPACE -> { flush(); ic.commitText(" ", 1); autoShift() }
            K_ENTER -> {
                flush()
                val ei = currentInputEditorInfo
                val o = ei?.imeOptions ?: 0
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
        ic.commitText(if (letter && page == 0 && shift > 0) s.uppercase() else s, 1)
        if (shift == 1) shift = 0
        if (!letter) autoShift()
    }
}

/** Draws the keys and turns touches into key presses. */
class KeyboardView(private val ime: YogiIME) : View(ime) {
    private class Cell(val key: Key, val r: RectF)

    private var rows: List<List<Key>> = emptyList()
    private var units = 10f
    private var stripOn = false
    var strip: List<String> = emptyList()
    var shiftOn = false
    private val cells = ArrayList<Cell>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rr = RectF()
    private val h = Handler(Looper.getMainLooper())
    private var cur: Cell? = null
    private var pid = -1
    private var consumed = false
    private var stripDown = false
    private val d = resources.displayMetrics.density

    // theme: 0 dark, 1 light, 2 high contrast
    private var bg = 0; private var keyC = 0; private var specC = 0; private var txt = 0; private var sub = 0
    private val accent = 0xFFFF9F1C.toInt()

    private fun theme() {
        when (Store.int("theme", 0)) {
            1 -> { bg = 0xFFE4E7EB.toInt(); keyC = 0xFFFFFFFF.toInt(); specC = 0xFFC3C8D0.toInt(); txt = 0xFF111111.toInt(); sub = 0xFF6B7280.toInt() }
            2 -> { bg = 0xFF000000.toInt(); keyC = 0xFF1A1A1A.toInt(); specC = 0xFF333333.toInt(); txt = 0xFFFFEB3B.toInt(); sub = 0xFFFFFFFF.toInt() }
            else -> { bg = 0xFF17171B.toInt(); keyC = 0xFF2E2E36.toInt(); specC = 0xFF45454F.toInt(); txt = 0xFFFFFFFF.toInt(); sub = 0xFFA0A0AA.toInt() }
        }
    }

    private fun keyH(): Int {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return ((if (land) 40 else listOf(44, 52, 60)[Store.int("kh", 1).coerceIn(0, 2)]) * d).toInt()
    }
    private fun stripH(): Int = if (stripOn) (40 * d).toInt() else 0

    fun set(rows: List<List<Key>>, units: Float, stripOn: Boolean) {
        val relayout = rows.size != this.rows.size || stripOn != this.stripOn
        this.rows = rows; this.units = units; this.stripOn = stripOn
        theme()
        if (relayout) requestLayout()
        build()
        invalidate()
    }

    override fun onMeasure(w: Int, hSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), stripH() + rows.size * keyH() + (8 * d).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { build() }

    private fun build() {
        cells.clear()
        if (width == 0) return
        val unit = width / units
        val kh = keyH().toFloat()
        var y = stripH() + 3 * d
        for (row in rows) {
            var sum = 0f
            for (k in row) sum += k.w
            var x = (width - sum * unit) / 2f
            for (k in row) { cells.add(Cell(k, RectF(x, y, x + k.w * unit, y + kh))); x += k.w * unit }
            y += kh
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(bg)
        val kh = keyH().toFloat()
        p.typeface = Typeface.DEFAULT
        if (stripOn) {
            p.textAlign = Paint.Align.CENTER
            val cy = stripH() / 2f
            if (strip.isEmpty()) {
                p.color = sub; p.textSize = 13 * d
                c.drawText("Type with English letters:  namaste → नमस्ते", width / 2f, cy - (p.descent() + p.ascent()) / 2, p)
            } else {
                p.color = accent; p.textSize = 20 * d; p.typeface = Typeface.DEFAULT_BOLD
                c.drawText(strip[0], width * 0.3f, cy - (p.descent() + p.ascent()) / 2, p)
                p.typeface = Typeface.DEFAULT
                p.color = sub; p.textSize = 16 * d
                c.drawText(strip.getOrElse(1) { "" }, width * 0.8f, cy - (p.descent() + p.ascent()) / 2, p)
                p.color = specC
                c.drawRect(width * 0.6f, 8 * d, width * 0.6f + d, stripH() - 8 * d, p)
            }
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
            c.drawText(k.label, rr.centerX(), rr.centerY() - (p.descent() + p.ascent()) / 2 + (if (k.alt.isNotEmpty()) kh * 0.05f else 0f), p)
            if (k.alt.isNotEmpty()) {
                p.textSize = kh * 0.2f
                p.color = if (onAccent) 0xFF000000.toInt() else sub
                p.textAlign = Paint.Align.RIGHT
                c.drawText(k.alt, rr.right - 4 * d, rr.top + kh * 0.22f, p)
            }
        }
    }

    // ----------------------------------------------------------------- touch

    private val longRun = Runnable {
        val c = cur ?: return@Runnable
        val k = c.key
        when {
            k.code == K_DEL -> { consumed = true; repeat.run() }
            k.code == K_SPACE || k.code == K_LANG -> { consumed = true; ime.picker() }
            k.altCode != 0 || k.alt.isNotEmpty() -> { consumed = true; feedback(); ime.onKey(k, true) }
        }
    }
    private val repeat = object : Runnable {
        override fun run() {
            val c = cur ?: return
            if (c.key.code != K_DEL) return
            ime.onKey(c.key, false)
            h.postDelayed(this, 55)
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

    private fun stop() { h.removeCallbacks(longRun); h.removeCallbacks(repeat) }

    private fun press(c: Cell?, id: Int, buzz: Boolean) {
        stop()
        cur = c; pid = id; consumed = false
        if (c != null) { h.postDelayed(longRun, 380); if (buzz) feedback() }
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                // a second finger landed: the first key is finished
                val old = cur
                if (old != null && !consumed) { stop(); ime.onKey(old.key, false) }
                if (e.getY(i) < stripH()) { stop(); cur = null; stripDown = true; pid = e.getPointerId(i) }
                else { stripDown = false; press(find(e.getX(i), e.getY(i)), e.getPointerId(i), true) }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pid)
                val c0 = cur
                if (i >= 0 && c0 != null && !consumed && e.getY(i) >= stripH()) {
                    val c = find(e.getX(i), e.getY(i))
                    if (c != null && c.r != c0.r) press(c, pid, false)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                if (e.getPointerId(i) == pid) {
                    stop()
                    val c = cur
                    if (stripDown) { if (e.getY(i) < stripH() && strip.isNotEmpty()) { feedback(); ime.pick(if (e.getX(i) < width * 0.6f) 0 else 1) } }
                    else if (c != null && !consumed) ime.onKey(c.key, false)
                    cur = null; pid = -1; stripDown = false
                    invalidate()
                }
            }
            MotionEvent.ACTION_CANCEL -> { stop(); cur = null; pid = -1; stripDown = false; invalidate() }
        }
        return true
    }
}
