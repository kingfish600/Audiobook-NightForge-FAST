package com.forge.nightforgefast.ui.queue

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.forge.nightforgefast.conversion.ConversionWorker

/**
 * Live state of one book's render job in WorkManager, or null when the book
 * has no job. `ENQUEUED` means queued (waiting for its turn, for charging, or
 * for a retry), `RUNNING` means it is the book being forged right now.
 */
@Composable
fun rememberWorkState(bookId: String?): WorkInfo.State? {
    if (bookId == null) return null
    val context = LocalContext.current
    val liveData = remember(bookId) {
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkLiveData(ConversionWorker.uniqueName(bookId))
    }
    val infos by liveData.observeAsState(emptyList())
    return infos.firstOrNull()?.state
}
