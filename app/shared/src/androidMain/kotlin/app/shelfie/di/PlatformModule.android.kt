package app.shelfie.di

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.shelfie.data.db.DriverFactory
import app.shelfie.db.ShelfieDatabase
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    single<DriverFactory> {
        val context = androidContext()
        DriverFactory { AndroidSqliteDriver(ShelfieDatabase.Schema.synchronous(), context, "shelfie.db") }
    }
    // 10.0.2.2 is the host machine from the Android emulator (`wrangler dev` listens on 8787).
    single { apiConfig("http://10.0.2.2:8787") }
    single { HttpPlatform() }
    single { app.shelfie.data.AndroidAppLock(androidContext()) }
    single<app.shelfie.data.AppLock> { get<app.shelfie.data.AndroidAppLock>() }
    single<app.shelfie.data.AppearanceSettings> { app.shelfie.data.AndroidAppearance(androidContext()) }
    single<app.shelfie.data.account.TokenStore> { app.shelfie.data.account.KeystoreTokenStore(androidContext()) }
}
