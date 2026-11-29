package app.shelfie.android

import android.app.Application
import app.shelfie.di.initKoin
import org.koin.android.ext.koin.androidContext

class ShelfieApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initKoin { androidContext(this@ShelfieApplication) }
    }
}
