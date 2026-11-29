package app.shelfie.di

import app.shelfie.data.db.DriverFactory
import app.shelfie.data.db.createWebDriver
import app.shelfie.data.remote.ApiConfig
import kotlinx.browser.window
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    single<DriverFactory> { DriverFactory { createWebDriver() } }
    // The web app is served by the Worker itself (static assets), so the API is same-origin.
    single { ApiConfig(baseUrl = window.location.origin) }
}
