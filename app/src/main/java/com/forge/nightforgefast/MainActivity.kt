package com.forge.nightforgefast

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import com.forge.nightforgefast.di.LocalAppContainer
import com.forge.nightforgefast.ui.ForgeRoot
import com.forge.nightforgefast.ui.theme.ForgeTheme

class MainActivity : ComponentActivity() {

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Applies the saved interface language to this activity's resources. */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.forge.nightforgefast.di.LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val container = (application as ForgeApp).container
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                ForgeTheme {
                    ForgeRoot()
                }
            }
        }
    }
}
