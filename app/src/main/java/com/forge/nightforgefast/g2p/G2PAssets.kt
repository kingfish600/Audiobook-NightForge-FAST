package com.forge.nightforgefast.g2p

import android.content.Context
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStreamReader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Reads the G2P assets shipped in `assets/g2p/`:
 *
 * - `lexicon.tsv`: misaki's US gold + silver lexicon and Paradee's English
 *   word list, one `<tier>\t<word>\t<value>` per line (see
 *   `scripts/g2p/build_assets.py`). Plain text, not gzipped: the Android asset
 *   merger silently decompresses `.gz` assets;
 * - `oov.json`: the OOV model's input/output vocabularies;
 * - `multilingual.tsv`: Paradee's Hindi/French/Spanish word lists, context
 *   entries and number tables;
 * - `g2p.onnx`: the Paradee OOV G2P model.
 */
internal class G2PAssets(private val context: Context) {

    fun loadLexicon(): MisakiLexicon {
        val gold = HashMap<String, LexValue>(128 * 1024)
        val silver = HashMap<String, LexValue>(128 * 1024)
        val paradee = HashMap<String, LexValue>(32 * 1024)
        openText("g2p/lexicon.tsv").useLines { lines ->
            for (line in lines) {
                if (line.isEmpty()) continue
                val first = line.indexOf('\t')
                val second = line.indexOf('\t', first + 1)
                if (first < 0 || second < 0) continue
                val tier = line.substring(0, first)
                val word = line.substring(first + 1, second)
                val value = decodeValue(line.substring(second + 1))
                when (tier) {
                    "g" -> gold[word] = value
                    "s" -> silver[word] = value
                    "p" -> paradee[word] = value
                }
            }
        }
        return MisakiLexicon(gold, silver, paradee)
    }

    fun loadOovVocab(): Pair<List<String>, List<String>> {
        val text = openText("g2p/oov.json").use { it.readText() }
        val root = Json.parseToJsonElement(text).jsonObject
        val ins = root.getValue("in").jsonArray.map { it.jsonPrimitive.content }
        val outs = root.getValue("out").jsonArray.map { it.jsonPrimitive.content }
        return ins to outs
    }

    /** Hindi/French/Spanish lexicons and number tables, keyed by Paradee model code. */
    fun loadMultilingual(): Map<String, MultilingualLexicon> {
        val words = mutableMapOf<String, MutableMap<String, String>>()
        val context = mutableMapOf<String, MutableMap<String, String>>()
        val numbers = mutableMapOf<String, MutableMap<String, String>>()
        openText("g2p/multilingual.tsv").useLines { lines ->
            for (line in lines) {
                if (line.isEmpty()) continue
                val parts = line.split('\t')
                when (parts[0]) {
                    "w" -> words.getOrPut(parts[1]) { HashMap() }[parts[2]] = parts[3]
                    "c" -> context.getOrPut(parts[1]) { HashMap() }["${parts[2]}\t${parts[3]}\t${parts[4]}"] = parts[5]
                    "n" -> numbers.getOrPut(parts[1]) { HashMap() }[parts[2]] = parts[3]
                }
            }
        }
        return (words.keys + context.keys + numbers.keys).associateWith { lang ->
            MultilingualLexicon(
                words = words[lang] ?: emptyMap(),
                context = context[lang] ?: emptyMap(),
                numbers = numbers[lang] ?: emptyMap(),
            )
        }
    }

    fun openOnnx(): java.io.InputStream = context.assets.open("g2p/g2p.onnx")

    private fun openText(path: String): BufferedReader =
        BufferedReader(InputStreamReader(context.assets.open(path), Charsets.UTF_8))

    private fun decodeValue(raw: String): LexValue = when {
        raw == "~" -> LexValue.Plain(null)
        raw.startsWith("!") -> LexValue.ByTag(
            raw.substring(1).split('|').associate { entry ->
                val eq = entry.indexOf('=')
                val tag = entry.substring(0, eq)
                val ps = entry.substring(eq + 1)
                tag to if (ps.isEmpty()) null else ps
            }
        )
        else -> LexValue.Plain(raw)
    }
}
