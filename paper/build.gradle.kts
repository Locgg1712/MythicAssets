import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.bundling.Jar
import java.util.zip.ZipFile

plugins {
    `maven-publish`
}

val paperApiVersion = providers.gradleProperty("paperApiVersion").orElse("26.3.build.278-stable").get()

val localLibsPath = providers.gradleProperty("localLibsDir").orNull
    ?: System.getenv("MYTHICASSETS_LOCAL_LIBS")
val localLibsDir = if (localLibsPath != null) file(localLibsPath) else rootProject.file("local-libs")
val localJars = if (localLibsDir.isDirectory) {
    fileTree(localLibsDir) { include("*.jar") }
} else {
    files()
}

dependencies {
    implementation(project(":core"))

    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")
    compileOnly(localJars)

    testImplementation("io.papermc.paper:paper-api:$paperApiVersion")
    testImplementation(localJars)
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.mockito:mockito-core:5.20.0")
    testImplementation("org.mockito:mockito-junit-jupiter:5.20.0")
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(props)
    }
}

tasks.test {
    systemProperty("mythicassets.localLibsDir", localLibsDir.absolutePath)
}

tasks.jar {
    archiveBaseName.set("MythicAssets")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        configurations.runtimeClasspath.get().map { file ->
            if (file.isDirectory) file else zipTree(file)
        }
    }) {
        exclude(
            "META-INF/*.SF",
            "META-INF/*.DSA",
            "META-INF/*.RSA",
            "module-info.class",
            "com/google/gson/**",
            "com/google/errorprone/**"
        )
    }
}

val coreMainOutput = project(":core").extensions.getByType<SourceSetContainer>().named("main").map { it.output }
val paperMainOutput = extensions.getByType<SourceSetContainer>().named("main").map { it.output }

val apiJar = tasks.register<Jar>("apiJar") {
    group = "build"
    description = "Builds a lightweight compileOnly API library JAR (MythicAssetsApi, events, and core models)."
    archiveBaseName.set("mythicassets-api")
    dependsOn(tasks.named("compileJava"), project(":core").tasks.named("compileJava"))
    from(paperMainOutput) {
        include("dev/mythicassets/paper/api/**")
    }
    from(coreMainOutput) {
        include(
            "dev/mythicassets/core/model/**",
            "dev/mythicassets/core/emoji/FontReplacer.class",
            "dev/mythicassets/core/emoji/SpaceFont.class"
        )
    }
}

val verifyApiJar = tasks.register("verifyApiJar") {
    group = "verification"
    description = "Verifies mythicassets-api JAR contains public API/model classes and zero forbidden shaded dependencies."
    dependsOn(apiJar)
    doLast {
        val jarFile = apiJar.get().archiveFile.get().asFile
        if (!jarFile.isFile) {
            throw GradleException("API JAR not found: ${jarFile.absolutePath}")
        }
        val requiredEntries = listOf(
            "dev/mythicassets/paper/api/MythicAssetsApi.class",
            "dev/mythicassets/core/model/AssetId.class",
            "dev/mythicassets/core/emoji/FontReplacer.class",
            "dev/mythicassets/core/emoji/SpaceFont.class"
        )
        val forbiddenPrefixes = listOf(
            "io/papermc/", "org/bukkit/", "dev/lone/", "itemsadder/",
            "com/google/gson/", "org/yaml/snakeyaml/"
        )

        ZipFile(jarFile).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            val missing = requiredEntries.filterNot { it in names }
            if (missing.isNotEmpty()) {
                throw GradleException("API JAR missing required entries: $missing")
            }
            val forbidden = names.filter { name -> forbiddenPrefixes.any { name.startsWith(it) } }
            if (forbidden.isNotEmpty()) {
                throw GradleException("API JAR contains forbidden shaded entries (${forbidden.size}): ${forbidden.take(10)}")
            }
            println("Verified API JAR: ${jarFile.name} (${names.size} entries, 0 forbidden shaded entries)")
        }
    }
}

tasks.register("printLocalClasspath") {
    group = "verification"
    description = "Prints optional local JARs resolved onto compileClasspath and testCompileClasspath."
    doLast {
        println("localLibsDir: ${localLibsDir.absolutePath} (exists=${localLibsDir.isDirectory})")
        val prefix = localLibsDir.canonicalPath
        val compileHits = configurations.compileClasspath.get().files
            .filter { it.canonicalPath.startsWith(prefix) }
            .sortedBy { it.name }
        val testCompileHits = configurations.testCompileClasspath.get().files
            .filter { it.canonicalPath.startsWith(prefix) }
            .sortedBy { it.name }
        println("compileClasspath local JARs (${compileHits.size}):")
        compileHits.forEach { println("  - ${it.absolutePath}") }
        println("testCompileClasspath local JARs (${testCompileHits.size}):")
        testCompileHits.forEach { println("  - ${it.absolutePath}") }
    }
}

val verifyPluginJar = tasks.register("verifyPluginJar") {
    group = "verification"
    description = "Verifies packaged plugin JAR contains core/runtime classes and excludes Paper/ItemsAdder/Gson classes."
    dependsOn(tasks.jar)
    doLast {
        val jarFile = tasks.jar.get().archiveFile.get().asFile
        if (!jarFile.isFile) {
            throw GradleException("Plugin JAR not found: ${jarFile.absolutePath}")
        }
        val requiredEntries = listOf(
            "plugin.yml",
            "dev/mythicassets/paper/MythicAssetsPlugin.class",
            "dev/mythicassets/core/model/AssetId.class",
            "dev/mythicassets/core/zip/DeterministicPackBuilder.class",
            "org/yaml/snakeyaml/Yaml.class"
        )
        val forbiddenPrefixes = listOf("io/papermc/", "org/bukkit/", "dev/lone/", "itemsadder/", "com/google/gson/")

        ZipFile(jarFile).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            val missing = requiredEntries.filterNot { it in names }
            if (missing.isNotEmpty()) {
                throw GradleException("Plugin JAR missing required entries: $missing")
            }
            val forbidden = names.filter { name -> forbiddenPrefixes.any { name.startsWith(it) } }
            if (forbidden.isNotEmpty()) {
                throw GradleException("Plugin JAR contains forbidden shaded entries (${forbidden.size}): ${forbidden.take(10)}")
            }
            println("Verified plugin JAR: ${jarFile.name} (${names.size} entries, 0 forbidden shaded entries)")
        }
    }
}

tasks.named("check") {
    dependsOn(verifyPluginJar, verifyApiJar)
}

publishing {
    publications {
        create<MavenPublication>("mavenApi") {
            artifact(apiJar)
            artifactId = "mythicassets-api"
            pom {
                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }
            }
        }
    }
}
