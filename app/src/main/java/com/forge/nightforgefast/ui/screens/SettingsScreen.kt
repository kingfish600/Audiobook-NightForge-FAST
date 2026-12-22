package com.forge.nightforgefast.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.forge.nightforgefast.di.LocalAppContainer

@Composable
fun SettingsScreen() {
    val container = LocalAppContainer.current
    val threads by container.settings.numThreads.collectAsState()
    val charging by container.settings.requireCharging.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Engine", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Paradee-8M-v1.3 - four English voices (af_heart, bf_isabella, am_puck, bm_fable), 24 kHz, bundled with the app (no download)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { container.engine.release() }) {
                    Text("Free engine memory")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Synthesis", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text("CPU threads: $threads")
                Text(
                    "2 threads is fastest on low-power tablets (measured 13.6× realtime vs 12.4× at 4); " +
                        "flagship phones can use 4–6. More threads past the sweet spot is slower, not faster.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = threads.toFloat(),
                    onValueChange = { container.settings.setNumThreads(it.toInt().coerceIn(1, 8)) },
                    valueRange = 1f..8f,
                    steps = 6,
                )

                val segLen by container.settings.segmentChars.collectAsState()
                Text("Segment length: $segLen chars")
                Text(
                    "Text synthesized per engine call. Longer segments can be more efficient per " +
                        "character; shorter ones stop sooner. Default 280.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = segLen.toFloat(),
                    onValueChange = { container.settings.setSegmentChars(it.toInt()) },
                    valueRange = 160f..720f,
                    steps = 13,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = charging, onCheckedChange = { container.settings.setRequireCharging(it) })
                    Spacer(Modifier.padding(start = 8.dp))
                    Text("Forge only while charging (pauses when unplugged)")
                }
                Spacer(Modifier.height(20.dp))
                Text("While forging, keep screen", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                val forgeScreen by container.settings.forgeScreen.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.FilterChip(
                        selected = forgeScreen == "off",
                        onClick = { container.settings.setForgeScreen("off") },
                        label = { Text("Off") },
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = if (forgeScreen == "off") MaterialTheme.colorScheme.onSurfaceVariant
                                         else MaterialTheme.colorScheme.onSurface,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (forgeScreen == "off") 1f else 0.6f),
                        ),
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    androidx.compose.material3.FilterChip(
                        selected = forgeScreen == "night",
                        onClick = { container.settings.setForgeScreen("night") },
                        label = { Text("🌙 Night forge") },
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = if (forgeScreen == "night") androidx.compose.ui.graphics.Color(0xFF33190A)
                                             else MaterialTheme.colorScheme.surface,
                            labelColor = if (forgeScreen == "night") androidx.compose.ui.graphics.Color(0xFFFF5A1F)
                                         else MaterialTheme.colorScheme.onSurface,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            2.dp, if (forgeScreen == "night") androidx.compose.ui.graphics.Color(0xFFFF5A1F)
                                  else MaterialTheme.colorScheme.outline,
                        ),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when (forgeScreen) {
                        "night" -> "Night forge: a black fullscreen view holds foreground status so performance clocks persist overnight. Set brightness low first."
                        else -> "Off: no screen handling — background runs may be clock-throttled by your device."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))
                val codec by container.settings.codec.collectAsState()
                Text("Audio format", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.FilterChip(
                        selected = codec == "opus",
                        onClick = { container.settings.setCodec("opus") },
                        label = { Text("Opus · .ogg") },
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = if (codec == "opus") androidx.compose.ui.graphics.Color(0xFF33190A)
                                             else MaterialTheme.colorScheme.surface,
                            labelColor = if (codec == "opus") androidx.compose.ui.graphics.Color(0xFFFFB59B)
                                         else MaterialTheme.colorScheme.onSurface,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, if (codec == "opus") androidx.compose.ui.graphics.Color(0xFFFF5A1F)
                                  else MaterialTheme.colorScheme.outline,
                        ),
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    androidx.compose.material3.FilterChip(
                        selected = codec == "aac",
                        onClick = { container.settings.setCodec("aac") },
                        label = { Text("AAC · .m4a") },
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = if (codec == "aac") androidx.compose.ui.graphics.Color(0xFF33190A)
                                             else MaterialTheme.colorScheme.surface,
                            labelColor = if (codec == "aac") androidx.compose.ui.graphics.Color(0xFFFFB59B)
                                         else MaterialTheme.colorScheme.onSurface,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, if (codec == "aac") androidx.compose.ui.graphics.Color(0xFFFF5A1F)
                                  else MaterialTheme.colorScheme.outline,
                        ),
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    androidx.compose.material3.FilterChip(
                        selected = codec == "wav",
                        onClick = { container.settings.setCodec("wav") },
                        label = { Text("WAV") },
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = if (codec == "wav") androidx.compose.ui.graphics.Color(0xFF33190A)
                                             else MaterialTheme.colorScheme.surface,
                            labelColor = if (codec == "wav") androidx.compose.ui.graphics.Color(0xFFFFB59B)
                                         else MaterialTheme.colorScheme.onSurface,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, if (codec == "wav") androidx.compose.ui.graphics.Color(0xFFFF5A1F)
                                  else MaterialTheme.colorScheme.outline,
                        ),
                    )
                }
                Text(
                    when (codec) {
                        "opus" -> "Opus: smaller files, great quality; supported by modern players. " +
                            "Non-standard sample rates are resampled automatically. Applies to future renders."
                        "wav" -> "WAV: uncompressed — maximum fidelity, enormous files. Best reserved for " +
                            "short content where quality matters more than storage."
                        else -> "AAC (.m4a): plays everywhere. Applies to future renders."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))
                val exportTree by container.settings.exportTreeUri.collectAsState()
                Text("Export folder", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                val exportCtx = androidx.compose.ui.platform.LocalContext.current
                val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
                ) { uri: android.net.Uri? ->
                    if (uri != null) {
                        runCatching {
                            exportCtx.contentResolver.takePersistableUriPermission(
                                uri,
                                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        }
                        container.settings.setExportTreeUri(uri.toString())
                    }
                }
                Text(
                    exportTree?.let { "Custom folder selected (chapters land in a sub-folder per book)." }
                        ?: "Default: Music/AudiobookForge in the shared music library.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                        Text(if (exportTree == null) "Choose a custom folder…" else "Change folder…")
                    }
                    if (exportTree != null) {
                        Spacer(Modifier.padding(start = 8.dp))
                        TextButton(onClick = { container.settings.setExportTreeUri(null) }) { Text("Use default") }
                    }
                }

                Spacer(Modifier.height(10.dp))
                val ctx = LocalContext.current
                val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                val exempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
                Text(
                    if (exempt) "Battery optimization: exempt ✓ — background renders keep full speed"
                    else "Battery optimization: ACTIVE — Android may throttle overnight renders heavily",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (exempt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                if (!exempt) {
                    TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    android.net.Uri.parse("package:${ctx.packageName}"),
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("Allow unrestricted background forging…") }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        val crashCtx = LocalContext.current
        val crashFile = remember { com.forge.nightforgefast.CrashRecorder.lastCrashFile(crashCtx) }
        if (crashFile != null) {
            OutlinedButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "Audiobook NightForge crash report")
                    putExtra(android.content.Intent.EXTRA_TEXT, runCatching { crashFile.readText() }.getOrDefault(""))
                }
                runCatching {
                    crashCtx.startActivity(
                        android.content.Intent.createChooser(send, "Share crash report")
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) {
                Text("Share crash report", color = MaterialTheme.colorScheme.error)
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "Audiobook NightForge ${com.forge.nightforgefast.BuildConfig.VERSION_NAME} — forges EPUB/TXT/PDF books into " +
                ".ogg/.m4a/.wav chapters fully offline using Paradee-8M-v1.3 (four English voices, 24 kHz). Forging runs as background work " +
                "and can be restricted to charging state so it never touches your battery.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
