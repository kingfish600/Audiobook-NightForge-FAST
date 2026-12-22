package com.forge.nightforgefast.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.forge.nightforgefast.R
import com.forge.nightforgefast.di.LocalAppContainer
import com.forge.nightforgefast.ui.screens.BookDetailScreen
import com.forge.nightforgefast.ui.screens.LibraryScreen
import com.forge.nightforgefast.ui.screens.SettingsScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgeRoot() {
    val nav = rememberNavController()
    val container = LocalAppContainer.current
    val playerUi by container.player.ui.collectAsState()
    val listenUi by container.realtime.ui.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                navigationIcon = {
                    Icon(
                        Icons.Filled.MenuBook,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                },
                actions = {
                    IconButton(onClick = { nav.navigate("settings") }) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.action_settings))
                    }
                },
            )
        },
        bottomBar = {
            if (listenUi.visible) {
                ListenBar(
                    ui = listenUi,
                    onToggle = { container.realtime.toggle() },
                    onStop = { container.realtime.stop() },
                )
            } else if (playerUi.visible) {
                MiniPlayer(playerUi)
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "library",
            modifier = Modifier.padding(padding),
        ) {
            composable("library") {
                LibraryScreen(onOpenBook = { id -> nav.navigate("book/$id") })
            }
            composable(
                route = "book/{bookId}",
                arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
            ) { entry ->
                BookDetailScreen(bookId = entry.arguments?.getString("bookId"))
            }
            composable("settings") { SettingsScreen() }
        }
    }
}
