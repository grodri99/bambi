plugins {
    kotlin("jvm") version "2.1.21"
    kotlin("plugin.compose") version "2.1.21"
    kotlin("plugin.serialization") version "2.1.21"
    id("com.google.devtools.ksp") version "2.1.21-2.0.1"
    id("org.jetbrains.compose") version "1.8.2"
}

kotlin { jvmToolchain(17) }

// Los .kt de core se compilan aquí con srcDir; lo propio vive en src/main/kotlin.
// Los .kt originales se copian a build/ sin los tres archivos que se sustituyen
// (src/main/kotlin/bambi/desktop/replace): ni el compilador ni KSP respetan un exclude sobre srcDir.
val stagedCore = layout.buildDirectory.dir("generated/bambi/core")
val stageCore = tasks.register<Sync>("stageCore") {
    into(stagedCore)
    // Los `filter` de abajo no cuentan como entrada de la tarea: sin esto, al cambiarlos se usaría la copia anterior.
    inputs.file(buildFile)
    listOf("model", "domain", "network", "data", "strings", "ui").forEach { from("../core/$it/src/main/kotlin") }
    listOf("home", "details", "settings").forEach { from("../feature/$it/src/main/kotlin") }
    // Del reproductor y de la app de la tele solo valen tal cual los paneles que no tocan Media3 ni la Activity.
    from("../feature/player/src/main/kotlin") {
        include("**/HandoffPanel.kt", "**/HandoffViewModel.kt", "**/PauseInfo.kt", "**/PauseInfoViewModel.kt")
    }
    from("../core/media/src/main/kotlin") { include("**/mkv/MkvChapters.kt") }
    from("../app/src/main/kotlin") { include("**/nearby/ArrivedFromAnotherTv.kt") }
    exclude(
        "**/data/update/**", "**/data/security/TokenStore.kt", "**/strings/Texts.kt",
        // Pantallas: lo que depende de Android y se escribe aparte en replace/.
        "com/shieldstream/tv/ui/component/AppRestart.kt", "com/shieldstream/tv/ui/component/SoftBackdrop.kt",
        "com/shieldstream/tv/ui/di/UiModule.kt",
        // Ratón y teclado (tarea 6).
        "com/shieldstream/tv/ui/component/TvFocus.kt", "com/shieldstream/tv/ui/component/CatalogCard.kt",
        "com/shieldstream/tv/home/MainScreen.kt", "com/shieldstream/tv/home/SearchScreen.kt",
        "com/shieldstream/tv/home/HomePreloader.kt", "com/shieldstream/tv/home/TrailerPreview.kt",
    )
}
// Los campos de texto avisan a InputMode (Esc dentro de un campo no cambia de pantalla): se cambia solo el import.
tasks.named<Sync>("stageCore") {
    filesMatching("**/settings/*.kt") {
        filter { it.replace("import androidx.compose.foundation.text.BasicTextField", "import bambi.desktop.input.BasicTextField") }
    }
    // El oscurecido lo pinta el propio panel: en Android se le quita a la ventana y aquí, al diálogo.
    filesMatching("**/ui/component/SidePane.kt") {
        filter {
            it.replace(
                "DialogProperties(usePlatformDefaultWidth = false)",
                "androidx.compose.ui.window.undimmedDialogProperties()",
            )
        }
    }
    // Qué red anuncian el mando, el traspaso y «Pasar a otra tele»: en el Mac la wifi y el cable son en0, en1… y sin esto
    // ganaba la de una VPN (utun), a la que la tele no llega.
    filesMatching(listOf("**/transfer/DeviceTransfer.kt", "**/phoneconfig/PhoneConfigServer.kt", "**/profiles/ProfilePhotoServer.kt")) {
        filter { it.replace(".sortedBy { iface -> if (iface.name == \"wlan0\") 0", ".sortedBy { iface -> if (iface.name.startsWith(\"en\")) 0") }
    }
    // La copia de seguridad lista shared_prefs/*.xml de Android; en Mac las preferencias son prefs/*.json.
    filesMatching("**/backup/BambiBackup.kt") {
        filter {
            it.replace("val dir = File(context.applicationInfo.dataDir, \"shared_prefs\")", "val dir = context.sharedPreferencesNames()")
                .replace("return dir.listFiles().orEmpty()", "return dir")
                .replace(".filter { it.name.endsWith(\".xml\") }", "")
                .replace(".map { it.name.removeSuffix(\".xml\") }", "")
        }
    }
}
kotlin.sourceSets["main"].kotlin.srcDir(stagedCore)
// Pruebas originales que corren en JVM puro.
kotlin.sourceSets["test"].kotlin.apply {
    srcDir("../core/model/src/test/kotlin")
    srcDir("../core/domain/src/test/kotlin")
}

