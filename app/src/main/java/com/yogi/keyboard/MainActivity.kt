package com.yogi.keyboard

import android.content.Context
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity

/** Setup steps, a box to try the keyboard, and its settings. */
class MainActivity : AppCompatActivity() {
    private lateinit var col: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        val sv = ScrollView(this)
        sv.setBackgroundColor(C.BG)
        col = vbox()
        col.setPadding(0, dp(24), 0, dp(24))
        sv.addView(col)
        setContentView(sv)
        if (intent?.getBooleanExtra("mic", false) == true) askMic()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra("mic", false) == true) askMic()
    }

    private fun micOk() = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun askMic() { if (Build.VERSION.SDK_INT >= 23 && !micOk()) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7) }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        lastState = -1
        draw()
    }

    override fun onResume() { super.onResume(); draw() }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) draw()   // coming back from the keyboard chooser
    }

    private fun imm() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private fun enabled(): Boolean = try { imm().enabledInputMethodList.any { it.packageName == packageName } } catch (_: Exception) { false }
    private fun chosen(): Boolean = try {
        (Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: "").startsWith("$packageName/")
    } catch (_: Exception) { false }

    private fun row(c: LinearLayout, title: String, opts: List<String>, sel: Int, f: (Int) -> Unit) {
        c.addView(label(title, 14f, C.SUB).lin(t = dp(12)))
        val r = hbox()
        opts.forEachIndexed { i, o -> r.addView(chip(o, i == sel) { f(i); draw() }) }
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }.lin(t = dp(4)))
    }

    private fun onOff(c: LinearLayout, title: String, key: String, def: Boolean) =
        row(c, title, listOf("On", "Off"), if (Store.bool(key, def)) 0 else 1) { Store.setBool(key, it == 0) }

    private var lastState = -1

    private fun draw() {
        val en = enabled(); val ch = chosen()
        val state = (if (en) 1 else 0) + (if (ch) 2 else 0)
        if (state == lastState && col.childCount > 0 && currentFocus is EditText) return   // don't wipe the test box while typing
        lastState = state
        col.removeAllViews()
        col.addView(label("⌨ Yogi Keyboard", 28f, C.ACCENT, true).apply { gravity = Gravity.CENTER })
        col.addView(label("English and नेपाली · big keys · handwriting · voice", 14f, C.SUB).apply { gravity = Gravity.CENTER }.lin(b = dp(8)))

        val sc = card()
        sc.addView(label((if (en) "✅" else "1️⃣") + " Step 1: switch on Yogi Keyboard", 16f, C.TEXT, true))
        if (!en) {
            sc.addView(label("Android shows a standard warning for every keyboard. Yogi Keyboard does not send what you type anywhere.", 13f, C.SUB).lin(t = dp(4)))
            sc.addView(button("Open keyboard settings") {
                try { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) } catch (_: Exception) {}
            }.lin(t = dp(8)))
        }
        sc.addView(label((if (ch) "✅" else "2️⃣") + " Step 2: choose it as your keyboard", 16f, C.TEXT, true).lin(t = dp(14)))
        if (en && !ch) sc.addView(button("Choose Yogi Keyboard") { imm().showInputMethodPicker() }.lin(t = dp(8)))
        col.addView(sc)

        val vc = card()
        vc.addView(label((if (micOk()) "✅" else "🎤") + " Voice typing", 16f, C.TEXT, true))
        vc.addView(label("Tap 🎤 on the keyboard and speak. It uses the phone's speech service (Google), which may need internet, especially for Nepali.", 13f, C.SUB).lin(t = dp(4)))
        if (!micOk()) vc.addView(button("Allow the microphone") { askMic() }.lin(t = dp(8)))
        vc.addView(label("✍ Handwriting", 16f, C.TEXT, true).lin(t = dp(14)))
        vc.addView(label("Tap ✍ on the keyboard and write with your finger; pause and it becomes text. The first time, each language downloads once (about 20 MB). After that it works without internet. 🌐 switches between English and Nepali writing.", 13f, C.SUB).lin(t = dp(4)))
        col.addView(vc)

        val tc = card()
        tc.addView(label("Try it here", 15f, C.SUB, true))
        val et = EditText(this)
        et.hint = "Tap and type…"
        et.setTextColor(C.TEXT)
        et.setHintTextColor(C.SUB)
        et.textSize = 18f
        et.minLines = 2
        et.gravity = Gravity.TOP
        et.background = rounded(C.CARD2, dpf(12f))
        et.setPadding(dp(12), dp(10), dp(12), dp(10))
        tc.addView(et.lin(t = dp(8)))
        col.addView(tc)

        val hc = card()
        hc.addView(label("HOW TO TYPE NEPALI", 13f, C.ACCENT, true))
        hc.addView(label("Tap 🌐 to change: English → नेपाली · abc → नेपाली (Devanagari keys).\n\n" +
            "In \"नेपाली · abc\" type with English letters and it turns into Nepali:\n" +
            "namaste → नमस्ते\nmero naam → मेरो नाम\ndhanyabaad → धन्यबाद\n\n" +
            "aa = आ   ee = ई   oo = ऊ   ai = ऐ   au = औ\n" +
            "kh ख  gh घ  ch च  chh छ  th थ  dh ध  sh श  gy ज्ञ  x क्ष\n" +
            "Capital letters (⇧): T ट  Th ठ  D ड  Dh ढ  N ण  Sh ष  M ं  H ः\n\n" +
            "Hold a key for the small character in its corner. Hold \".\" for \"।\". Hold \",\" for emoji. Hold space to change keyboard. Slide on space to move the cursor. 📋 pastes what you copied.", 14f, C.TEXT).lin(t = dp(8)))
        col.addView(hc)

        val lc = card()
        lc.addView(label("SETTINGS", 13f, C.ACCENT, true))
        row(lc, "Key size", listOf("Small", "Medium", "Large"), Store.int("kh", 1)) { Store.setInt("kh", it) }
        row(lc, "Colours", listOf("Dark", "Light", "High contrast"), Store.int("theme", 0)) { Store.setInt("theme", it) }
        onOff(lc, "Number row on top", "numrow", true)
        onOff(lc, "Capital letter at the start of a sentence", "autocap", true)
        onOff(lc, "Vibrate on key press", "vib", true)
        onOff(lc, "Sound on key press", "snd", false)
        onOff(lc, "Show the letter above your finger", "popup", true)
        onOff(lc, "English word suggestions (learns the words you use)", "suggest", true)
        onOff(lc, "Two quick spaces type a full stop", "dblspace", true)
        lc.addView(button("Forget the words it learned", C.CARD2, C.TEXT) { Words.forget(); toast("Forgotten") }.lin(t = dp(12)))
        lc.addView(label("Changes show the next time the keyboard opens.", 13f, C.SUB).lin(t = dp(10)))
        col.addView(lc)
    }
}
