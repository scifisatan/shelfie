package app.shelfie.di

import app.shelfie.data.db.DriverFactory
import app.shelfie.data.db.createWebDriver
import kotlinx.browser.window
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    single<DriverFactory> { DriverFactory { createWebDriver() } }
    // The web app is served by the Worker itself (static assets), so the API is always its own origin
    // (api.baseUrl is for the native apps; using it here would send a local build's calls to production).
    single { app.shelfie.data.remote.ApiConfig(window.location.origin) }
    single { HttpPlatform(sendUserAgent = false) }
    // The web session is the HttpOnly cookie; a bearer token is only kept for the page's lifetime.
    single<app.shelfie.data.AppLock> { app.shelfie.data.NoAppLock }
    single<app.shelfie.data.AppearanceSettings> { app.shelfie.data.BrandOnlyAppearance }
    single<app.shelfie.data.account.TokenStore> { app.shelfie.data.account.MemoryTokenStore() }
}
