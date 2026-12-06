plugins {
    kotlin("jvm") version "2.1.21"
    kotlin("plugin.serialization") version "2.1.21"
    kotlin("plugin.compose") version "2.1.21"
    id("org.jetbrains.compose") version "1.8.2"
}

group = "com.shieldstream.bambi"
version = "1.0.0"

kotlin {
    jvmToolchain(17)
}

// Se reutilizan tal cual los modelos y las APIs de red (TMDB, Torrentio, Real-Debrid) de la app de Android.
// Lo que depende de Android (inyección con Hilt, DNS de Cloudflare) se deja fuera.
kotlin.sourceSets["main"].kotlin.apply {
    srcDir("../core/model/src/main/kotlin")
    srcDir("../core/network/src/main/kotlin")
    exclude("**/network/di/**", "**/CloudflareFallbackDns.kt")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-kotlinx-serialization:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

compose.desktop {
    application {
        mainClass = "bambi.desktop.MainKt"

        nativeDistributions {
            packageName = "Bambi"
            packageVersion = "1.0.0"
            description = "Bambi para Mac"
            // Incluye todos los módulos de Java: evita fallos en tiempo de ejecución (HTTPS, etc.).
            includeAllModules = true

            macOS {
                bundleID = "com.shieldstream.bambi.desktop"
                dockName = "Bambi"
            }
        }
    }
}
