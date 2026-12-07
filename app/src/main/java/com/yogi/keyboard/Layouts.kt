package com.yogi.keyboard

const val K_SHIFT = 1
const val K_DEL = 2
const val K_SYM = 3
const val K_SYM2 = 4
const val K_ABC = 5
const val K_LANG = 6
const val K_SPACE = 7
const val K_ENTER = 8
const val K_EMOJI = 9

/** One key: [label] is drawn, [out] is typed, [alt] is typed on a long press. */
class Key(val label: String, val out: String = label, val alt: String = "", val w: Float = 1f, val code: Int = 0, val altCode: Int = 0)

object Layouts {
    private fun ks(vararg p: String) = p.map { Key(it) }
    private fun ka(keys: String, alts: String = "", upper: Boolean = false) = keys.indices.map {
        val c = keys[it].toString()
        Key(if (upper) c.uppercase() else c, c, alts.getOrNull(it)?.toString() ?: "")
    }

    private fun bottom(space: String, nepali: Boolean, enter: String, first: Key = Key("?123", code = K_SYM, w = 1.5f)) = listOf(
        first,
        Key("🌐", code = K_LANG, w = 1.2f),
        Key(",", alt = "😀", altCode = K_EMOJI),
        Key(space, " ", code = K_SPACE, w = 3.8f),
        Key(".", alt = if (nepali) "।" else "?"),
        Key(enter, code = K_ENTER, w = 1.5f))

    /** QWERTY, used for English and for typing Nepali with English letters. */
    fun latin(upper: Boolean, shiftLabel: String, numRow: Boolean, nepali: Boolean, space: String, enter: String): List<List<Key>> {
        val rows = ArrayList<List<Key>>()
        if (numRow) rows.add(ka("1234567890", "१२३४५६७८९०"))
        rows.add(ka("qwertyuiop", if (numRow) "" else "1234567890", upper))
        rows.add(ka("asdfghjkl", "@#&*-+=()", upper))
        rows.add(listOf(Key(shiftLabel, code = K_SHIFT, w = 1.5f)) + ka("zxcvbnm", "_\$\"':;/", upper) + Key("⌫", code = K_DEL, w = 1.5f))
        rows.add(bottom(space, nepali, enter))
        return rows
    }

    /** Devanagari keys. Page 1: matras and consonants. Page 2: vowels, signs and digits. */
    fun nepali(second: Boolean, space: String, enter: String): List<List<Key>> {
        val rows = ArrayList<List<Key>>()
        if (!second) {
            rows.add(ks("ा", "ि", "ी", "ु", "ू", "े", "ै", "ो", "ौ", "ं"))
            rows.add(ks("क", "ख", "ग", "घ", "ङ", "च", "छ", "ज", "झ", "ञ"))
            rows.add(ks("ट", "ठ", "ड", "ढ", "ण", "त", "थ", "द", "ध", "न"))
            rows.add(ks("प", "फ", "ब", "भ", "म", "य", "र", "ल", "व", "श"))
            rows.add(listOf(Key("अ आ", code = K_SHIFT, w = 1.5f)) + ks("ष", "स", "ह", "क्ष", "त्र", "ज्ञ", "्") + Key("⌫", code = K_DEL, w = 1.5f))
        } else {
            rows.add(ks("१", "२", "३", "४", "५", "६", "७", "८", "९", "०"))
            rows.add(ks("अ", "आ", "इ", "ई", "उ", "ऊ", "ए", "ऐ", "ओ", "औ"))
            rows.add(ks("ऋ", "ृ", "ँ", "ः", "ऽ", "ॐ", "।", "॥", "श्र", "रु"))
            rows.add(listOf(Key("क ख", code = K_SHIFT, w = 1.5f)) + ks("ड़", "ढ़", "ज़", "फ़", "र्", "्र", "?") + Key("⌫", code = K_DEL, w = 1.5f))
        }
        rows.add(bottom(space, true, enter))
        return rows
    }

    fun sym1(space: String, enter: String) = listOf(
        ka("1234567890", "१२३४५६७८९०"),
        ka("@#\$%&-+()/"),
        listOf(Key("=\\<", code = K_SYM2, w = 1.5f)) + ka("*\"':;!?") + Key("⌫", code = K_DEL, w = 1.5f),
        bottom(space, false, enter, Key("ABC", code = K_ABC, w = 1.5f)))

    fun sym2(space: String, enter: String) = listOf(
        ka("~`|•√π÷×¶∆"),
        ka("£€¥₹^°={}_"),
        listOf(Key("?123", code = K_SYM, w = 1.5f)) + ka("\\<>[]©™") + Key("⌫", code = K_DEL, w = 1.5f),
        bottom(space, false, enter, Key("ABC", code = K_ABC, w = 1.5f)))