// Textos y recursos: lee los XML de Android y genera R, un JSON por idioma y los recursos del classpath.
val genKotlin = layout.buildDirectory.dir("generated/bambi/kotlin")
val genRes = layout.buildDirectory.dir("generated/bambi/resources")
val generateResources = tasks.register("generateResources") {
    val root = rootDir.parentFile
    val stringDirs = listOf("$root/core/strings/src/main/res", "$projectDir/src/main/strings")
    val uiRes = "$root/core/ui/src/main/res"
    val assetsDir = "$root/feature/settings/src/main/assets"
    stringDirs.filter { File(it).exists() }.forEach { inputs.dir(it) }
    inputs.dir(uiRes)
    inputs.dir(assetsDir)
    outputs.dirs(genKotlin, genRes)
    doLast {
        fun esc(s: String) = buildString {
            for (c in s) when {
                c == '\\' -> append("\\\\"); c == '"' -> append("\\\""); c == '\n' -> append("\\n")
                c == '\r' -> append("\\r"); c == '\t' -> append("\\t")
                c < ' ' -> append("\\u%04x".format(c.code)); else -> append(c)
            }
        }
        val itemRe = Regex("<item\\s+quantity=\"(\\w+)\"\\s*>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
        val strRe = Regex("<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        val plRe = Regex("<plurals\\s+name=\"([^\"]+)\"[^>]*>(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL)
        fun read(folder: String): Pair<Map<String, String>, Map<String, Map<String, String>>> {
            val st = sortedMapOf<String, String>(); val pl = sortedMapOf<String, Map<String, String>>()
            for (d in stringDirs) File(d, folder).listFiles { f -> f.extension == "xml" }?.sortedBy { it.name }?.forEach { f ->
                val text = f.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
                plRe.findAll(text).forEach { m -> pl[m.groupValues[1]] = itemRe.findAll(m.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] } }
                strRe.findAll(plRe.replace(text, "")).forEach { m -> st[m.groupValues[1]] = m.groupValues[2] }
            }
            return st to pl
        }
        fun json(d: Pair<Map<String, String>, Map<String, Map<String, String>>>) = buildString {
            append("{\"strings\":{")
            append(d.first.entries.joinToString(",") { "\"${esc(it.key)}\":\"${esc(it.value)}\"" })
            append("},\"plurals\":{")
            append(d.second.entries.joinToString(",") { e -> "\"${esc(e.key)}\":{" + e.value.entries.joinToString(",") { "\"${it.key}\":\"${esc(it.value)}\"" } + "}" })
            append("}}")
        }
        val out = genRes.get().asFile.also { it.deleteRecursively(); it.mkdirs() }
        val kt = genKotlin.get().asFile.also { it.deleteRecursively(); it.mkdirs() }
        val en = read("values"); val es = read("values-es")
        File(out, "strings").mkdirs()
        File(out, "strings/en.json").writeText(json(en)); File(out, "strings/es.json").writeText(json(es))
        var id = 1
        val rs = StringBuilder("package com.shieldstream.tv.strings\n\nobject R {\n    object string {\n")
        en.first.keys.forEach { rs.append("        const val $it = ${id++}\n") }
        rs.append("    }\n    object plurals {\n")
        en.second.keys.forEach { rs.append("        const val $it = ${id++}\n") }
        rs.append("    }\n}\n")
        File(kt, "StringsR.kt").writeText(rs.toString())
        // Recursos de core/ui: drawable y font, con un índice id:carpeta:archivo.
        val idx = StringBuilder(); val ui = StringBuilder("package com.shieldstream.tv.ui\n\nobject R {\n")
        var base = 0x7f080000
        for (kind in listOf("drawable" to listOf("drawable-nodpi", "drawable"), "font" to listOf("font"))) {
            ui.append("    object ${kind.first} {\n")
            kind.second.flatMap { File(uiRes, it).listFiles().orEmpty().toList() }.sortedBy { it.name }.forEach { f ->
                File(out, "${kind.first}").mkdirs(); f.copyTo(File(out, "${kind.first}/${f.name}"), true)
                ui.append("        const val ${f.nameWithoutExtension} = $base\n"); idx.append("$base:${kind.first}/${f.name}\n"); base++
            }
            ui.append("    }\n"); base = 0x7f090000
        }
        File(kt, "UiR.kt").writeText(ui.append("}\n").toString())
        File(out, "res-index.txt").writeText(idx.toString())
        // Assets con índice, porque dentro de un jar no se puede listar una carpeta.
        val a = File(assetsDir); val files = a.walkTopDown().filter { it.isFile }.map { it.relativeTo(a).path }.sorted().toList()
        files.forEach { File(a, it).copyTo(File(out, "assets/$it"), true) }
        File(out, "assets/.index").writeText(files.joinToString("\n") + "\n")
    }
}
kotlin.sourceSets["main"].kotlin.srcDir(genKotlin)
sourceSets["main"].resources.srcDir(genRes)

// Versión, repositorio de actualizaciones y, al publicar, la app de Trakt del proyecto (-PtraktClientId o
// TRAKT_CLIENT_ID, como el APK de la tele). En una compilación local queda vacía y se usa local.properties.
val macVersion = providers.gradleProperty("bambiMacVersion").get()
val buildInfoDir = layout.buildDirectory.dir("generated/bambi/buildinfo")
val generateBuildInfo = tasks.register("generateBuildInfo") {
    val values = mapOf(
        // -PbambiBuildVersion: versión que ve el aviso de actualizaciones (p. ej. más baja en una copia local).
        "version" to providers.gradleProperty("bambiBuildVersion").getOrElse(macVersion),
        "updateRepo" to providers.gradleProperty("updateRepo").getOrElse("grodri99/bambi"),
        "traktClientId" to providers.gradleProperty("traktClientId").orElse(providers.environmentVariable("TRAKT_CLIENT_ID")).getOrElse(""),
        "traktRedirectUri" to providers.gradleProperty("traktRedirectUri").orElse(providers.environmentVariable("TRAKT_REDIRECT_URI")).getOrElse(""),
    ).mapValues { it.value.trim() }
    inputs.properties(values)
    outputs.dir(buildInfoDir)
    doLast {
        val f = buildInfoDir.get().file("bambi-build.properties").asFile
        f.parentFile.mkdirs()
        f.writeText(values.entries.joinToString("\n", postfix = "\n") { (k, v) -> "$k=$v" })
    }
}
sourceSets["main"].resources.srcDir(buildInfoDir)
tasks.configureEach { if (name.startsWith("ksp") || name.startsWith("compile")) dependsOn(generateResources, stageCore) }
tasks.named("processResources") { dependsOn(generateResources, generateBuildInfo) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.0")
    implementation("org.jetbrains.androidx.navigation:navigation-compose:2.9.0-beta03")
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-svg:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    // Buscar y anunciarse en la red local (NsdManager). No subir a la 3.6.4 sin pasar `NearbyNetworkTest`: liga el socket a
    // la IP del equipo y macOS no le entrega nada, así que el Mac no encuentra a nadie.
    implementation("org.jmdns:jmdns:3.6.3")
    testImplementation(compose.desktop.uiTestJUnit4)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("com.google.dagger:hilt-core:2.56.2")
    ksp("com.google.dagger:dagger-compiler:2.56.2")
    kspTest("com.google.dagger:dagger-compiler:2.56.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-kotlinx-serialization:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test-junit"))
}

