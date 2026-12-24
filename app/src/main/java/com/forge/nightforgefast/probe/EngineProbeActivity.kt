package com.forge.nightforgefast.probe

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import com.forge.nightforgefast.audio.AacChapterWriter
import com.forge.nightforgefast.audio.Wav
import com.forge.nightforgefast.di.AppSettings
import com.forge.nightforgefast.g2p.MisakiG2P
import com.forge.nightforgefast.tts.ParadeeEngine
import com.forge.nightforgefast.util.TextOps
import java.io.File

/**
 * Developer probe: renders a fixed passage through the real engine and audio
 * pipeline without touching the UI, so a connected device can be checked from
 * adb:
 *
 *   adb shell am start -n com.forge.nightforgefast/.probe.EngineProbeActivity \
 *     --es mode wav --ef speed 1.0
 *
 * Results are written to
 * `Android/data/com.forge.nightforgefast/files/probe/result.txt` and logged
 * under the tag `EngineProbe`. Not part of the user-facing app.
 */
class EngineProbeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextView(this).apply {
            textSize = 13f
            setPadding(24, 24, 24, 24)
        }
        setContentView(ScrollView(this).apply { addView(view) })

        val text = intent.getStringExtra("text")
            ?: SAMPLES[intent.getStringExtra("lang") ?: "en"]
            ?: DEFAULT_TEXT
        val speed = intent.getFloatExtra("speed", 1.0f)
        val mode = intent.getStringExtra("mode") ?: "wav"
        val threads = intent.getIntExtra("threads", 2)
        val repeat = intent.getIntExtra("repeat", 3)
        val voice = intent.getIntExtra("voice", 0)

        Thread {
            val log = StringBuilder()
            fun line(s: String) {
                Log.i(TAG, s)
                log.appendLine(s)
                runOnUiThread { view.text = log.toString() }
            }
            val startedAt = System.nanoTime()
            try {
                val g2p = MisakiG2P(applicationContext)
                val engine = ParadeeEngine(applicationContext, g2p, AppSettings(applicationContext))
                line("load: ${engine.load(threads) ?: "ok"}  threads=$threads")
                line("sampleRate=${engine.sampleRate}")

                val chunks = TextOps.splitIntoChunks(text, maxLen = 280)
                line("chunks=${chunks.size} chars=${text.length} mode=$mode speed=$speed voice=$voice threads=$threads repeat=$repeat")
                // Warm-up + repeat runs on the same engine: the first call pays for
                // G2P/OOV session creation, later ones show sustained speed.
                var bestRtf = 99.0
                for (round in 1..repeat) {
                    var samples = 0L
                    val t0 = System.nanoTime()
                    for (chunk in chunks) {
                        val pcm = engine.synthesize(chunk, speed, voice) ?: error("synth returned null")
                        samples += pcm.size
                    }
                    val wall = (System.nanoTime() - t0) / 1e9
                    val audio = samples / engine.sampleRate.toDouble()
                    val rtf = wall / audio.coerceAtLeast(1e-6)
                    bestRtf = minOf(bestRtf, rtf)
                    line("run $round/$repeat audio=%.2fs wall=%.2fs rtf=%.3f xRT=%.1f".format(audio, wall, rtf, audio / wall.coerceAtLeast(1e-6)))
                }
                line("best rtf=%.3f (xRT=%.1f)".format(bestRtf, 1.0 / bestRtf.coerceAtLeast(1e-6)))

                val outDir = File(getExternalFilesDir(null), "probe").apply { mkdirs() }
                val audioSec = if (mode == "aac") {
                    val file = File(outDir, "probe.m4a")
                    file.delete()
                    val writer = AacChapterWriter(file, sampleRate = engine.sampleRate)
                    var samples = 0L
                    try {
                        for ((i, chunk) in chunks.withIndex()) {
                            val t0 = System.nanoTime()
                            val pcm = engine.synthesize(chunk, speed) ?: error("synth returned null")
                            writer.writePcm(pcm)
                            samples += pcm.size
                            val wall = (System.nanoTime() - t0) / 1e9
                            val audio = pcm.size / engine.sampleRate.toDouble()
                            line("chunk ${i + 1}/${chunks.size} wall=%.3fs audio=%.2fs rtf=%.3f".format(wall, audio, wall / audio.coerceAtLeast(1e-6)))
                        }
                    } finally {
                        writer.close()
                    }
                    line("wrote ${file.absolutePath} (${file.length()} bytes)")
                    samples / engine.sampleRate.toDouble()
                } else {
                    val file = File(outDir, "probe.wav")
                    val pcm = engine.synthesize(text, speed) ?: error("synth returned null")
                    Wav.write(file, pcm, engine.sampleRate)
                    line("wrote ${file.absolutePath} (${file.length()} bytes, ${pcm.size} samples)")
                    pcm.size / engine.sampleRate.toDouble()
                }

                val wall = (System.nanoTime() - startedAt) / 1e9
                line("TOTAL audio=%.2fs wall=%.2fs rtf=%.3f xRT=%.1f".format(audioSec, wall, wall / audioSec.coerceAtLeast(1e-6), audioSec / wall.coerceAtLeast(1e-6)))
                line("RESULT OK")
            } catch (t: Throwable) {
                Log.e(TAG, "probe failed", t)
                line("RESULT FAIL: ${t.message ?: t.javaClass.simpleName}")
            }
            runCatching {
                File(getExternalFilesDir(null), "probe/result.txt").writeText(log.toString())
            }
        }.start()
    }

    private companion object {
        const val TAG = "EngineProbe"

        /** One short passage per supported language, for `--es lang <code>`. */
        val SAMPLES = mapOf(
            "en" to ("It was a bright cold day in April, and the clocks were striking thirteen. " +
                "The audiobook engine should read this passage clearly, at a comfortable pace, " +
                "with the stress on the right syllables and no missing words."),
            "hi" to ("यह एक छोटा परीक्षण है। इस वाक्य को साफ़ और धीरे-धीरे पढ़ा जाना चाहिए। " +
                "संख्या 42 और 1000 भी बोली जानी चाहिए।"),
            "fr" to ("Ceci est un petit test. L'engine doit lire cette phrase clairement, " +
                "avec la bonne prononciation et sans mots manquants. Le nombre 42 est important."),
            "es" to ("Esta es una prueba pequeña. El motor debe leer esta frase con claridad, " +
                "con la pronunciación correcta y sin palabras perdidas. El número 42 es importante."),
        )

        val DEFAULT_TEXT: String get() = SAMPLES.getValue("en")
    }
}
