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
            // Google sign-in on Android: Credential Manager returns a Google ID token for the Worker.
            implementation(libs.androidx.credentials)
            // SAF pickers, the share sheet and the app lock prompt.
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.biometric)
            implementation(libs.androidx.credentials.play.services)
            implementation(libs.googleid)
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

// Expose the app name to common code as a constant so it lives in exactly one place.
val generateAppConfig = tasks.register("generateAppConfig") {
    val outDir = layout.buildDirectory.dir("generated/appconfig/commonMain/kotlin")
    val name = appName
    val id = appId
    inputs.property("name", name)
    inputs.property("id", id)
    val apiBaseUrl = providers.gradleProperty("api.baseUrl").orElse("").get().trim()
    inputs.property("apiBaseUrl", apiBaseUrl)
    // Google's web client ID (used as the ID-token audience on Android) lives in the git-ignored
    // local.properties, never in gradle.properties. Empty disables Google sign-in on Android.
    val googleWebClientId = rootProject.file("local.properties").takeIf { it.exists() }?.readLines()
        ?.map { it.trim() }?.firstOrNull { it.startsWith("google.webClientId=") }
        ?.substringAfter("=")?.trim().orEmpty()
    inputs.property("googleWebClientId", googleWebClientId)
    outputs.dir(outDir)
    doLast {
        val file = outDir.get().file("app/shelfie/config/AppConfig.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package app.shelfie.config
            |
            |/** Generated from gradle.properties and local.properties. Do not edit. */
            |object AppConfig {
            |    const val APP_NAME: String = "$name"
            |    const val APP_ID: String = "$id"
            |    /** Worker base URL; empty means the platform's local `wrangler dev` default. */
            |    const val API_BASE_URL: String = "$apiBaseUrl"
            |    /** Google web client ID from local.properties (`google.webClientId`); empty = sign-in off. */
            |    const val GOOGLE_WEB_CLIENT_ID: String = "$googleWebClientId"
            |}
            |""".trimMargin()
        )
    }
}
kotlin.sourceSets.commonMain {
    kotlin.srcDir(generateAppConfig)
}

compose.resources {
    packageOfResClass = "app.shelfie.resources"
    publicResClass = false
}
