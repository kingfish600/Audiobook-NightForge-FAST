package com.forge.nightforgefast

import android.app.Application
import com.forge.nightforgefast.di.AppContainer

class ForgeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext)
        com.forge.nightforgefast.CrashRecorder.install(this)
        container = AppContainer(this)
    }
}
