package com.quilterrier.app

import android.app.Application
import com.quilterrier.app.data.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin

class QuilterrierApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidLogger()
            androidContext(this@QuilterrierApplication)
            modules(appModule)
        }
    }
}
