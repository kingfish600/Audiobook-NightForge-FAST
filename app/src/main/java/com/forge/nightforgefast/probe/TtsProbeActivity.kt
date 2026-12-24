package com.forge.nightforgefast.probe

import android.app.Activity
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Developer probe for the system TTS engine: binds to this app's own engine
 * through the public [TextToSpeech] API (explicit package = our package, so it
 * works for both the stable and the `.beta` app), synthesizes a two-sentence
 * test to a WAV file and shows the result on screen / in
 * `Android/data/<package>/files/probe/tts_result.txt`.
 *
 *   adb shell am start -n <package>/com.forge.nightforgefast.probe.TtsProbeActivity
 *
 * Not user-facing.
 */
class TtsProbeActivity : Activity() {

    private var tts: TextToSpeech? = null
    private val log = StringBuilder()
    private var view: TextView? = null

    private val outFile: File by lazy {
        File(getExternalFilesDir(null), "probe/tts_probe.wav").also { it.parentFile?.mkdirs() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this).apply {
            textSize = 13f
            setPadding(24, 24, 24, 24)
        }
        view = tv
        setContentView(ScrollView(this).apply { addView(tv) })

        val enginePackage = packageName
        line("engine package: $enginePackage")
        val listener = TextToSpeech.OnInitListener { status ->
            line("init status=$status")
            if (status != TextToSpeech.SUCCESS) {
                finish("RESULT FAIL init status=$status")
                return@OnInitListener
            }
            val t = tts ?: return@OnInitListener
            runCatching {
                line("defaultEngine=${t.defaultEngine}")
                line("engines=${t.engines?.map { it.name }}")
                val voices = t.voices
                line("voices: ${voices?.size ?: 0} -> ${voices?.map { it.name }?.sorted()}")
                val chosen = voices?.firstOrNull { it.name == "af_heart" } ?: voices?.firstOrNull()
                if (chosen != null) {
                    val r = t.setVoice(chosen)
                    line("setVoice(${chosen.name})=$r locale=${chosen.locale}")
                }
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        line("synth start $utteranceId")
                    }

                    override fun onDone(utteranceId: String?) {
                        line("synth done $utteranceId file=${outFile.isFile} bytes=${outFile.length()}")
                        finish("RESULT OK ${outFile.absolutePath} bytes=${outFile.length()}")
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        line("synth error $utteranceId")
                        finish("RESULT FAIL synthesis error")
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        line("synth error $utteranceId code=$errorCode")
                        finish("RESULT FAIL synthesis error $errorCode")
                    }
                })
                outFile.delete()
                val text = "The system text to speech engine is working. " +
                    "Every sentence should be easy to hear, with a short pause between them."
                val r = t.synthesizeToFile(text, null, outFile, "nightforge-probe")
                line("synthesizeToFile=$r")
                if (r != TextToSpeech.SUCCESS) finish("RESULT FAIL synthesizeToFile=$r")
            }.onFailure { e ->
                Log.e(TAG, "probe failed", e)
                finish("RESULT FAIL ${e.message ?: e.javaClass.simpleName}")
            }
        }
        tts = TextToSpeech(this, listener, enginePackage)
    }

    private fun line(s: String) {
        Log.i(TAG, s)
        log.appendLine(s)
        runOnUiThread { view?.text = log.toString() }
    }

    private fun finish(result: String) {
        line(result)
        runCatching { File(outFile.parentFile, "tts_result.txt").writeText(log.toString()) }
    }

    override fun onDestroy() {
        runCatching { tts?.shutdown() }
        tts = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "TtsProbe"
    }
}
