plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.compose.multiplatform) apply false
}

// Robolectric descarga en tiempo de ejecución su `android-all-instrumented` desde Maven Central
// con su propio cliente HTTP, sin caché de Gradle ni reintentos. En CI ese paso falló
// (IOException en MavenArtifactFetcher) y tumbó todos los tests de Robolectric de `main`.
// Aquí los resuelve Gradle (caché + reintentos + caché de setup-gradle en CI) y Robolectric
// los lee en modo offline. Si se cambia la versión de Robolectric o el SDK de @Config,
// actualizar esta lista (tabla en org.robolectric.plugins.DefaultSdkProvider).
// Una configuración por SDK: en una sola, Gradle resolvería el conflicto de versiones y dejaría solo la más alta.
// SDK 35 (@Config(sdk = [35]) y app), 23 (ProfileDataCleanerTest) y 21 (minSdk: tests sin @Config en librerías).
val robolectricAndroidAll = listOf(
    "15-robolectric-12650502-i7",
    "6.0.1_r3-robolectric-r1-i7",
    "5.0.2_r3-robolectric-r0-i7",
).map { version ->
    configurations.detachedConfiguration(
        dependencies.create("org.robolectric:android-all-instrumented:$version"),
    ).apply { isTransitive = false }
}

// Fuera del proyecto, en la carpeta de Gradle del usuario: Robolectric no carga su runtime nativo desde una ruta
// con espacios o acentos (p. ej. "C:\Users\Gonzalo Rodríguez\..."), y la del proyecto puede tenerlos.
val robolectricDepsDir = File(gradle.gradleUserHomeDir, "robolectric-deps/i7")

val syncRobolectricAndroidAll by tasks.registering(Sync::class) {
    robolectricAndroidAll.forEach { from(it) }
    into(robolectricDepsDir)
}

subprojects {
    tasks.withType<Test>().configureEach {
        dependsOn(rootProject.tasks.named("syncRobolectricAndroidAll"))
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", robolectricDepsDir.absolutePath)
    }
}
