import java.util.Properties
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.sqldelight)
}

val appName = providers.gradleProperty("app.name").get()
val appId = providers.gradleProperty("app.id").get()

kotlin {
    android {
        namespace = "app.shelfie.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        androidResources { enable = true }
        withHostTest { }
    }

    iosArm64()
    iosSimulatorArm64()

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.addAll(
            "kotlin.uuid.ExperimentalUuidApi",
            "kotlin.time.ExperimentalTime",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.ui.tooling.preview)
            implementation(libs.compose.material3)
            implementation(libs.compose.material3.navigation.suite)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.compose.material3.adaptive)
            implementation(libs.compose.material3.adaptive.layout)
            implementation(libs.compose.material3.adaptive.navigation)
            implementation(libs.reorderable)
            implementation(libs.navigation.compose)
            implementation(libs.navigationevent.compose)
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)

            implementation(libs.sqldelight.runtime)
            implementation(libs.sqldelight.coroutines)

            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)

            api(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)

            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)

            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.sqldelight.sqlite.driver)
        }
        androidMain.dependencies {
            implementation(libs.sqldelight.android.driver)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.koin.android)
        }
        iosMain.dependencies {
            implementation(libs.sqldelight.native.driver)
            implementation(libs.ktor.client.darwin)
        }
        wasmJsMain.dependencies {
            implementation(libs.sqldelight.web.worker.driver)
            implementation(libs.ktor.client.js)
            // SQLite compiled to WASM, persisted in OPFS (see sqlite-worker/).
            implementation(npm("@sqlite.org/sqlite-wasm", libs.versions.sqlite.wasm.get()))
            implementation(npm("shelfie-sqlite-worker", project.file("sqlite-worker")))
        }
    }
}

sqldelight {
    databases {
        create("ShelfieDatabase") {
            packageName.set("app.shelfie.db")
            // The web driver is asynchronous, so generate suspend-friendly APIs everywhere.
            generateAsync.set(true)
            schemaOutputDirectory.set(file("src/commonMain/sqldelight/databases"))
            verifyMigrations.set(false)
        }
    }
}

// Optional provider keys (APP_KEY providers) from app/local.properties, which is git-ignored:
//   tmdb.key=...   (TMDB v3 API key or v4 read access token)
//   rawg.key=...
// Missing keys generate empty strings and the matching adapter reports itself unavailable.
// These keys are meant to ship in the client (rate-limited, non-secret); never put real secrets here.
val localProperties = providers.fileContents(layout.settingsDirectory.file("local.properties")).asText
    .map { text -> Properties().apply { load(text.reader()) } }
fun providerKey(name: String): Provider<String> =
    localProperties.map { it.getProperty(name).orEmpty().trim() }.orElse("")

// Expose the app name to common code as a constant so it lives in exactly one place.
val generateAppConfig = tasks.register("generateAppConfig") {
    val outDir = layout.buildDirectory.dir("generated/appconfig/commonMain/kotlin")
    val name = appName
    val id = appId
    inputs.property("name", name)
    inputs.property("id", id)
    val tmdbKey = providerKey("tmdb.key")
    val rawgKey = providerKey("rawg.key")
    inputs.property("tmdbKey", tmdbKey)
    inputs.property("rawgKey", rawgKey)
    outputs.dir(outDir)
    doLast {
        val file = outDir.get().file("app/shelfie/config/AppConfig.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package app.shelfie.config
            |
            |/** Generated from gradle.properties (`app.name`, `app.id`). Do not edit. */
            |object AppConfig {
            |    const val APP_NAME: String = "$name"
            |    const val APP_ID: String = "$id"
            |}
            |""".trimMargin()
        )
        fun lit(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
        outDir.get().file("app/shelfie/config/ProviderKeys.kt").asFile.writeText(
            """
            |package app.shelfie.config
            |
            |/** Generated from app/local.properties (`tmdb.key`, `rawg.key`). Do not edit or commit. */
            |internal object ProviderKeys {
            |    val TMDB: String = ${lit(tmdbKey.get())}
            |    val RAWG: String = ${lit(rawgKey.get())}
            |}
            |""".trimMargin()
        )
    }
}
kotlin.sourceSets.commonMain {
    kotlin.srcDir(generateAppConfig)
}
