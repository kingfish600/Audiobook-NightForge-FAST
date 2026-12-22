package com.forge.nightforgefast

import android.app.Application
import com.forge.nightforgefast.di.AppContainer

class ForgeApp : Application() {
    lateinit var container: AppContainer
        private set

    /** Applies the saved interface language before any resource is read. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.forge.nightforgefast.di.LocaleHelper.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext)
        com.forge.nightforgefast.CrashRecorder.install(this)
        container = AppContainer(this)
    }
}
