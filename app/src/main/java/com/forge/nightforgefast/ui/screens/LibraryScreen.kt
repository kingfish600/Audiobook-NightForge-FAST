package com.forge.nightforgefast.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.forge.nightforgefast.R
import com.forge.nightforgefast.data.LibraryRepository
import com.forge.nightforgefast.data.model.Book
import com.forge.nightforgefast.di.LocalAppContainer
import com.forge.nightforgefast.ui.queue.rememberWorkState
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(onOpenBook: (String) -> Unit) {
    val container = LocalAppContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val books by container.library.books.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingDelete by remember { androidx.compose.runtime.mutableStateOf<com.forge.nightforgefast.data.model.Book?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                when (val r = container.library.import(uri)) {
                    // Open the new book's page straight away: the voice choice
                    // and the "Forge audiobook" button are there, so nobody is
                    // left staring at a 0/N card waiting for something to happen.
                    is LibraryRepository.ImportResult.Success -> onOpenBook(r.book.id)
                    is LibraryRepository.ImportResult.Error -> snackbar.showSnackbar(r.message)
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    importLauncher.launch(
                        arrayOf(
                            "application/epub+zip", "text/plain", "text/markdown", "text/x-markdown",
                            "application/pdf", "application/octet-stream",
                        )
                    )
                },
                icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.library_add_book_cd)) },
                text = { Text(stringResource(R.string.library_import_cta)) },
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (books.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.library_empty_title), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.library_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(books, key = { it.id }) { book ->
                BookCard(
                    book,
                    queued = rememberWorkState(book.id) == androidx.work.WorkInfo.State.ENQUEUED,
                    onClick = { onOpenBook(book.id) },
                    onDelete = { pendingDelete = book },
                )
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
    }

    pendingDelete?.let { doomed ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.library_delete_dialog_title)) },
            text = {
                Text(stringResource(R.string.library_delete_dialog_body, doomed.title))
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val book = doomed
                    pendingDelete = null
                    scope.launch {
                        // Cancel any active render first, then delete. A tombstone
                        // marker blocks late writes from the dying worker, and a
                        // delayed sweep catches anything it recreated mid-teardown.
                        androidx.work.WorkManager.getInstance(context)
                            .cancelUniqueWork(com.forge.nightforgefast.conversion.ConversionWorker.uniqueName(book.id))
                        val st = container.conversion.state.value
                        if (st is com.forge.nightforgefast.conversion.ConversionState.Running && st.bookId == book.id) {
                            container.conversion.markUiStopped()
                        }
                        if (container.player.ui.value.bookId == book.id) container.player.stopAll()
                        container.library.deleteBook(book.id)
                        kotlinx.coroutines.delay(2_000)          // let the worker finish dying…
                        container.library.deleteBook(book.id)    // …then sweep any zombie files
                        snackbar.showSnackbar(context.getString(R.string.library_deleted_snackbar, book.title))
                    }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun BookCard(book: Book, queued: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                if (book.author.isNotBlank()) {
                    Text(book.author, style = MaterialTheme.typography.bodySmall)
                }
                if (queued) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.queue_badge),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (book.doneCount == 0 && book.chapters.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.library_card_tap_to_forge),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { if (book.chapters.isEmpty()) 0f else book.doneCount.toFloat() / book.chapters.size },
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(R.string.library_chapter_progress, book.doneCount, book.chapters.size),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            androidx.compose.material3.IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.library_delete_book_cd), tint = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.width(6.dp))
        }
    }
}
