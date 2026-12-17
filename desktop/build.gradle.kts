plugins {
    kotlin("jvm") version "2.1.21"
    kotlin("plugin.compose") version "2.1.21"
    id("org.jetbrains.compose") version "1.8.2"
}

kotlin { jvmToolchain(17) }

// Los .kt de core se compilan aquí con srcDir; lo propio vive en src/main/kotlin.
kotlin.sourceSets["main"].kotlin.apply {
    srcDir("../core/model/src/main/kotlin")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("com.google.dagger:hilt-core:2.56.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test-junit"))
}

tasks.test {
    useJUnit()
    jvmArgs("-Xmx1g")
    // Las pruebas no escriben en ~/Library/Logs/Bambi.
    systemProperty("bambi.logs", layout.buildDirectory.dir("tmp/logs").get().asFile.path)
}

// Sonda de la decisión mpv/VLC: ./gradlew -p desktop probe -Pmedia=ruta -Psecs=120
tasks.register<JavaExec>("probe") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("bambi.desktop.engine.EngineProbeKt")
    jvmArgs("-Xmx1g")
    args(
        providers.gradleProperty("media").getOrElse(""),
        providers.gradleProperty("secs").getOrElse("120"),
        providers.gradleProperty("out").getOrElse(""),
    )
}
