import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

subprojects {
    apply(plugin = "java")
    apply(plugin = "jacoco")

    group = rootProject.property("group").toString()
    version = rootProject.property("version").toString()

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(25))
        }
    }

    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            name = "google-maven-central"
        }
        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "papermc"
        }
        mavenCentral()
    }

    val paperApiVer = rootProject.providers.gradleProperty("paperApiVersion").orElse("26.3.build.278-stable").get()
    val explicitRelease = rootProject.providers.gradleProperty("javaRelease").orNull?.toIntOrNull()
    val targetRelease = if (project.name == "core") {
        21
    } else {
        explicitRelease ?: if (paperApiVer.startsWith("1.21.")) 21 else 25
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(targetRelease)
    }

    val sources = extensions.getByType<SourceSetContainer>()
    val testSources = sources.named("test")
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        // Fixture files are read directly from disk, outside the Gradle source sets.
        if (project.name == "core") {
            inputs.dir(rootProject.file("fixtures")).withPathSensitivity(PathSensitivity.RELATIVE)
        }
        testLogging {
            events("passed", "skipped", "failed")
        }
    }

    tasks.register<Test>("quickCheck") {
        group = "verification"
        description = "Run fast contracts for the edit loop (supports --continuous)."
        testClassesDirs = testSources.get().output.classesDirs
        classpath = testSources.get().runtimeClasspath
        useJUnitPlatform { includeTags("contract") }
        failFast = true
        extensions.configure<JacocoTaskExtension> { isEnabled = false }
    }

    extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.15" }
    tasks.named<JacocoReport>("jacocoTestReport") {
        dependsOn(tasks.named("test"))
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
    }

    // Keep the mutation runner off the plugin, API and test runtime classpaths.
    val pit = configurations.create("pit") { isCanBeConsumed = false }
    dependencies {
        add(pit.name, "org.pitest:pitest-command-line:1.31.1")
        add(pit.name, "org.pitest:pitest-junit5-plugin:1.2.3")
    }
    val (targets, suites) = when (name) {
        "core" -> listOf("model.AssetId", "block.WorldRuleMatcher", "block.BlockLootCalculator") to
            listOf("AssetIdTest", "BlockLootAndEmojiTest", "BlockRulesContractTest")
        "paper" -> listOf("delivery.ExternalHostResolver", "delivery.RateLimiter") to
            listOf("DeliveryPolicyContractTest")
        else -> return@subprojects
    }
    val packageName = "dev.mythicassets.$name"
    val toolchains = extensions.getByType<JavaToolchainService>()
    tasks.register<JavaExec>("mutationTest") {
        group = "verification"
        description = "Measure how well focused JUnit tests detect mutations in $packageName."
        dependsOn(tasks.named("test"))
        javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
        classpath = pit + testSources.get().runtimeClasspath
        mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
        args("--reportDir", layout.buildDirectory.dir("reports/pit").get().asFile.absolutePath,
            "--sourceDirs", file("src/main/java").absolutePath,
            "--targetClasses", targets.joinToString(",") { "$packageName.$it" },
            "--targetTests", suites.joinToString(",") { "$packageName.$it" },
            "--mutationThreshold", "90", "--coverageThreshold", "95",
            "--threads", "2", "--outputFormats", "HTML,XML", "--timestampedReports", "false")
    }
}