    /** the single row of keys under the handwriting pad */
    fun hand(space: String, nepali: Boolean, enter: String) = listOf(listOf(
        Key("ABC", code = K_ABC, w = 1.5f),
        Key("🌐", code = K_LANG, w = 1.2f),
        Key(","),
        Key(space, " ", code = K_SPACE, w = 2.8f),
        Key(".", alt = if (nepali) "।" else "?"),
        Key("⌫", code = K_DEL),
        Key(enter, code = K_ENTER, w = 1.5f)))

    /** big number pad for phone and number boxes */
    fun num(enter: String) = listOf(
        listOf(Key("1"), Key("2"), Key("3"), Key("-", alt = "+")),
        listOf(Key("4"), Key("5"), Key("6"), Key("␣", " ")),
        listOf(Key("7"), Key("8"), Key("9"), Key("⌫", code = K_DEL)),
        listOf(Key(",", alt = "*"), Key("0", alt = "+"), Key(".", alt = "#"), Key(enter, code = K_ENTER)))

    private val EMOJI = listOf(
        "😀", "😂", "😊", "😍", "😘", "🤗", "😎", "🤔",
        "😢", "😭", "😡", "😴", "🙏", "👍", "👎", "👏",
        "❤️", "💔", "🌹", "🌸", "🎉", "🎂", "🔥", "⭐",
        "👋", "💪", "🤝", "✌️", "🙌", "☀️", "🌙", "🇳🇵")

    fun emoji() = EMOJI.chunked(8).map { r -> r.map { Key(it) } } +
        listOf(listOf(Key("ABC", code = K_ABC, w = 2f), Key(" ", " ", code = K_SPACE, w = 4f), Key("⌫", code = K_DEL, w = 2f)))
}

/** Turns English letters into Devanagari while you type: "namaste" becomes नमस्ते. */
object Translit {
    private val CONS = mapOf(
        "chh" to "छ", "gy" to "ज्ञ",
        "kh" to "ख", "gh" to "घ", "ch" to "च", "jh" to "झ", "Th" to "ठ", "Dh" to "ढ", "th" to "थ", "dh" to "ध",
        "ph" to "फ", "bh" to "भ", "sh" to "श", "Sh" to "ष",
        "k" to "क", "g" to "ग", "j" to "ज", "T" to "ट", "D" to "ड", "N" to "ण", "t" to "त", "d" to "द", "n" to "न",
        "p" to "प", "f" to "फ", "b" to "ब", "m" to "म", "y" to "य", "r" to "र", "l" to "ल", "w" to "व", "v" to "व",
        "s" to "स", "h" to "ह", "x" to "क्ष", "z" to "ज", "q" to "क", "c" to "क")
    /** roman to (independent vowel, matra) */
    private val VOW = mapOf(
        "rri" to ("ऋ" to "ृ"), "aa" to ("आ" to "ा"), "ee" to ("ई" to "ी"), "oo" to ("ऊ" to "ू"), "ai" to ("ऐ" to "ै"), "au" to ("औ" to "ौ"),
        "A" to ("आ" to "ा"), "I" to ("ई" to "ी"), "U" to ("ऊ" to "ू"),
        "a" to ("अ" to ""), "i" to ("इ" to "ि"), "u" to ("उ" to "ु"), "e" to ("ए" to "े"), "o" to ("ओ" to "ो"))
    private val SIGN = mapOf("MM" to "ँ", "M" to "ं", "H" to "ः")

    fun to(s: CharSequence): String {
        val out = StringBuilder()
        var i = 0
        var cons = false   // the last thing written was a consonant still carrying its "a"
        while (i < s.length) {
            var hit = false
            for (len in 3 downTo 1) {
                if (i + len > s.length) continue
                var tok = s.substring(i, i + len)
                val sign = SIGN[tok]
                if (sign != null) { out.append(sign); cons = false; i += len; hit = true; break }
                var v = VOW[tok]
                var c = CONS[tok]
                if (v == null && c == null && len == 1) { tok = tok.lowercase(); v = VOW[tok]; c = CONS[tok] }
                if (v != null) { out.append(if (cons) v.second else v.first); cons = false; i += len; hit = true; break }
                if (c != null) {
                    // "n" takes the shape of the consonant that follows it
                    if (tok == "n" && i + 1 < s.length) c = when (s[i + 1]) { 'k', 'g' -> "ङ"; 'T', 'D' -> "ण"; else -> c }
                    if (cons) out.append("्")
                    out.append(c); cons = true; i += len; hit = true; break
                }
            }
            if (!hit) { out.append(s[i]); cons = false; i++ }
        }
        return out.toString()
    }
}
