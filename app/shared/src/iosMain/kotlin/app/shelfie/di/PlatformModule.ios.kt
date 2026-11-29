package app.shelfie.di

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.shelfie.data.db.DriverFactory
import app.shelfie.db.ShelfieDatabase
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    single<DriverFactory> { DriverFactory { NativeSqliteDriver(ShelfieDatabase.Schema.synchronous(), "shelfie.db") } }
    single { apiConfig("http://localhost:8787") }
    single { HttpPlatform() }
    // Not persisted on iOS yet (Keychain is a follow-up): sign-in lasts until the app quits.
    single<app.shelfie.data.AppLock> { app.shelfie.data.NoAppLock }
    single<app.shelfie.data.AppearanceSettings> { app.shelfie.data.BrandOnlyAppearance }
    single<app.shelfie.data.account.TokenStore> { app.shelfie.data.account.MemoryTokenStore() }
}