tasks.test {
    useJUnit()
    jvmArgs("-Xmx1g")
    // Las pruebas no escriben en ~/Library/Logs/Bambi.
    systemProperty("bambi.logs", layout.buildDirectory.dir("tmp/logs").get().asFile.path)
    // Capturas de pantallas con datos inventados: ./gradlew -p mac test --tests '*CapturesTest' -Pcaptures=<carpeta>
    providers.gradleProperty("captures").orNull?.let { systemProperty("bambi.captures", it) }
    providers.gradleProperty("devMedia").orNull?.let { systemProperty("bambi.devMedia", it) }
}

// Sonda de la decisión mpv/VLC: ./gradlew -p mac probe -Pmedia=ruta -Psecs=120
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

compose.desktop {
    application {
        mainClass = "bambi.desktop.MainKt"
        jvmArgs("-Xmx1g")
        nativeDistributions {
            packageName = "Bambi"
            packageVersion = macVersion
            // El runtime recortado de jpackage pierde módulos que usan JNA, OkHttp (TLS) y JNDI: se incluyen todos.
            includeAllModules = true
            macOS {
                bundleID = "com.shieldstream.tv.mac"
                iconFile.set(project.file("packaging/icon.icns"))
                // Lo enseña macOS la primera vez que Bambi busca las teles de casa (15 o posterior).
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>Para encontrar tus teles con Bambi, usar el móvil como mando y pasar la configuración. / To find your TVs running Bambi, use your phone as a remote and transfer settings.</string>
                    """.trimIndent()
                }
            }
        }
    }
}

// Las propiedades -Pbambi.* (datos, caché, claves en memoria…) pasan como -D a `run`.
tasks.matching { it.name == "run" }.configureEach {
    (this as JavaExec).apply {
        project.properties.filterKeys { it.startsWith("bambi.") }.forEach { (k, v) -> systemProperty(k, v.toString()) }
    }
}

// Solo desarrollo: VideoSurface en una ventana real. -Pmedia=ruta -Psecs=20 -Pout=carpeta
tasks.register<JavaExec>("runSurfaceProbe") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("bambi.desktop.engine.SurfaceProbeKt")
    jvmArgs("-Xmx1g")
    args(
        providers.gradleProperty("media").getOrElse("/private/tmp/claude-501/s/051112005967/scratchpad/media/hdr.mkv"),
        providers.gradleProperty("secs").getOrElse("20"),
        providers.gradleProperty("out").getOrElse(""),
    )
}
