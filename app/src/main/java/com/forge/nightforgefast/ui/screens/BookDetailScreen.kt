package com.forge.nightforgefast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import com.forge.nightforgefast.ui.components.ForgeChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.forge.nightforgefast.R
import com.forge.nightforgefast.conversion.ConversionState
import com.forge.nightforgefast.conversion.ConversionWorker
import com.forge.nightforgefast.data.model.Book
import com.forge.nightforgefast.data.model.ChapterStatus
import com.forge.nightforgefast.di.LocalAppContainer
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun BookDetailScreen(bookId: String?, onBackRequest: () -> Unit = {}) {
    // Registered inside the destination so it sits above NavHost's own back
    // handling: system back then asks the same "are you sure?" as the visible
    // arrow instead of popping straight to the library.
    androidx.activity.compose.BackHandler { onBackRequest() }
    val container = LocalAppContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val books by container.library.books.collectAsState()
    val book = books.firstOrNull { it.id == bookId }
    val conversion by container.conversion.state.collectAsState()
    val settings by container.settings.requireCharging.collectAsState()
    val exportTree by container.settings.exportTreeUri.collectAsState()

    if (book == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) { Text(stringResource(R.string.book_not_found)) }
        return
    }

    val running = (conversion as? ConversionState.Running)?.takeIf { it.bookId == book.id }
    val failed = conversion as? ConversionState.Failed
    val runningElsewhere = (conversion as? ConversionState.Running)?.takeIf { it.bookId != book.id }
    val workState = com.forge.nightforgefast.ui.queue.rememberWorkState(book.id)
    val queued = workState == androidx.work.WorkInfo.State.ENQUEUED
    // Human-readable export destination (chosen folder/<Book Title> or the
    // default Music folder), shown before the export buttons and in snackbars.
    val exportDest = remember(exportTree, book.id) {
        com.forge.nightforgefast.audio.BookExporter.destinationLabel(
            book.title,
            exportTree?.let { com.forge.nightforgefast.audio.BookExporter.treeRootName(context, it) },
        )
    }

    val snackbar = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    var pendingM4b by remember { mutableStateOf<java.io.File?>(null) }
    var m4bExporting by remember { mutableStateOf(false) }
    val m4bLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-m4b"),
    ) { uri ->
        val src = pendingM4b
        if (uri != null && src != null) {
            snackbarScope.launch {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { it.copyTo(out) }
                    } ?: error(context.getString(R.string.book_m4b_open_destination_failed))
                }.onSuccess {
                    val savedName = com.forge.nightforgefast.audio.BookExporter
                        .documentDisplayName(context, uri) ?: src.name
                    src.delete()
                    pendingM4b = null
                    snackbar.showSnackbar(context.getString(R.string.book_m4b_saved, savedName))
                }.onFailure { t ->
                    snackbar.showSnackbar(
                        context.getString(R.string.book_m4b_export_failed, t.message ?: t.javaClass.simpleName)
                    )
                }
            }
        } else {
            src?.delete()
            pendingM4b = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge)
                    if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))

                    // One bundled model, eight voices in four languages.
                    // English is the default; picking a language selects its first voice.
                    // Local state mirrors the book field: library.save() cannot
                    // trigger recomposition (the repository emits an equal list),
                    // so the chips must drive their own state like the speed slider.
                    var voice by remember(book.id) { mutableStateOf(book.voice) }
                    val selectedVoice = com.forge.nightforgefast.tts.ParadeeVoices.byName(voice)
                    // A run snapshots voice and speed when it starts, so letting
                    // them change mid-render would only mislead.
                    val voiceLocked = running != null
                    Text(stringResource(R.string.book_language_label), style = MaterialTheme.typography.bodyMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        com.forge.nightforgefast.g2p.SpeechLanguage.entries.forEach { lang ->
                            ForgeChip(
                                selected = selectedVoice.language == lang,
                                enabled = !voiceLocked,
                                onClick = {
                                    voice = com.forge.nightforgefast.tts.ParadeeVoices
                                        .defaultFor(lang).name
                                    book.voice = voice
                                    container.library.save(book)
                                },
                                label = lang.nativeName,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.book_voice_label), style = MaterialTheme.typography.bodyMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        com.forge.nightforgefast.tts.ParadeeVoices
                            .forLanguage(selectedVoice.language)
                            .forEach { v ->
                                ForgeChip(
                                    selected = voice == v.name,
                                    enabled = !voiceLocked,
                                    onClick = {
                                        voice = v.name
                                        book.voice = voice
                                        container.library.save(book)
                                    },
                                    label = v.name,
                                )
                            }
                    }
                    if (voiceLocked) {
                        Text(
                            stringResource(R.string.book_voice_locked),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        stringResource(
                            R.string.book_voice_summary,
                            stringResource(selectedVoice.labelRes),
                            selectedVoice.language.nativeName,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(6.dp))
                    var previewBusy by remember { mutableStateOf(false) }
                    OutlinedButton(
                        enabled = !previewBusy,
                        onClick = {
                            previewBusy = true
                            snackbarScope.launch {
                                val err = container.previewVoice(book)
                                previewBusy = false
                                if (err != null) snackbar.showSnackbar(err)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Text(
                            if (previewBusy) stringResource(R.string.book_preview_busy)
                            else stringResource(R.string.book_preview_button)
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    var speed by remember(book.id) { mutableFloatStateOf(book.speed) }
                    Text(stringResource(R.string.book_speed_label, speed), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        enabled = !voiceLocked,
                        value = speed,
                        onValueChange = {
                            speed = it
                            book.speed = it // live write-through so any recomposition agrees
                        },
                        onValueChangeFinished = { container.library.save(book) },
                        valueRange = 0.5f..2.0f,
                    )

                    // ---- live listening: synthesize and play without forging ----
                    Spacer(Modifier.height(10.dp))
                    val listenUi by container.realtime.ui.collectAsState()
                    val listeningThisBook = listenUi.visible && listenUi.bookId == book.id
                    Text(stringResource(R.string.listen_title), style = MaterialTheme.typography.bodyMedium)
                    if (listeningThisBook) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(
                                R.string.listen_chapter_line,
                                listenUi.chapterIndex + 1,
                                listenUi.chapterCount,
                            ) + " · " + listenUi.chapterTitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                        )
                        Text(
                            stringResource(
                                R.string.listen_position,
                                listenUi.sentenceIndex + 1,
                                listenUi.sentenceCount,
                                fmtDur(listenUi.elapsedMs),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { container.realtime.skipChapter(-1) }) {
                                Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.listen_prev_chapter))
                            }
                            IconButton(onClick = { container.realtime.skipSentence(-1) }) {
                                Icon(Icons.Filled.FastRewind, contentDescription = stringResource(R.string.listen_prev_sentence))
                            }
                            FilledIconButton(onClick = { container.realtime.toggle() }) {
                                Icon(
                                    if (listenUi.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = stringResource(
                                        if (listenUi.playing) R.string.listen_pause else R.string.listen_play
                                    ),
                                )
                            }
                            IconButton(onClick = { container.realtime.skipSentence(1) }) {
                                Icon(Icons.Filled.FastForward, contentDescription = stringResource(R.string.listen_next_sentence))
                            }
                            IconButton(onClick = { container.realtime.skipChapter(1) }) {
                                Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.listen_next_chapter))
                            }
                        }
                        // Read-along: the chapter text, following the sentence
                        // that is actually being heard (tap a line to jump).
                        var readAlong by rememberSaveable { mutableStateOf(false) }
                        TextButton(onClick = { readAlong = !readAlong }) {
                            Text(
                                stringResource(
                                    if (readAlong) R.string.listen_hide_text else R.string.listen_read_along
                                )
                            )
                        }
                        if (readAlong) {
                            val chapterText = book.chapters.getOrNull(listenUi.chapterIndex)?.text.orEmpty()
                            val spans = remember(chapterText) {
                                com.forge.nightforgefast.playback.sentenceSpans(chapterText)
                            }
                            val readState = rememberLazyListState()
                            LaunchedEffect(listenUi.sentenceIndex, spans.size) {
                                if (spans.isNotEmpty()) {
                                    readState.animateScrollToItem(
                                        listenUi.sentenceIndex.coerceIn(0, spans.lastIndex)
                                    )
                                }
                            }
                            LazyColumn(
                                state = readState,
                                modifier = Modifier.fillMaxWidth().height(300.dp),
                            ) {
                                itemsIndexed(spans) { i, span ->
                                    val current = i == listenUi.sentenceIndex
                                    Text(
                                        span.text,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (current) MaterialTheme.colorScheme.primaryContainer
                                                else androidx.compose.ui.graphics.Color.Transparent
                                            )
                                            .clickable { container.realtime.seekTo(listenUi.chapterIndex, i) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = if (current) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                        TextButton(onClick = { container.realtime.stop() }) {
                            Text(stringResource(R.string.listen_stop))
                        }
                    } else {
                        val resumable = book.resumeCharOffset > 0 || book.resumeChapter > 0 || book.resumeMs > 0
                        Button(
                            onClick = { container.realtime.playBook(book) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.Headphones, contentDescription = null)
                            Text(
                                if (resumable) {
                                    stringResource(
                                        R.string.listen_resume,
                                        book.resumeChapter + 1,
                                        fmtDur(book.resumeMs),
                                    )
                                } else {
                                    stringResource(R.string.listen_now)
                                }
                            )
                        }
                        if (resumable) {
                            TextButton(onClick = { container.realtime.playBook(book, 0, 0) }) {
                                Text(stringResource(R.string.listen_start_over))
                            }
                        }
                    }

                    Text(
                        stringResource(R.string.book_forging_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(12.dp))
                    failed?.let {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(stringResource(R.string.book_forge_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
                                Text(it.message, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { container.conversion.idle() }) { Text(stringResource(R.string.action_dismiss)) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    val notifsEnabled = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
                    if (!notifsEnabled) {
                        Text(
                            stringResource(R.string.book_notifications_off),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    when {
                        running != null && running.chapterIndex < 0 -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LinearProgressIndicator(
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(stringResource(R.string.forge_starting_engine), style = MaterialTheme.typography.bodySmall)
                            }
                            Button(
                                onClick = {
                                    ConversionWorker.cancel(context, book.id, container.conversion)
                                    container.conversion.markUiStopped()
                                    snackbarScope.launch { snackbar.showSnackbar(context.getString(R.string.book_stopping_snackbar)) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Pause, contentDescription = stringResource(R.string.book_stop_cd))
                                Text(stringResource(R.string.book_stop_button))
                            }
                        }
                        running != null -> {
                            LinearProgressIndicator(
                                progress = { running.overallFraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(
                                    R.string.book_progress_detail,
                                    running.chapterTitle,
                                    running.chaptersDone,
                                    running.chaptersTotal,
                                    running.lastChunkRtf,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Button(
                                onClick = {
                                    ConversionWorker.cancel(context, book.id, container.conversion)
                                    container.conversion.markUiStopped()
                                    snackbarScope.launch { snackbar.showSnackbar(context.getString(R.string.book_stopping_snackbar)) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Pause, contentDescription = stringResource(R.string.book_stop_cd))
                                Text(stringResource(R.string.book_stop_forging_button))
                            }
                        }
                        else -> {
                            val bookComplete = book.chapters.isNotEmpty() &&
                                book.chapters.all { it.status == com.forge.nightforgefast.data.model.ChapterStatus.DONE }
                            if (queued) {
                                Text(
                                    stringResource(R.string.queue_waiting),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        ConversionWorker.cancel(context, book.id, container.conversion)
                                        snackbarScope.launch {
                                            snackbar.showSnackbar(context.getString(R.string.queue_removed_snackbar))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.queue_remove)) }
                                Spacer(Modifier.height(8.dp))
                            }
                            Button(
                                enabled = !bookComplete && !queued,
                                onClick = {
                                    ConversionWorker.enqueue(context, bookId!!, requireCharging = settings)
                                if (container.settings.forgeScreen.value == "night") {
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent(
                                                context,
                                                com.forge.nightforgefast.ui.ForgeNightActivity::class.java,
                                            ).putExtra("bookId", bookId)
                                        )
                                    }
                                }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.book_start_cd))
                                Text(
                                    when {
                                        bookComplete -> stringResource(R.string.book_all_chapters_forged)
                                        queued -> stringResource(R.string.queue_badge)
                                        runningElsewhere != null -> stringResource(R.string.book_queue_audiobook)
                                        book.doneCount > 0 -> stringResource(R.string.book_continue_forging)
                                        else -> stringResource(R.string.book_forge_audiobook)
                                    }
                                )
                            }
                            if (book.doneCount > 0) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    stringResource(R.string.book_export_dest, exportDest),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        snackbarScope.launch {
                                            val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                com.forge.nightforgefast.audio.BookExporter.export(
                                                    book,
                                                    container.library.audioDir(book.id),
                                                    context,
                                                    container.settings.exportTreeUri.value,
                                                )
                                            }
                                            snackbar.showSnackbar(
                                                if (count > 0) context.getString(R.string.book_exported_chapters, count, exportDest)
                                                else context.getString(R.string.book_nothing_exported)
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        stringResource(
                                            if (exportTree != null) R.string.book_export_chapters_button_custom
                                            else R.string.book_export_chapters_button,
                                            book.doneCount,
                                        )
                                    )
                                }

                                Spacer(Modifier.height(8.dp))
                                if (!com.forge.nightforgefast.audio.M4bExporter.requiresAac(book)) {
                                    OutlinedButton(
                                        enabled = !m4bExporting,
                                        onClick = {
                                            if (m4bExporting) return@OutlinedButton // impatient taps become no-ops
                                            m4bExporting = true
                                            snackbarScope.launch {
                                                try {
                                                    val safeTitle = book.title
                                                        .replace(Regex("[\\\\/:*?\"<>|\u0000-\u001F]"), "_")
                                                        .trim().ifEmpty { context.getString(R.string.book_m4b_default_filename) }
                                                    val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                        runCatching {
                                                            val stamp = System.currentTimeMillis()
                                                            val tmp = java.io.File(context.cacheDir, "$safeTitle-$stamp.m4b")
                                                            com.forge.nightforgefast.audio.M4bExporter.export(
                                                                book,
                                                                container.library.audioDir(book.id),
                                                                tmp,
                                                                appleChapters = container.settings.appleChapters.value,
                                                            ).also { check(it.file.exists()) { context.getString(R.string.book_m4b_no_file_error) } }
                                                        }.getOrElse { t ->
                                                            android.util.Log.e("NightForge", "m4b export failed", t)
                                                            error(
                                                                context.getString(
                                                                    R.string.book_m4b_export_failed,
                                                                    t.message ?: t.javaClass.simpleName,
                                                                )
                                                            )
                                                        }
                                                    }
                                                    val suffix = if (res.chapters < book.chapters.size)
                                                        ".Part${res.chapters}of${book.chapters.size}.m4b" else ".m4b"
                                                    val exportName = "$safeTitle$suffix"
                                                    val summary =
                                                        if (res.chapters < book.chapters.size)
                                                            context.getString(
                                                                R.string.book_m4b_partial_summary,
                                                                res.chapters,
                                                                book.chapters.size,
                                                                res.anatomy,
                                                            )
                                                        else
                                                            context.getString(
                                                                R.string.book_m4b_full_summary,
                                                                res.chapters,
                                                                res.anatomy,
                                                            )
                                                    val tree = container.settings.exportTreeUri.value
                                                    // Both export modes are automatic: the chosen
                                                    // folder, or the default Music folder next to
                                                    // the chapters. No save dialog unless the write
                                                    // fails (e.g. revoked SAF grant, provider that
                                                    // rejects .m4b), in which case fall back to the
                                                    // system picker so the user still gets the file.
                                                    val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                        if (tree != null) {
                                                            com.forge.nightforgefast.audio.BookExporter.exportSingleFileToTree(
                                                                book.title, res.file, context, tree, exportName,
                                                            )
                                                        } else {
                                                            com.forge.nightforgefast.audio.BookExporter.exportSingleFileToMediaStore(
                                                                book.title, res.file, context, exportName,
                                                            )
                                                        }
                                                    }
                                                    if (saved) {
                                                        res.file.delete()
                                                        pendingM4b = null
                                                        snackbar.showSnackbar(
                                                            context.getString(
                                                                R.string.book_m4b_saved,
                                                                "$exportDest/$exportName",
                                                            )
                                                        )
                                                    } else {
                                                        pendingM4b = res.file
                                                        m4bLauncher.launch(exportName)
                                                        snackbar.showSnackbar(summary)
                                                    }
                                                } catch (t: Throwable) {
                                                    snackbar.showSnackbar(t.message ?: t.javaClass.simpleName)
                                                } finally {
                                                    m4bExporting = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null)
                                        Text(
                                            when {
                                                m4bExporting -> stringResource(R.string.book_m4b_forging)
                                                book.doneCount >= book.chapters.size ->
                                                    stringResource(R.string.book_m4b_export_full)
                                                else ->
                                                    stringResource(
                                                        R.string.book_m4b_export_partial,
                                                        book.doneCount,
                                                        book.chapters.size,
                                                    )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        items(book.chapters, key = { it.index }) { ch ->
            val renderPct = (conversion as? ConversionState.Running)
                ?.takeIf { it.bookId == book.id && it.chapterIndex == ch.index }
                ?.let { r -> r.charsDoneInChapter.toFloat() / r.charsTotalInChapter.coerceAtLeast(1) }
            ChapterRow(book, ch, renderPct = renderPct, onTap = {
                if (ch.status == ChapterStatus.DONE && ch.audioFile != null) {
                    container.player.playBook(book, ch.index)
                } else if (ch.status == ChapterStatus.FAILED) {
                    snackbarScope.launch { snackbar.showSnackbar(context.getString(R.string.chapter_failed_snackbar)) }
                } else if (ch.status == ChapterStatus.RENDERING) {
                    snackbarScope.launch { snackbar.showSnackbar(context.getString(R.string.chapter_forging_now_snackbar, ch.title)) }
                } else {
                    snackbarScope.launch { snackbar.showSnackbar(context.getString(R.string.chapter_not_forged_snackbar)) }
                }
            })
        }
        item { Spacer(Modifier.height(90.dp)) }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun ChapterRow(
    book: Book,
    chapter: com.forge.nightforgefast.data.model.Chapter,
    renderPct: Float? = null,
    onTap: () -> Unit,
) {
    val audioExists = chapter.audioFile?.let {
        File(LocalAppContainer.current.library.audioDir(book.id), it).isFile()
    } == true
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(vertical = 6.dp, horizontal = 4.dp),
    ) {
        when {
            chapter.status == ChapterStatus.DONE ->
                Icon(Icons.Filled.CheckCircle, contentDescription = stringResource(R.string.chapter_cd_done), tint = MaterialTheme.colorScheme.primary)
            chapter.status == ChapterStatus.FAILED ->
                Icon(Icons.Filled.Error, contentDescription = stringResource(R.string.chapter_cd_failed), tint = MaterialTheme.colorScheme.error)
            chapter.status == ChapterStatus.RENDERING && renderPct != null ->
                androidx.compose.material3.CircularProgressIndicator(
                    progress = { renderPct },
                    modifier = Modifier.width(20.dp).height(20.dp),
                    strokeWidth = 2.5.dp,
                )
            chapter.status == ChapterStatus.RENDERING ->
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.width(20.dp).height(20.dp),
                    strokeWidth = 2.5.dp,
                )
            else ->
                Icon(Icons.Filled.RadioButtonUnchecked, contentDescription = stringResource(R.string.chapter_cd_pending), tint = MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(chapter.title, maxLines = 1)
            Text(
                when {
                    chapter.durationMs > 0 -> fmtDur(chapter.durationMs)
                    chapter.status == ChapterStatus.RENDERING && renderPct != null ->
                        stringResource(R.string.chapter_forging_progress, (renderPct * 100).toInt())
                    chapter.status == ChapterStatus.RENDERING -> stringResource(R.string.chapter_forging)
                    chapter.status == ChapterStatus.PENDING -> stringResource(R.string.chapter_chars, chapter.charCount)
                    else -> stringResource(chapterStatusLabel(chapter.status))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (chapter.status == ChapterStatus.DONE && audioExists) {
            Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.chapter_play_cd), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun fmtDur(ms: Long): String {
    val totalSec = ms / 1000
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

/** Lower-case status label shown under a chapter title. */
private fun chapterStatusLabel(status: ChapterStatus): Int = when (status) {
    ChapterStatus.PENDING -> R.string.chapter_status_pending
    ChapterStatus.RENDERING -> R.string.chapter_status_rendering
    ChapterStatus.DONE -> R.string.chapter_status_done
    ChapterStatus.FAILED -> R.string.chapter_status_failed
}
