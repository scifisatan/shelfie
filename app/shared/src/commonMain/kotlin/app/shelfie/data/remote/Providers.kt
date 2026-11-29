package app.shelfie.data.remote

import app.shelfie.config.AppConfig
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/** Where the Shelfie Worker lives. From `api.baseUrl` in gradle.properties, else a platform default. */
data class ApiConfig(val baseUrl: String)

val apiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * [sendUserAgent] is false on the web, where the browser sets its own User-Agent (a custom one would
 * also force a CORS preflight). Native clients identify as the app name only.
 */
fun createHttpClient(sendUserAgent: Boolean = true): HttpClient = HttpClient {
    install(ContentNegotiation) { json(apiJson) }
    install(HttpTimeout) {
        requestTimeoutMillis = 20_000
        connectTimeoutMillis = 8_000
    }
    if (sendUserAgent) install(UserAgent) { agent = AppConfig.APP_NAME }
    expectSuccess = false
}
