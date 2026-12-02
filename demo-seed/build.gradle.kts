import java.util.jar.Manifest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(project(":core"))

    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
}

tasks.test {
    useJUnitPlatform()
    // Os opt-ins das verificações ao vivo são estado da tarefa: mudá-los faz os testes rodarem de novo, sem
    // `--rerun`. Só os opt-ins e o endereço entram; credenciais (senha, PIN) nunca viram entrada da tarefa.
    inputs.property("zenySeedLive", providers.environmentVariable("ZENY_SEED_LIVE").orElse(""))
    inputs.property("zenySeedLiveAvailability", providers.environmentVariable("ZENY_SEED_LIVE_AVAILABILITY").orElse(""))
    inputs.property("zenySeedLiveReservations", providers.environmentVariable("ZENY_SEED_LIVE_RESERVATIONS").orElse(""))
    inputs.property("zenySeedServer", providers.environmentVariable("ZENY_SEED_SERVER").orElse(""))
    inputs.property("zenyLivePayments", providers.environmentVariable("ZENY_LIVE_PAYMENTS").orElse(""))
    inputs.property("zenyLiveCardToken", providers.environmentVariable("ZENY_LIVE_CARD_TOKEN").orElse(""))
    inputs.property(
        "zenyLivePurgeSimulation",
        providers.environmentVariable("ZENY_LIVE_PURGE_SIMULATION").orElse(""),
    )
    inputs.property("zenyLoadLive", providers.environmentVariable("ZENY_LOAD_LIVE").orElse(""))
    inputs.property("zenyLoadServer", providers.environmentVariable("ZENY_LOAD_SERVER").orElse(""))
}

// Teste de fumaça contra um servidor de verdade (`./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088`, com os
// segredos nas variáveis ZENY_SEED_*). Fica fora de `check` e de `build`; só o detekt do source set entra no `check`.
val smokeTestSourceSet =
    sourceSets.create("smokeTest") {
        compileClasspath += sourceSets.main.get().output
        runtimeClasspath += output + compileClasspath
    }

configurations["smokeTestImplementation"].extendsFrom(configurations.implementation.get())
configurations["smokeTestRuntimeOnly"].extendsFrom(configurations.runtimeOnly.get())

dependencies {
    "smokeTestImplementation"(libs.kotlin.test.junit5)
}

tasks.register<Test>("smokeTest") {
    group = "verification"
    description = "Semeia e confere um servidor real (-PserverUrl=...); segredos pelas variáveis ZENY_SEED_*."
    testClassesDirs = smokeTestSourceSet.output.classesDirs
    classpath = smokeTestSourceSet.runtimeClasspath
    useJUnitPlatform()
    outputs.upToDateWhen { false }
    val serverUrl = providers.gradleProperty("serverUrl")
    doFirst {
        val url = serverUrl.orNull ?: throw GradleException("Informe -PserverUrl=http://endereço:porta")
        systemProperty("zeny.smoke.serverUrl", url)
    }
}

val seedMainClass = "com.zeny.desktop.seed.MainKt"
val loadMainClass = "com.zeny.desktop.seed.load.LoadMainKt"

// `./gradlew :demo-seed:run --args="--help"`; sem o plugin de execução, que fica só no app (`./gradlew :app:run`).
tasks.register<JavaExec>("run") {
    group = "run"
    description = "Roda o demo-seed (segredos pelas variáveis ZENY_SEED_*)."
    mainClass = seedMainClass
    classpath = sourceSets.main.get().runtimeClasspath
}

// A carga inicial de implantação (M7 E17): `./gradlew :demo-seed:load --args="--help"`.
tasks.register<JavaExec>("load") {
    group = "run"
    description = "Roda a carga inicial de implantação (senhas pelas variáveis ZENY_LOAD_*)."
    mainClass = loadMainClass
    classpath = sourceSets.main.get().runtimeClasspath
}

// O JAR executável é o seedJar; o das classes soltas fica com outro nome para não ser confundido com ele.
tasks.jar {
    archiveClassifier = "plain"
}

val mergedServicesDir = layout.buildDirectory.dir("generated/merged-services")

// Une as linhas distintas de cada META-INF/services/* de todos os JARs do runtimeClasspath.
val mergeSeedServices =
    tasks.register("mergeSeedServices") {
        val runtime = configurations.runtimeClasspath
        val out = mergedServicesDir
        inputs.files(runtime)
        outputs.dir(out)
        doLast {
            val merged = sortedMapOf<String, MutableSet<String>>()
            runtime.get().files.filter { it.isFile && it.name.endsWith(".jar") }.forEach { dep ->
                ZipFile(dep).use { zip ->
                    zip
                        .entries()
                        .asSequence()
                        .filter { !it.isDirectory && it.name.startsWith("META-INF/services/") }
                        .forEach { e ->
                            val lines =
                                zip
                                    .getInputStream(e)
                                    .bufferedReader()
                                    .readText()
                                    .lines()
                                    .map { it.substringBefore('#').trim() }
                                    .filter { it.isNotEmpty() }
                            merged.getOrPut(e.name) { linkedSetOf() }.addAll(lines)
                        }
                }
            }
            val root = out.get().asFile
            root.deleteRecursively()
            merged.forEach { (name, lines) ->
                val target = File(root, name)
                target.parentFile.mkdirs()
                target.writeText(lines.joinToString("\n", postfix = "\n"))
            }
        }
    }

// Um JAR único com o runtimeClasspath inteiro e [main] como classe principal (seedJar e loadJar).
fun Jar.runtimeJar(main: String) {
    destinationDirectory = layout.buildDirectory.dir("libs")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    dependsOn(mergeSeedServices)
    val runtime = configurations.runtimeClasspath
    from(sourceSets.main.get().output)
    from(mergedServicesDir)
    from(runtime.map { cp -> cp.files.map { if (it.isDirectory) it else zipTree(it) } }) {
        exclude("META-INF/services/**", "META-INF/MANIFEST.MF", "**/module-info.class")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/*.EC")
    }
    manifest.attributes("Main-Class" to main)
    doFirst {
        val multiRelease =
            runtime.get().files.filter { it.isFile && it.name.endsWith(".jar") }.any { dep ->
                ZipFile(dep).use { zip ->
                    zip
                        .getEntry("META-INF/MANIFEST.MF")
                        ?.let {
                            Manifest(
                                zip.getInputStream(it),
                            ).mainAttributes.getValue("Multi-Release") == "true"
                        }
                        ?: false
                }
            }
        if (multiRelease) manifest.attributes("Multi-Release" to "true")
    }
}

val seedJar =
    tasks.register<Jar>("seedJar") {
        group = "build"
        description = "JAR único do demo-seed com o runtimeClasspath inteiro."
        archiveFileName = "demo-seed.jar"
        runtimeJar(seedMainClass)
    }

val loadJar =
    tasks.register<Jar>("loadJar") {
        group = "build"
        description = "JAR único da carga inicial de implantação com o runtimeClasspath inteiro."
        archiveFileName = "zeny-load.jar"
        runtimeJar(loadMainClass)
    }

tasks.assemble { dependsOn(seedJar) }
tasks.assemble { dependsOn(loadJar) }
