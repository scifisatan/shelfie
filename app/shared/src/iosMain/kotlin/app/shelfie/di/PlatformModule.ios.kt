package app.shelfie.di

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.shelfie.data.db.DriverFactory
import app.shelfie.data.remote.ApiConfig
import app.shelfie.db.ShelfieDatabase
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    single<DriverFactory> { DriverFactory { NativeSqliteDriver(ShelfieDatabase.Schema.synchronous(), "shelfie.db") } }
    single { ApiConfig(baseUrl = "http://localhost:8787") }
    single { HttpPlatform() }
}
