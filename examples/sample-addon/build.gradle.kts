plugins {
    java
}

group = "dev.example"
version = "0.1.0"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    mavenCentral()
}

val paperApiVersion = providers.gradleProperty("paperApiVersion").orElse("26.3.build.278-stable").get()
val apiJarPath = providers.gradleProperty("mythicAssetsApiJar")
    .orElse("../../paper/build/libs/mythicassets-api-0.11.0.jar").get()

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")
    compileOnly(files(apiJarPath))
}

val targetRelease = if (paperApiVersion.startsWith("1.21.")) 21 else 25

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(targetRelease)
}
