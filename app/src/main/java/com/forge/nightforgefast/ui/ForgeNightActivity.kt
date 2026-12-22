package com.forge.nightforgefast.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.forge.nightforgefast.ForgeApp
import com.forge.nightforgefast.R
import com.forge.nightforgefast.conversion.ConversionState

/**
 * Night Forge: a pitch-black, zero-brightness fullscreen activity that stays
 * RESUMED for the duration of a render. OEM governors grant big-core access
 * to the frontmost app and revoke it from everyone else — wake locks, thread
 * priorities, and Game Space all failed to override that. Being the foreground
 * app is the one lever they cannot discriminate against.
 *
 * Launched by BookDetail when a render starts with "keep screen awake" enabled.
 * Exits itself the moment the conversion leaves Running state.
 */
class ForgeNightActivity : ComponentActivity() {

    /** Applies the saved interface language to this activity's resources. */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.forge.nightforgefast.di.LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Small positive floor: 0 asks the system for default brightness and
        // renders OLED pixels fully off (invisible text). 0.01 stays faint.
        window.attributes.screenBrightness = 0.01f

        setContent {
            // Standalone activity: no CompositionLocal provider here — reach
            // the app graph through the Application instance instead.
            val container = (application as ForgeApp).container
            val state by container.conversion.state.collectAsState()

            val wantedBook = intent.getStringExtra("bookId")
            var sawRunning = false
            // Patience timer keyed ON STATE CHANGES: any progress re-arms it,
            // so slow engine loads and resumes can't outlive our wait. Only
            // 30s of total silence closes the screen.
            LaunchedEffect(state) {
                when {
                    state is ConversionState.Running -> sawRunning = true
                    state is ConversionState.Failed &&
                        (wantedBook == null || (state as ConversionState.Failed).bookId == wantedBook) -> finish()
                    state !is ConversionState.Running && sawRunning -> finish()
                }
                kotlinx.coroutines.delay(30_000)
                if (!sawRunning) finish()
            }

            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(
                    background = Color.Black,
                    surface = Color.Black,
                )
            ) {
                Surface(Modifier.fillMaxSize().background(Color.Black), color = Color.Black) {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("🌙", color = Color(0xFF1A1A1A), style = MaterialTheme.typography.displayMedium)
                        Spacer(Modifier.height(16.dp))
                        val s = state
                        if (s is ConversionState.Running) {
                            Text(
                                s.bookTitle,
                                color = Color(0xFF8F886B),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                stringResource(
                                    R.string.night_rtf_progress,
                                    s.lastChunkRtf,
                                    s.overallFraction * 100,
                                ),
                                color = Color(0xFFCFC49A),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                stringResource(
                                    R.string.night_chapter_progress,
                                    s.chaptersDone + 1,
                                    s.chaptersTotal,
                                    s.chapterTitle,
                                ),
                                color = Color(0xFF6E6852),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.night_forging_hint),
                                color = Color(0xFF55503E),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            Text(stringResource(R.string.night_finishing), color = Color(0xFF222222), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
