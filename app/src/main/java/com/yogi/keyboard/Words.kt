package com.yogi.keyboard

/** English word suggestions: a small built-in list plus the words you type, kept only on this phone. */
object Words {
    private val BASE = ("the be to of and a in that have I it for not on with he as you do at this but his by from they we say her she or an " +
        "will my one all would there their what so up out if about who get which go me when make can like time no just him know take people " +
        "into year your good some could them see other than then now look only come its over think also back after use two how our work first " +
        "well way even new want because any these give day most us are is was were been has had did does am going coming where why here very " +
        "much many more less little big small again always never sometimes maybe really thing things something nothing everything anyone " +
        "thank thanks please hello hi sorry yes okay ok today tomorrow yesterday morning afternoon evening night week month home house phone " +
        "call message money family mother father brother sister son daughter friend love happy birthday congratulations welcome " +
        "school office work meeting doctor hospital medicine food water tea rice eat drink sleep buy send bring need help " +
        "namaste Nepal Kathmandu Pokhara dai didi bhai bahini aama buwa dhanyabad").split(" ")
    private val mine = HashMap<String, Int>()
    private var loaded = false
    private var dirty = 0

    private fun load() {
        if (loaded) return
        loaded = true
        for (part in Store.str("words", "").split(",")) {
            val i = part.lastIndexOf(':')
            if (i > 0) mine[part.substring(0, i)] = part.substring(i + 1).toIntOrNull() ?: 1
        }
    }

    fun save() {
        if (dirty == 0) return
        dirty = 0
        var list = mine.entries.sortedByDescending { it.value }
        if (list.size > 1500) list = list.take(1200)
        Store.setStr("words", list.joinToString(",") { it.key + ":" + it.value })
    }

    fun forget() { mine.clear(); loaded = true; Store.setStr("words", "") }

    fun learn(w: String) {
        if (w.length < 2 || w.length > 24 || !w.all { it.isLetter() }) return
        load()
        mine[w] = (mine[w] ?: 0) + 1
        if (++dirty >= 8) save()
    }

    fun suggest(prefix: String, n: Int): List<String> {
        if (prefix.isEmpty() || !prefix.all { it.isLetter() }) return emptyList()
        load()
        val lp = prefix.lowercase()
        val cap = prefix[0].isUpperCase()
        val out = LinkedHashSet<String>()
        fun add(w: String) {
            if (w.length > prefix.length && w.lowercase().startsWith(lp)) out.add(if (cap) w.replaceFirstChar { it.uppercase() } else w)
        }
        for (e in mine.entries.sortedByDescending { it.value }) { add(e.key); if (out.size >= n) break }
        if (out.size < n) for (w in BASE) { add(w); if (out.size >= n) break }
        return out.take(n)
    }
}
