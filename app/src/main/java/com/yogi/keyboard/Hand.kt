package com.yogi.keyboard

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink

/**
 * Handwriting: turns finger strokes into text on the phone itself.
 * Each language needs its model downloaded once (about 20 MB); after that it works offline.
 */
class Hand(private val onText: (List<String>) -> Unit, private val onState: () -> Unit) {
    /** 0 checking, 1 needs download, 2 downloading, 3 ready, 4 not available */
    var state = 0
        private set
    private var tag = ""
    private var model: DigitalInkRecognitionModel? = null
    private var rec: DigitalInkRecognizer? = null
    private var ink = Ink.builder()
    private var stroke: Ink.Stroke.Builder? = null
    private var strokes = 0

    fun use(lang: String) {
        if (lang == tag && state != 4) return
        tag = lang
        try { rec?.close() } catch (_: Exception) {}
        rec = null
        state = 0
        clear()
        try {
            val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(lang)
            if (id == null) { state = 4; onState(); return }
            val m = DigitalInkRecognitionModel.builder(id).build()
            model = m
            RemoteModelManager.getInstance().isModelDownloaded(m)
                .addOnSuccessListener { ok -> if (tag == lang) { if (ok) ready(m) else state = 1; onState() } }
                .addOnFailureListener { if (tag == lang) { state = 4; onState() } }
        } catch (_: Exception) { state = 4 }
        onState()
    }

    private fun ready(m: DigitalInkRecognitionModel) {
        rec = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build())
        state = 3
    }

    fun download() {
        val m = model ?: return
        val lang = tag
        state = 2
        onState()
        RemoteModelManager.getInstance().download(m, DownloadConditions.Builder().build())
            .addOnSuccessListener { if (tag == lang) { ready(m); onState() } }
            .addOnFailureListener { if (tag == lang) { state = 1; onState() } }
    }

    fun down(x: Float, y: Float, t: Long) { stroke = Ink.Stroke.builder().also { it.addPoint(Ink.Point.create(x, y, t)) } }
    fun move(x: Float, y: Float, t: Long) { stroke?.addPoint(Ink.Point.create(x, y, t)) }
    fun up() {
        val s = stroke ?: return
        ink.addStroke(s.build())
        strokes++
        stroke = null
    }

    fun clear() { ink = Ink.builder(); stroke = null; strokes = 0 }

    /** reads what was written so far and starts a fresh page */
    fun recognize() {
        val r = rec ?: return
        if (strokes == 0) return
        val built = ink.build()
        clear()
        r.recognize(built)
            .addOnSuccessListener { res -> onText(res.candidates.take(3).map { it.text }) }
            .addOnFailureListener { }
    }
}
