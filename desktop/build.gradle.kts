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
        for (kind in listOf("drawable" to "drawable-nodpi", "font" to "font")) {
            ui.append("    object ${kind.first} {\n")
            File(uiRes, kind.second).listFiles()?.sortedBy { it.name }?.forEach { f ->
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
tasks.named("compileKotlin") { dependsOn(generateResources) }
tasks.named("processResources") { dependsOn(generateResources) }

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
