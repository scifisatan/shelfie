package app.shelfie.di

import app.shelfie.data.db.DriverFactory
import app.shelfie.data.db.createWebDriver
import app.shelfie.data.remote.ApiConfig
import kotlinx.browser.window
import app.shelfie.data.remote.providers.RawgProvider
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    single<DriverFactory> { DriverFactory { createWebDriver() } }
    // The web app is served by the Worker itself (static assets), so the API is same-origin.
    single { ApiConfig(baseUrl = window.location.origin) }
    // RAWG sends no CORS headers, so the browser reaches it through the Worker. Everything else is direct.
    single { HttpPlatform(sendUserAgent = false, proxied = setOf(RawgProvider.ID)) }
}
