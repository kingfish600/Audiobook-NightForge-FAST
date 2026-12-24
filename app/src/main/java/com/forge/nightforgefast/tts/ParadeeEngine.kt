package com.forge.nightforgefast.tts

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.forge.nightforgefast.audio.PauseShaper
import com.forge.nightforgefast.audio.ProsodyShaper
import com.forge.nightforgefast.di.AppSettings
import com.forge.nightforgefast.g2p.Phonemizer
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.security.MessageDigest

/**
 * Offline speech engine backed by the bundled Paradee-8M-v1.3 int8 ONNX graph.
 *
 * The model is a single graph with eight voices and a fixed 24 kHz output:
 * `input_ids` int64 `[1, T]` (T <= 512) plus `speed` float `[1]` and `voice`
 * int64 `[1]`, and a `waveform` float `[1, samples]` output. The `voice` input
 * is optional: older single-voice graphs (v1.1) have no such input and the
 * engine simply does not feed it.
 *
 * Threading: the ONNX session is created once by [load] and shared. Inference is
 * serialized on an internal lock because a single [OrtSession] is not meant to
 * run concurrent calls from a render worker and a preview at the same time.
 */
class ParadeeEngine(
    context: Context,
    private val phonemizer: Phonemizer,
    private val settings: AppSettings,
) : SpeechEngine {

    private val assets = context.applicationContext.assets
    private val filesDir = context.applicationContext.filesDir

    private val lock = Any()

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var sessionOptions: OrtSession.SessionOptions? = null

    @Volatile
    private var config: ModelConfig? = null

    override val sampleRate: Int
        get() = config?.sampleRate ?: DEFAULT_SAMPLE_RATE

    override val isLoaded: Boolean
        get() = session != null

    override fun load(numThreads: Int): String? = synchronized(lock) {
        if (session != null) return null
        try {
            val modelConfig = readConfig()
            val modelFile = ensureModelFile()
            val environment = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions()
            try {
                options.setIntraOpNumThreads(numThreads.coerceAtLeast(1))
                options.setInterOpNumThreads(1)
                // The default CPU arena grows per input shape and never returns
                // memory to the OS, which balloons a long render. Off costs
                // ~15-20% speed on the dev host but keeps the footprint flat.
                options.setCPUArenaAllocator(false)
                session = environment.createSession(modelFile.absolutePath, options)
                sessionOptions = options
                config = modelConfig
            } catch (t: Throwable) {
                options.close()
                throw t
            }
            null
        } catch (t: Throwable) {
            Log.e(TAG, "Paradee load failed", t)
            friendlyLoadError(t)
        }
    }

    override fun synthesize(text: String, speed: Float, voice: Int, easeStart: Boolean): FloatArray? {
        if (text.isBlank() || !isLoaded) return null
        val modelConfig = config ?: return null
        val voiceIndex = voice.coerceIn(0, (modelConfig.voices.size - 1).coerceAtLeast(0))
        val phonemes = try {
            phonemizer.phonemize(text, ParadeeVoices.byIndex(voiceIndex).language)
        } catch (t: Throwable) {
            Log.e(TAG, "Phonemizer failed", t)
            return null
        }
        val sanitized = PhonemeIds.sanitize(phonemes, modelConfig.vocab)
        if (sanitized.isEmpty()) return null

        val chunks = TextChunker.chunk(sanitized, PhonemeIds.MAX_PHONEMES)
        if (chunks.isEmpty()) return null
        val clampedSpeed = if (speed.isFinite() && speed > 0f) speed else 1.0f

        val pieces = ArrayList<FloatArray>(chunks.size)
        for (chunk in chunks) {
            val audio = infer(PhonemeIds.encode(chunk, modelConfig.vocab), clampedSpeed, voiceIndex) ?: return null
            pieces.add(audio)
        }
        val utterance = join(pieces)
        // Sentence-start pitch easing (r/tts feedback): each model call restarts
        // with the same rising onset, so lower the first ~160 ms of a new
        // sentence and slide back to normal. 0 in Settings turns it off.
        val semitones = if (easeStart) settings.prosodySemitones.value else 0f
        val eased = if (semitones > 0f) {
            ProsodyShaper.easeStart(utterance, modelConfig.sampleRate, semitones)
        } else {
            utterance
        }
        // Pause normalisation (r/tts-inspired): trim the ~0.3 s lead-in and
        // ~0.5 s tail the model adds to every call, and end each utterance with
        // a pause sized to its punctuation (see PauseShaper).
        return if (settings.pauseShaping.value) {
            PauseShaper.shape(eased, modelConfig.sampleRate, text)
        } else {
            eased
        }
    }

    override fun release() {
        synchronized(lock) {
            try {
                session?.close()
            } catch (t: Throwable) {
                Log.w(TAG, "Closing Paradee session failed", t)
            }
            session = null
            try {
                sessionOptions?.close()
            } catch (t: Throwable) {
                Log.w(TAG, "Closing Paradee session options failed", t)
            }
            sessionOptions = null
            config = null
        }
        // OrtEnvironment is a process-wide singleton; never close it here.
    }

    // ---------------------------------------------------------------- inference

    private fun infer(ids: LongArray, speed: Float, voice: Int): FloatArray? = synchronized(lock) {
        val active = session ?: return null
        val environment = OrtEnvironment.getEnvironment()
        var inputIds: OnnxTensor? = null
        var speedTensor: OnnxTensor? = null
        var voiceTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            val idsTensor = OnnxTensor.createTensor(
                environment,
                LongBuffer.wrap(ids),
                longArrayOf(1, ids.size.toLong()),
            )
            inputIds = idsTensor
            val rateTensor = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(floatArrayOf(speed)),
                longArrayOf(1),
            )
            speedTensor = rateTensor
            val inputs = HashMap<String, OnnxTensor>(3)
            inputs[INPUT_IDS] = idsTensor
            inputs[INPUT_SPEED] = rateTensor
            if (INPUT_VOICE in active.inputNames) {
                val speakerTensor = OnnxTensor.createTensor(
                    environment,
                    LongBuffer.wrap(longArrayOf(voice.toLong())),
                    longArrayOf(1),
                )
                voiceTensor = speakerTensor
                inputs[INPUT_VOICE] = speakerTensor
            }
            result = active.run(inputs)
            val output = result.get(OUTPUT_WAVEFORM).orElse(null) ?: return null
            when (val value = output.value) {
                is Array<*> -> (value.getOrNull(0) as? FloatArray)?.copyOf()
                is FloatArray -> value.copyOf()
                else -> null
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Paradee inference failed", t)
            null
        } finally {
            inputIds?.close()
            speedTensor?.close()
            voiceTensor?.close()
            result?.close()
        }
    }

    /** Concatenates utterance chunks with a short pause so joins don't click. */
    private fun join(pieces: List<FloatArray>): FloatArray {
        if (pieces.size == 1) return pieces[0]
        val gap = (sampleRate * CHUNK_GAP_SECONDS).toInt()
        val total = pieces.sumOf { it.size } + gap * (pieces.size - 1)
        val out = FloatArray(total)
        var offset = 0
        for ((index, piece) in pieces.withIndex()) {
            if (index > 0) offset += gap
            piece.copyInto(out, offset)
            offset += piece.size
        }
        return out
    }

    // ------------------------------------------------------------ asset loading

    private fun readConfig(): ModelConfig {
        val text = assets.open(CONFIG_ASSET).bufferedReader().use { it.readText() }
        val json = JSONObject(text)
        val sampleRate = json.optInt("sample_rate", DEFAULT_SAMPLE_RATE)
            .takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE
        val vocabJson = json.optJSONObject("vocab")
            ?: throw IllegalArgumentException("Paradee config.json has no vocab")
        val vocab = HashMap<Char, Int>(vocabJson.length() * 2)
        val keys = vocabJson.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            // The model vocabulary is keyed by single code points; skip anything else.
            if (key.length != 1) continue
            val id = vocabJson.optInt(key, -1)
            if (id >= 0) vocab[key[0]] = id
        }
        if (vocab.isEmpty()) throw IllegalArgumentException("Paradee config.json vocab is empty")
        val voicesJson = json.optJSONArray("voices")
        val voices = if (voicesJson == null) emptyList() else
            (0 until voicesJson.length()).mapNotNull { i ->
                voicesJson.optString(i).takeIf { it.isNotBlank() }
            }
        return ModelConfig(sampleRate, vocab, voices.ifEmpty { listOf("af_heart") })
    }

    /**
     * Copies the model asset into `filesDir/paradee/` exactly once. Later loads
     * reuse it after a size + SHA-256 check against the sidecar written on copy,
     * so an app update with a new model replaces the cached file.
     */
    private fun ensureModelFile(): File {
        val dir = File(filesDir, ASSET_DIR)
        val target = File(dir, MODEL_FILE)
        val marker = File(dir, "$MODEL_FILE.sha256")
        if (target.isFile && target.length() > 0 && marker.isFile) {
            val expected = marker.readText().trim()
            if (expected.isNotEmpty() && expected == sha256(target)) return target
        }

        if (!dir.isDirectory && !dir.mkdirs()) {
            throw IOException("Could not create ${dir.absolutePath}")
        }
        val temp = File(dir, "$MODEL_FILE.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        assets.open(MODEL_ASSET).use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(IO_BUFFER)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
        val hash = digest.digest().toHex()
        if (target.exists() && !target.delete()) {
            throw IOException("Could not replace ${target.absolutePath}")
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        marker.writeText(hash)
        return target
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(IO_BUFFER)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xff
            out.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return out.toString()
    }

    private fun friendlyLoadError(t: Throwable): String = when (t) {
        is java.io.FileNotFoundException ->
            "Paradee model files are missing from the APK."
        is OutOfMemoryError ->
            "Not enough memory to load the Paradee voice."
        is SecurityException ->
            "Storage permission denied while preparing the Paradee voice."
        else ->
            "Could not load Paradee: ${t.message ?: t.javaClass.simpleName}"
    }

    private data class ModelConfig(
        val sampleRate: Int,
        val vocab: Map<Char, Int>,
        val voices: List<String>,
    )

    private companion object {
        const val TAG = "ParadeeEngine"
        const val ASSET_DIR = "paradee"
        const val MODEL_ASSET = "paradee/paradee_int8.onnx"
        const val CONFIG_ASSET = "paradee/config.json"
        const val MODEL_FILE = "paradee_int8.onnx"
        const val INPUT_IDS = "input_ids"
        const val INPUT_SPEED = "speed"
        const val INPUT_VOICE = "voice"
        const val OUTPUT_WAVEFORM = "waveform"
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val IO_BUFFER = 64 * 1024
        const val CHUNK_GAP_SECONDS = 0.04f
        const val HEX = "0123456789abcdef"
    }
}
