import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("shelfie")
        browser {
            commonWebpackConfig {
                outputFileName = "shelfie.js"
                devServer = (devServer ?: KotlinWebpackConfig.DevServer()).apply {
                    port = 8080
                    // Same-origin API during development: forward to `wrangler dev`.
                    proxy = mutableListOf(
                        KotlinWebpackConfig.DevServer.Proxy(
                            context = mutableListOf("/v1", "/health"),
                            target = "http://localhost:8787",
                        ),
                    )
                }
            }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain.dependencies {
            implementation(projects.shared)
            implementation(libs.compose.runtime)
            implementation(libs.compose.ui)
        }
    }
}

// The Worker's public list pages (/l/<slug>) use the brand fonts too: ship the TTFs at a stable /fonts/ path.
tasks.named<ProcessResources>("wasmJsProcessResources") {
    from(project(":shared").layout.projectDirectory.dir("src/commonMain/composeResources/font")) {
        include("*.ttf")
        into("fonts")
    }
}
