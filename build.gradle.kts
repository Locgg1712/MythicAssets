import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion

subprojects {
    apply(plugin = "java")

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

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("passed", "skipped", "failed")
        }
    }
}
