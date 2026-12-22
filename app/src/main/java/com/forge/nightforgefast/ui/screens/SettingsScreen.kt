package com.forge.nightforgefast.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.forge.nightforgefast.R
import com.forge.nightforgefast.di.LocalAppContainer
import com.forge.nightforgefast.di.UiLanguage

@Composable
fun SettingsScreen() {
    val container = LocalAppContainer.current
    val threads by container.settings.numThreads.collectAsState()
    val charging by container.settings.requireCharging.collectAsState()
    val uiLanguage by container.settings.uiLanguage.collectAsState()
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.settings_language_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UiLanguage.entries.forEach { entry ->
                        FilterChip(
                            selected = uiLanguage == entry,
                            onClick = {
                                container.settings.setUiLanguage(entry)
                                (context as? android.app.Activity)?.recreate()
                            },
                            label = { Text(if (entry == UiLanguage.SYSTEM) stringResource(R.string.settings_language_system) else entry.nativeName) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.settings_language_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.settings_engine_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.settings_engine_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { container.engine.release() }) {
                    Text(stringResource(R.string.settings_release_engine))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.settings_synthesis_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.settings_threads_label, threads))
                Text(
                    stringResource(R.string.settings_threads_description),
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
                Text(stringResource(R.string.settings_segment_label, segLen))
                Text(
                    stringResource(R.string.settings_segment_description),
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
                    Text(stringResource(R.string.settings_require_charging))
                }
                Spacer(Modifier.height(20.dp))
                Text(stringResource(R.string.settings_forge_screen_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                val forgeScreen by container.settings.forgeScreen.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.FilterChip(
                        selected = forgeScreen == "off",
                        onClick = { container.settings.setForgeScreen("off") },
                        label = { Text(stringResource(R.string.settings_forge_screen_off)) },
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
                        label = { Text(stringResource(R.string.settings_forge_screen_night)) },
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
                        "night" -> stringResource(R.string.settings_forge_screen_night_desc)
                        else -> stringResource(R.string.settings_forge_screen_off_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))
                val codec by container.settings.codec.collectAsState()
                Text(stringResource(R.string.settings_audio_format_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.FilterChip(
                        selected = codec == "opus",
                        onClick = { container.settings.setCodec("opus") },
                        label = { Text(stringResource(R.string.settings_codec_opus)) },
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
                        label = { Text(stringResource(R.string.settings_codec_aac)) },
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
                        label = { Text(stringResource(R.string.settings_codec_wav)) },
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
                        "opus" -> stringResource(R.string.settings_codec_opus_desc)
                        "wav" -> stringResource(R.string.settings_codec_wav_desc)
                        else -> stringResource(R.string.settings_codec_aac_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))
                val exportTree by container.settings.exportTreeUri.collectAsState()
                Text(stringResource(R.string.settings_export_folder_title), style = MaterialTheme.typography.titleSmall)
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
                    stringResource(
                        if (exportTree != null) R.string.settings_export_folder_custom
                        else R.string.settings_export_folder_default
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                        Text(stringResource(if (exportTree == null) R.string.settings_choose_folder else R.string.settings_change_folder))
                    }
                    if (exportTree != null) {
                        Spacer(Modifier.padding(start = 8.dp))
                        TextButton(onClick = { container.settings.setExportTreeUri(null) }) { Text(stringResource(R.string.settings_use_default_folder)) }
                    }
                }

                Spacer(Modifier.height(10.dp))
                val ctx = LocalContext.current
                val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                val exempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
                Text(
                    stringResource(if (exempt) R.string.settings_battery_exempt else R.string.settings_battery_active),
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
                    }) { Text(stringResource(R.string.settings_allow_background)) }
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
                    putExtra(android.content.Intent.EXTRA_SUBJECT, crashCtx.getString(R.string.settings_crash_subject))
                    putExtra(android.content.Intent.EXTRA_TEXT, runCatching { crashFile.readText() }.getOrDefault(""))
                }
                runCatching {
                    crashCtx.startActivity(
                        android.content.Intent.createChooser(send, crashCtx.getString(R.string.settings_share_crash))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) {
                Text(stringResource(R.string.settings_share_crash), color = MaterialTheme.colorScheme.error)
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.settings_about, com.forge.nightforgefast.BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
